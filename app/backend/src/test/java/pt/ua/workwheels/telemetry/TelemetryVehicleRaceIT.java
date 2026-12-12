package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.SystemJdbc;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.application.TelemetryService;
import pt.ua.workwheels.telemetry.domain.FaultOutbox;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Ingestion against the real fleet module and PostgreSQL, in the one transaction the MQTT thread
 * opens: a blocking fault that meets a concurrent change of the vehicle, and one that arrives
 * during a trip (WW-107 D-04).
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TelemetryVehicleRaceIT {
    @Autowired private FleetApi fleet;
    @Autowired private LatestTelemetryStore store;
    @Autowired private FaultOutbox faults;
    @Autowired private TransactionTemplate transaction;
    @Autowired private Environment environment;
    @Autowired private JdbcClient jdbc;

    private UUID register(String identifier) {
        return TenantContext.system(() ->
                        fleet.registerIfAbsent(
                                identifier, "ELECTRIC_BIKE", Map.of("model", "M"), null, null))
                .id();
    }

    private IngestOutcome ingest(FleetApi api, String identifier) {
        TelemetryService service =
                new TelemetryService(
                        api,
                        store,
                        faults,
                        new TelemetryMetrics(new SimpleMeterRegistry()),
                        Clock.systemUTC(),
                        Duration.ofSeconds(30),
                        Runnable::run);
        VehicleObservation observation =
                new VehicleObservation(
                        identifier, Instant.now(), 50, "hub-1", true, List.of("E42"));
        return TenantContext.system(
                () -> transaction.execute(status -> service.ingest(observation)));
    }

    private String stored(UUID id) {
        return SystemJdbc.client(environment)
                .sql("SELECT state || '/' || active FROM vehicle WHERE id = ?")
                .param(id)
                .query(String.class)
                .single();
    }

    private long waitingFaults(UUID id) {
        return SystemJdbc.client(environment)
                .sql("SELECT count(*) FROM telemetry_fault_outbox WHERE vehicle_id = ?")
                .param(id)
                .query(Long.class)
                .single();
    }

    @Test
    void aBlockingFaultStillLandsWhenSomeoneElseChangedTheVehicleDuringTheIngestion() {
        String identifier = "RACE-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = register(identifier);
        FleetApi raced = mock(FleetApi.class, delegatesTo(fleet));
        // Right after ingestion read the vehicle, another transaction changes it and commits.
        doAnswer(
                        call -> {
                            var found = fleet.findByIdentifier(identifier);
                            CompletableFuture.runAsync(() ->
                                            SystemJdbc.client(environment)
                                                    .sql(
                                                            "UPDATE vehicle SET active = true, version = version + 1 WHERE id = ?")
                                                    .param(id)
                                                    .update())
                                    .get(10, TimeUnit.SECONDS);
                            return found;
                        })
                .when(raced)
                .findByIdentifier(anyString());

        assertThat(ingest(raced, identifier)).isEqualTo(IngestOutcome.APPLIED);

        assertThat(stored(id)).isEqualTo("MAINTENANCE/true");
        assertThat(waitingFaults(id)).isEqualTo(1);
    }

    /** The other writer has not committed yet: ingestion has to wait for the row, not race it. */
    @Test
    void aBlockingFaultWaitsForAWriterThatHoldsTheVehicle() throws Exception {
        String identifier = "HELD-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = register(identifier);
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var writer =
                CompletableFuture.runAsync(() ->
                        TenantContext.system(() ->
                                transaction.execute(status -> {
                                    jdbc.sql(
                                                    "UPDATE vehicle SET active = true, version = version + 1 WHERE id = ?")
                                            .param(id)
                                            .update();
                                    held.countDown();
                                    await(release);
                                    return null;
                                })));
        await(held);
        var ingestion = CompletableFuture.supplyAsync(() -> ingest(fleet, identifier));
        try {
            awaitALockWaiter();
        } finally {
            release.countDown();
        }

        writer.get(10, TimeUnit.SECONDS);
        assertThat(ingestion.get(10, TimeUnit.SECONDS)).isEqualTo(IngestOutcome.APPLIED);
        assertThat(stored(id)).isEqualTo("MAINTENANCE/true");
    }

    private void awaitALockWaiter() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if (SystemJdbc.client(environment)
                            .sql(
                                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                            .query(Long.class)
                            .single()
                    > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("ingestion never waited for the vehicle row");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aBlockingFaultDoesNotInterruptATripAndStillWaitsForItsTicket() {
        String identifier = "TRIP-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = register(identifier);
        SystemJdbc.client(environment)
                .sql("UPDATE vehicle SET state = 'IN_USE', active = true WHERE id = ?")
                .param(id)
                .update();

        assertThat(ingest(fleet, identifier)).isEqualTo(IngestOutcome.APPLIED);

        assertThat(stored(id)).isEqualTo("IN_USE/true");
        assertThat(waitingFaults(id)).isEqualTo(1);
    }
}
