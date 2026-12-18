package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.json;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.publish;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.maintenance.application.TelemetryFaultTickets;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.adapter.mqtt.MqttHealthIndicator;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;

/**
 * WW-28 end to end, nothing stubbed: a real MQTT message through Mosquitto, the reading, the block
 * and the outbox row in PostgreSQL, then the ticket opened by maintenance (decision E2) and
 * resolved over HTTP. The background job is off in tests; each test runs it once with {@code
 * processPending()} so the moment the ticket appears is deterministic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TelemetryFaultTicketIT {
    private static final MosquittoBroker BROKER = new MosquittoBroker().start();

    @DynamicPropertySource
    static void mqtt(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.telemetry.mqtt.enabled", () -> "true");
        registry.add("work-wheels.telemetry.mqtt.broker-uri", BROKER::uri);
    }

    @AfterAll
    static void stopBroker() {
        BROKER.stop();
    }

    @Autowired MockMvc mvc;
    @Autowired TelemetryFaultTickets job;
    @Autowired TelemetryIngestion ingestion;
    @Autowired LatestTelemetryQuery latest;
    @Autowired FleetApi fleet;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired MqttHealthIndicator mqttHealth;

    /**
     * The consumer subscribes asynchronously after the context starts; a QoS 1 message published
     * before its SUBSCRIBE is acknowledged has no session to wait in and is lost (seen in CI run
     * 49844073907). Same guard as {@code TelemetryMqttIT}.
     */
    @BeforeEach
    void waitUntilTheConsumerIsSubscribed() {
        await().atMost(Duration.ofSeconds(20))
                .until(() -> mqttHealth.health().getStatus().equals(Status.UP));
    }

    private VehicleRef vehicle() {
        VehicleRef ref = new VehicleRef(UUID.randomUUID(), "W28-" + UUID.randomUUID());
        TelemetryFixtures.insertVehicle(tx, jdbc, ref);
        return ref;
    }

    /** Device clocks have microsecond precision in PostgreSQL; keep the instants comparable. */
    private static Instant recent(long secondsAgo) {
        return Instant.now().minusSeconds(secondsAgo).truncatedTo(ChronoUnit.MILLIS);
    }

    private void sendOverMqtt(VehicleRef v, Instant at, int battery, String... faults)
            throws Exception {
        publish(
                BROKER.uri(),
                "fleet/" + v.identifier() + "/telemetry",
                json(v.identifier(), at, battery, faults));
    }

    private void awaitReading(VehicleRef v, Instant at) {
        await().atMost(Duration.ofSeconds(20))
                .until(() ->
                        latest.findByVehicleId(v.id())
                                .map(t -> t.observedAt().equals(at))
                                .orElse(false));
    }

    private String state(VehicleRef v) {
        return TenantContext.system(() -> fleet.findById(v.id()).orElseThrow().state());
    }

    private List<Map<String, Object>> unresolvedTickets(VehicleRef v) {
        return TenantContext.system(() ->
                tx.execute(s ->
                        jdbc.sql(
                                        "SELECT id, kind, priority, blocking, fault_category, description, status, created_by, created_at, deadline"
                                                + " FROM maintenance_ticket WHERE vehicle_id = :v AND status <> 'RESOLVED'")
                                .param("v", v.id())
                                .query()
                                .listOfRows()));
    }

    private long waitingFaults(VehicleRef v) {
        return jdbc.sql("SELECT count(*) FROM telemetry_fault_outbox WHERE vehicle_id = :v")
                .param("v", v.id())
                .query(Long.class)
                .single();
    }

    private MockHttpServletResponse send(String path, String token, String body) throws Exception {
        return mvc.perform(
                        put(path)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andReturn()
                .getResponse();
    }

    @Test
    void ac2ABlockingFaultTakesTheVehicleOutOfServiceAtOnceAndMaintenanceOpensItsTicket()
            throws Exception {
        VehicleRef v = vehicle();
        Instant at = recent(2);

        sendOverMqtt(v, at, 70, "E10");
        awaitReading(v, at);

        assertThat(state(v)).as("blocked in the reading's transaction").isEqualTo("MAINTENANCE");
        assertThat(waitingFaults(v)).isEqualTo(1);
        assertThat(unresolvedTickets(v)).as("telemetry never writes a ticket").isEmpty();

        job.processPending();

        List<Map<String, Object>> tickets = unresolvedTickets(v);
        assertThat(tickets).hasSize(1);
        Map<String, Object> ticket = tickets.get(0);
        assertThat(ticket)
                .containsEntry("kind", "REPAIR")
                .containsEntry("priority", "P1")
                .containsEntry("blocking", true)
                .containsEntry("fault_category", "BRAKES")
                .containsEntry("status", "OPEN")
                .containsEntry("created_by", "telemetry");
        assertThat((String) ticket.get("description")).contains("E10", "hub-001");
        assertThat(
                        Duration.between(
                                ((java.sql.Timestamp) ticket.get("created_at")).toInstant(),
                                ((java.sql.Timestamp) ticket.get("deadline")).toInstant()))
                .as("BR16: P1 deadline")
                .isEqualTo(Duration.ofHours(4));
        assertThat(waitingFaults(v)).isZero();
    }

    @Test
    void aBlockingFaultDuringATripDoesNotInterruptItButStillOpensItsTicket() throws Exception {
        VehicleRef v = vehicle();
        TenantContext.system(() ->
                tx.execute(s ->
                        jdbc.sql("UPDATE vehicle SET state = 'IN_USE' WHERE id = :v")
                                .param("v", v.id())
                                .update()));
        Instant at = recent(2);

        sendOverMqtt(v, at, 70, "E10");
        awaitReading(v, at);

        assertThat(state(v)).as("WW-107 D-04: a trip is not interrupted").isEqualTo("IN_USE");
        assertThat(waitingFaults(v)).isEqualTo(1);

        job.processPending();

        assertThat(state(v)).isEqualTo("IN_USE");
        assertThat(unresolvedTickets(v))
                .singleElement()
                .satisfies(t ->
                        assertThat(t)
                                .containsEntry("blocking", true)
                                .containsEntry("priority", "P1")
                                .containsEntry("fault_category", "BRAKES"));
        assertThat(waitingFaults(v)).isZero();
    }

    @Test
    void ac2ACosmeticFaultOnlyOpensATicket() throws Exception {
        VehicleRef v = vehicle();
        Instant at = recent(2);

        sendOverMqtt(v, at, 70, "C02");
        awaitReading(v, at);
        job.processPending();

        assertThat(state(v)).isEqualTo("AVAILABLE");
        assertThat(unresolvedTickets(v))
                .singleElement()
                .satisfies(t ->
                        assertThat(t)
                                .containsEntry("blocking", false)
                                .containsEntry("priority", "P3")
                                .containsEntry("fault_category", "COSMETIC_SADDLE"));
    }

    @Test
    void ac3ARepeatedRedeliveredOrSameTimestampMessageHasNoSecondEffect() throws Exception {
        VehicleRef v = vehicle();
        Instant at = recent(3);
        sendOverMqtt(v, at, 70, "E10");
        awaitReading(v, at);
        job.processPending();

        sendOverMqtt(v, at, 70, "E10"); // the same message again (QoS 1 redelivery looks the same)
        sendOverMqtt(v, at, 55, "E10"); // another message with the same timestamp
        Instant later = at.plusSeconds(1);
        sendOverMqtt(v, later, 69, "E10"); // a newer reading of the same fault
        awaitReading(v, later);
        job.processPending();

        assertThat(unresolvedTickets(v)).hasSize(1);
        assertThat(latest.findByVehicleId(v.id()).orElseThrow().batteryPercent()).isEqualTo(69);
        assertThat(waitingFaults(v)).isZero();
    }

    @Test
    void ac4AMessageOlderThanTheStoredReadingIsIgnored() throws Exception {
        VehicleRef v = vehicle();
        Instant stored = recent(2);
        sendOverMqtt(v, stored, 70);
        awaitReading(v, stored);

        IngestResult result = ingestDirectly(v, stored.minusSeconds(10), 70, "E10");
        job.processPending();

        assertThat(result.outcome()).isEqualTo("STALE");
        assertThat(latest.findByVehicleId(v.id()).orElseThrow().observedAt()).isEqualTo(stored);
        assertThat(waitingFaults(v)).isZero();
        assertThat(unresolvedTickets(v)).isEmpty();
        assertThat(state(v)).isEqualTo("AVAILABLE");
    }

    @Test
    void ac5AFaultThatDisappearsKeepsTheVehicleRestrictedUntilItsTicketIsResolved()
            throws Exception {
        VehicleRef v = vehicle();
        Instant faulty = recent(3);
        sendOverMqtt(v, faulty, 70, "E10");
        awaitReading(v, faulty);
        job.processPending();
        String id = unresolvedTickets(v).get(0).get("id").toString();

        Instant healthy = faulty.plusSeconds(1);
        sendOverMqtt(v, healthy, 70);
        awaitReading(v, healthy);
        job.processPending();

        assertThat(state(v)).isEqualTo("MAINTENANCE");

        String fleetManager = TestTokens.fleetManager();
        String carlos = TestTokens.technician();
        MockHttpServletResponse assigned =
                send(
                        "/api/v1/tickets/" + id + "/assignee",
                        fleetManager,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");
        assertThat(assigned.getStatus()).as(assigned.getContentAsString()).isEqualTo(200);
        MockHttpServletResponse started =
                send(
                        "/api/v1/technician/tickets/" + id + "/status",
                        carlos,
                        "{\"status\":\"IN_PROGRESS\",\"version\":1}");
        assertThat(started.getStatus()).as(started.getContentAsString()).isEqualTo(200);
        long version =
                ((Number) JsonPath.read(started.getContentAsString(), "$.ticket.version"))
                        .longValue();
        MockHttpServletResponse resolved =
                send(
                        "/api/v1/technician/tickets/" + id + "/status",
                        carlos,
                        "{\"status\":\"RESOLVED\",\"version\":" + version + "}");
        assertThat(resolved.getStatus()).as(resolved.getContentAsString()).isEqualTo(200);

        assertThat(state(v)).isEqualTo("AVAILABLE");
    }

    @Test
    void ac7ASecondTelemetrySourcePassesTheSameContractWithNoBusinessCodeChange() {
        // The second source is an in-process adapter: it builds observations and calls the same
        // inbound port the MQTT adapter calls (ADR 0006).
        VehicleRef v = vehicle();

        IngestResult result = ingestDirectly(v, recent(2), 70, "E10");
        job.processPending();

        assertThat(result.outcome()).isEqualTo("APPLIED");
        assertThat(state(v)).isEqualTo("MAINTENANCE");
        assertThat(unresolvedTickets(v)).hasSize(1);
    }

    private record IngestResult(String outcome) {}

    private IngestResult ingestDirectly(VehicleRef v, Instant at, int battery, String... faults) {
        return new IngestResult(
                ingestion
                        .ingest(
                                new VehicleObservation(
                                        v.identifier(),
                                        at,
                                        battery,
                                        "hub-001",
                                        true,
                                        List.of(faults)))
                        .name());
    }
}
