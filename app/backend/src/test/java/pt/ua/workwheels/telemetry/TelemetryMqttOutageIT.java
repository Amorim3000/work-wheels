package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.json;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.publish;

import java.time.Duration;
import java.time.Instant;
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
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.support.FakeFleet;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;
import pt.ua.workwheels.telemetry.support.TelemetryTestConfiguration;

/**
 * The application starts with no broker, connects when one appears, and recovers from a broker
 * restart.
 */
@SpringBootTest
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    TelemetryTestConfiguration.class
})
class TelemetryMqttOutageIT {
    private static final MosquittoBroker BROKER =
            new MosquittoBroker(); // deliberately not started yet

    @DynamicPropertySource
    static void mqtt(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.telemetry.mqtt.enabled", () -> "true");
        registry.add("work-wheels.telemetry.mqtt.broker-uri", BROKER::uri);
    }

    @Autowired FakeFleet fleet;
    @Autowired JdbcClient jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired LatestTelemetryQuery query;
    @Autowired MqttHealthIndicator health;

    private boolean connected() {
        return health.health().getStatus().equals(Status.UP);
    }

    @Test
    void startsWithoutBrokerThenConnectsAndSurvivesRestart() throws Exception {
        // Reaching this line means the context started although nothing listens on the broker port.
        assertThat(connected()).isFalse();
        VehicleRef bike = fleet.register("bike-outage");
        TelemetryFixtures.insertVehicle(tx, jdbc, bike);
        Instant now = Instant.now();
        try {
            BROKER.start();
            await().atMost(Duration.ofSeconds(60)).until(this::connected);
            publish(
                    BROKER.uri(),
                    "fleet/bike-outage/telemetry",
                    json("bike-outage", now.minusSeconds(30), 80));
            await().atMost(Duration.ofSeconds(10))
                    .until(() -> query.findByVehicleId(bike.id()).isPresent());

            BROKER.stop();
            await().atMost(Duration.ofSeconds(30)).until(() -> !connected());

            BROKER.start();
            await().atMost(Duration.ofSeconds(60)).until(this::connected);
            publish(
                    BROKER.uri(),
                    "fleet/bike-outage/telemetry",
                    json("bike-outage", now.minusSeconds(10), 42));
            await().atMost(Duration.ofSeconds(10))
                    .until(() ->
                            query.findByVehicleId(bike.id()).orElseThrow().batteryPercent() == 42);
        } finally {
            BROKER.stop();
        }
    }
}
