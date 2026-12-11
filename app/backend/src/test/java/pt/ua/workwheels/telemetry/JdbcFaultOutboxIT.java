package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.adapter.persistence.JdbcFaultOutbox;
import pt.ua.workwheels.telemetry.api.PendingFault;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;

/**
 * WW-28, decision E2, real PostgreSQL: the outbox keeps one waiting fault per vehicle and category,
 * a newer reading replaces it, and maintenance's confirmation never removes a newer one.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class JdbcFaultOutboxIT {
    private static final Instant T = Instant.parse("2026-12-11T10:00:00.123456Z");
    private static final FaultCatalog.Entry BRAKES = new FaultCatalog.Entry("E10", "BRAKES", true);
    private static final FaultCatalog.Entry SADDLE =
            new FaultCatalog.Entry("C02", "COSMETIC_SADDLE", false);

    @Autowired JdbcFaultOutbox outbox;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private UUID vehicle() {
        VehicleRef ref = new VehicleRef(UUID.randomUUID(), "outbox-" + UUID.randomUUID());
        TelemetryFixtures.insertVehicle(tx, jdbc, ref);
        return ref.id();
    }

    private List<PendingFault> of(UUID vehicle) {
        return outbox.oldest(10_000).stream().filter(f -> f.vehicleId().equals(vehicle)).toList();
    }

    @Test
    void recordsOneWaitingFaultPerCategoryWithItsReading() {
        UUID v = vehicle();

        outbox.record(v, "hub-001", T, List.of(BRAKES, SADDLE), T.plusSeconds(1));

        assertThat(of(v))
                .containsExactlyInAnyOrder(
                        new PendingFault(v, "BRAKES", "E10", true, "hub-001", T, 0),
                        new PendingFault(v, "COSMETIC_SADDLE", "C02", false, "hub-001", T, 0));
    }

    @Test
    void aNewerReadingReplacesTheWaitingFaultAndStartsItsAttemptsAgain() {
        UUID v = vehicle();
        outbox.record(v, "hub-001", T, List.of(BRAKES), T);
        outbox.failed(of(v).get(0), "fleet unavailable");

        outbox.record(v, "hub-002", T.plusSeconds(10), List.of(BRAKES), T.plusSeconds(10));

        assertThat(of(v))
                .containsExactly(
                        new PendingFault(
                                v, "BRAKES", "E10", true, "hub-002", T.plusSeconds(10), 0));
    }

    @Test
    void anOlderOrEqualReadingChangesNothing() {
        UUID v = vehicle();
        outbox.record(v, "hub-001", T, List.of(BRAKES), T);

        outbox.record(v, "hub-009", T, List.of(BRAKES), T.plusSeconds(5));
        outbox.record(v, "hub-009", T.minusSeconds(5), List.of(BRAKES), T.plusSeconds(5));

        assertThat(of(v))
                .containsExactly(new PendingFault(v, "BRAKES", "E10", true, "hub-001", T, 0));
    }

    @Test
    void doneRemovesOnlyTheReadingThatWasHandled() {
        UUID v = vehicle();
        outbox.record(v, "hub-001", T, List.of(BRAKES), T);
        PendingFault handled = of(v).get(0);
        outbox.record(v, "hub-001", T.plusSeconds(10), List.of(BRAKES), T.plusSeconds(10));

        outbox.done(handled);

        assertThat(of(v)).extracting(PendingFault::observedAt).containsExactly(T.plusSeconds(10));

        outbox.done(of(v).get(0));

        assertThat(of(v)).isEmpty();
    }

    @Test
    void aFailedFaultCountsItsAttemptsKeepsTheReasonAndGoesBehindTheOthers() {
        UUID v = vehicle();
        outbox.record(v, "hub-001", T, List.of(BRAKES, SADDLE), T);
        PendingFault brakes =
                of(v).stream().filter(f -> f.faultCategory().equals("BRAKES")).findFirst().get();

        outbox.failed(brakes, "x".repeat(800));

        assertThat(of(v))
                .extracting(PendingFault::faultCategory)
                .containsExactly("COSMETIC_SADDLE", "BRAKES");
        assertThat(of(v).get(1).attempts()).isEqualTo(1);
        String reason =
                jdbc.sql(
                                "SELECT last_error FROM telemetry_fault_outbox WHERE vehicle_id = :v AND fault_category = 'BRAKES'")
                        .param("v", v)
                        .query(String.class)
                        .single();
        assertThat(reason).hasSize(500);
    }
}
