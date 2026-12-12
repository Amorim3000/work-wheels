package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.json;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.publish;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.adapter.mqtt.MqttHealthIndicator;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.support.FakeFleet;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;
import pt.ua.workwheels.telemetry.support.TelemetryTestConfiguration;

/**
 * End to end through a real Mosquitto container, the real MQTT adapter, real PostgreSQL and a fake
 * fleet module. Ordering of negative checks is deterministic: one connection, one callback thread,
 * so once a later marker message has been applied every earlier message has already been processed.
 */
@SpringBootTest
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    TelemetryTestConfiguration.class
})
class TelemetryMqttIT {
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

    @Autowired FakeFleet fleet;
    @Autowired JdbcClient jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired LatestTelemetryQuery query;
    @Autowired MeterRegistry meters;
    @Autowired MqttHealthIndicator health;

    private VehicleRef bike;
    private final Instant now = Instant.now();

    @BeforeEach
    void registerVehicle() {
        bike = fleet.register("bike-" + UUID.randomUUID().toString().substring(0, 8));
        TelemetryFixtures.insertVehicle(tx, jdbc, bike);
        await().atMost(Duration.ofSeconds(20))
                .until(() -> health.health().getStatus().equals(Status.UP));
    }

    private double count(IngestOutcome outcome) {
        return meters.counter("telemetry.messages", "result", outcome.tag()).count();
    }

    private void send(String vehicle, String payload) throws Exception {
        publish(BROKER.uri(), "fleet/" + vehicle + "/telemetry", payload);
    }

    private LatestTelemetry awaitState(VehicleRef v, Supplier<Boolean> condition) {
        await().atMost(Duration.ofSeconds(10)).until(condition::get);
        return query.findByVehicleId(v.id()).orElseThrow();
    }

    /**
     * Publishes a valid message for a fresh vehicle and waits until it is applied: everything
     * before it was processed.
     */
    private void barrier() throws Exception {
        VehicleRef marker =
                fleet.register("marker-" + UUID.randomUUID().toString().substring(0, 8));
        TelemetryFixtures.insertVehicle(tx, jdbc, marker);
        send(marker.identifier(), json(marker.identifier(), now.minusSeconds(1), 50));
        awaitState(marker, () -> query.findByVehicleId(marker.id()).isPresent());
    }

    @Test
    void validMessageUpdatesLatestState() throws Exception {
        double applied = count(IngestOutcome.APPLIED);
        long timed = meters.get("telemetry.lag").timer().count();
        send(bike.identifier(), json(bike.identifier(), now.minusSeconds(5), 87));
        LatestTelemetry state =
                awaitState(bike, () -> query.findByVehicleId(bike.id()).isPresent());
        assertThat(state.batteryPercent()).isEqualTo(87);
        assertThat(state.lowBattery()).isFalse();
        assertThat(state.hubId()).isEqualTo("hub-001");
        assertThat(state.locked()).isTrue();
        assertThat(state.faultCodes()).isEmpty();
        assertThat(state.observedAt())
                .isEqualTo(now.minusSeconds(5).truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        assertThat(state.receivedAt()).isAfter(now.minusSeconds(1));
        assertThat(count(IngestOutcome.APPLIED)).isEqualTo(applied + 1);
        // WW-117: every applied message, and only those, has its lag timed (over a real broker).
        assertThat(meters.get("telemetry.lag").timer().count()).isEqualTo(timed + 1);
        assertThat(meters.get("telemetry.lag").timer().max(java.util.concurrent.TimeUnit.SECONDS))
                .isGreaterThanOrEqualTo(5);
        assertThat(fleet.maintenanceCalls()).doesNotContain(bike.id());
    }

    @Test
    void invalidMessagesAreCountedAndDoNotKillTheConsumer() throws Exception {
        double invalid = count(IngestOutcome.INVALID);
        String topicVehicle = bike.identifier();
        send(topicVehicle, "{not json");
        send(topicVehicle, json(topicVehicle, now, 50).replace("\"battery_percent\":50,", ""));
        send(topicVehicle, json(topicVehicle, now, 150));
        send(
                topicVehicle,
                json(topicVehicle, now, 50)
                        .replace("\"schema_version\":1", "\"schema_version\":99"));
        send(topicVehicle, json("someone-else", now, 50));
        barrier();
        assertThat(count(IngestOutcome.INVALID)).isEqualTo(invalid + 5);
        assertThat(query.findByVehicleId(bike.id())).isEmpty();
        // The consumer is still alive and processes a valid message afterwards.
        send(bike.identifier(), json(bike.identifier(), now.minusSeconds(2), 61));
        assertThat(
                        awaitState(bike, () -> query.findByVehicleId(bike.id()).isPresent())
                                .batteryPercent())
                .isEqualTo(61);
    }

    @Test
    void duplicateStaleAndOutOfOrderAreIgnored() throws Exception {
        double duplicate = count(IngestOutcome.DUPLICATE);
        double stale = count(IngestOutcome.STALE);
        Instant t = now.minusSeconds(60);
        send(bike.identifier(), json(bike.identifier(), t, 80));
        awaitState(bike, () -> query.findByVehicleId(bike.id()).isPresent());
        send(bike.identifier(), json(bike.identifier(), t, 80)); // redelivery
        send(bike.identifier(), json(bike.identifier(), t.minusSeconds(30), 95)); // older
        send(bike.identifier(), json(bike.identifier(), t.plusSeconds(10), 70)); // newer
        send(
                bike.identifier(),
                json(
                        bike.identifier(),
                        t.plusSeconds(5),
                        75)); // arrives after the newer one: out of order
        LatestTelemetry state =
                awaitState(
                        bike,
                        () ->
                                query.findByVehicleId(bike.id()).orElseThrow().batteryPercent()
                                        == 70);
        barrier();
        assertThat(state.observedAt())
                .isEqualTo(t.plusSeconds(10).truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        assertThat(query.findByVehicleId(bike.id()).orElseThrow().batteryPercent()).isEqualTo(70);
        assertThat(count(IngestOutcome.DUPLICATE)).isEqualTo(duplicate + 1);
        assertThat(count(IngestOutcome.STALE)).isEqualTo(stale + 2);
    }

    @Test
    void futureTimestampBeyondSkewIsRejectedAndDoesNotFreezeTheState() throws Exception {
        double future = count(IngestOutcome.FUTURE);
        send(bike.identifier(), json(bike.identifier(), now.plus(Duration.ofHours(1)), 10));
        barrier();
        assertThat(count(IngestOutcome.FUTURE)).isEqualTo(future + 1);
        assertThat(query.findByVehicleId(bike.id())).isEmpty();
        send(bike.identifier(), json(bike.identifier(), now.minusSeconds(1), 55));
        assertThat(
                        awaitState(bike, () -> query.findByVehicleId(bike.id()).isPresent())
                                .batteryPercent())
                .isEqualTo(55);
    }

    @Test
    void unknownVehicleIsDroppedAndNeverCreated() throws Exception {
        double unknown = count(IngestOutcome.UNKNOWN_VEHICLE);
        send("bike-not-registered", json("bike-not-registered", now, 50));
        barrier();
        assertThat(count(IngestOutcome.UNKNOWN_VEHICLE)).isEqualTo(unknown + 1);
        assertThat(
                        jdbc.sql(
                                        "SELECT count(*) FROM vehicle WHERE identifier = 'bike-not-registered'")
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void lowBatteryIsVisibleThroughTheQuery() throws Exception {
        send(bike.identifier(), json(bike.identifier(), now.minusSeconds(3), 19));
        assertThat(
                        awaitState(bike, () -> query.findByVehicleId(bike.id()).isPresent())
                                .lowBattery())
                .isTrue();
        send(bike.identifier(), json(bike.identifier(), now.minusSeconds(2), 20));
        assertThat(
                        awaitState(
                                        bike,
                                        () ->
                                                query.findByVehicleId(bike.id())
                                                                .orElseThrow()
                                                                .batteryPercent()
                                                        == 20)
                                .lowBattery())
                .isFalse();
    }

    @Test
    void faultMarksMaintenanceOnceAndRecoveryNeverClearsIt() throws Exception {
        Instant t = now.minusSeconds(60);
        send(bike.identifier(), json(bike.identifier(), t, 50, "E42"));
        awaitState(bike, () -> query.findByVehicleId(bike.id()).isPresent());
        assertThat(fleet.maintenanceCalls()).containsExactly(bike.id());
        assertThat(query.findByVehicleId(bike.id()).orElseThrow().faultCodes())
                .containsExactly("E42");

        send(bike.identifier(), json(bike.identifier(), t, 50, "E42")); // duplicate: no second call
        send(
                bike.identifier(),
                json(
                        bike.identifier(),
                        t.plusSeconds(10),
                        90)); // recovered and charged: state updates
        LatestTelemetry state =
                awaitState(
                        bike,
                        () ->
                                query.findByVehicleId(bike.id()).orElseThrow().batteryPercent()
                                        == 90);
        barrier();
        assertThat(state.faultCodes()).isEmpty();
        // Telemetry never leaves MAINTENANCE: FakeFleet fails the test if it asks for the release
        // (WW-35), and markUnderMaintenance was called exactly once.
        assertThat(fleet.maintenanceCalls()).containsExactly(bike.id());
        assertThat(fleet.underMaintenance(bike.id())).isTrue();
    }
}
