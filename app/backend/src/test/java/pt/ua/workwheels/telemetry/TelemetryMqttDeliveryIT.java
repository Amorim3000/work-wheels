package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.json;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.publish;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.adapter.mqtt.MqttHealthIndicator;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.support.FakeFleet;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;
import pt.ua.workwheels.telemetry.support.TelemetryTestConfiguration;

/**
 * Delivery guarantees against a real Mosquitto (F-16 and manual acknowledgement): a rejected
 * SUBSCRIBE is reported as unhealthy and retried until the broker allows it; a transient
 * persistence failure leaves the QoS 1 message unacknowledged and it is delivered again, so it is
 * neither lost nor applied twice. At-least-once plus idempotent ingestion: no exactly-once claim.
 */
@SpringBootTest
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    TelemetryTestConfiguration.class,
    TelemetryMqttDeliveryIT.FailingIngestion.class
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TelemetryMqttDeliveryIT {
    private static final MosquittoBroker BROKER = MosquittoBroker.denyingSubscribe().start();
    static final AtomicInteger FAILURES_LEFT = new AtomicInteger();
    static final AtomicInteger ATTEMPTS = new AtomicInteger();

    @DynamicPropertySource
    static void mqtt(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.telemetry.mqtt.enabled", () -> "true");
        registry.add("work-wheels.telemetry.mqtt.broker-uri", BROKER::uri);
    }

    @AfterAll
    static void stopBroker() {
        BROKER.stop();
    }

    /**
     * Wraps the real ingestion: the first FAILURES_LEFT calls fail like a transient database error.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class FailingIngestion {
        @Bean
        static BeanPostProcessor failingIngestion() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof TelemetryIngestion real)) return bean;
                    return (TelemetryIngestion)
                            observation -> {
                                ATTEMPTS.incrementAndGet();
                                if (FAILURES_LEFT.getAndUpdate(n -> Math.max(0, n - 1)) > 0)
                                    throw new IllegalStateException(
                                            "transient persistence failure");
                                return real.ingest(observation);
                            };
                }
            };
        }
    }

    @Autowired FakeFleet fleet;
    @Autowired JdbcClient jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired LatestTelemetryQuery query;
    @Autowired MqttHealthIndicator health;

    @Test
    @Order(1)
    void rejectedSubscribeIsUnhealthyAndRecoversOnceTheBrokerAllowsIt() throws Exception {
        // Connected, but the broker answered the SUBSCRIBE with "not authorized": the consumer must
        // not report UP.
        await().atMost(Duration.ofSeconds(30))
                .until(() ->
                        health.health()
                                .getDetails()
                                .get("mqtt")
                                .equals("connected, not subscribed"));
        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);

        // The broker policy is fixed (new broker on the same port); the client reconnects and
        // subscribes again.
        BROKER.restartAllowingSubscribe();
        await().atMost(Duration.ofSeconds(90))
                .until(() -> health.health().getStatus().equals(Status.UP));

        VehicleRef bike = fleet.register("bike-suback");
        TelemetryFixtures.insertVehicle(tx, jdbc, bike);
        publish(
                BROKER.uri(),
                "fleet/bike-suback/telemetry",
                json("bike-suback", Instant.now().minusSeconds(5), 77));
        await().atMost(Duration.ofSeconds(10))
                .until(() -> query.findByVehicleId(bike.id()).isPresent());
    }

    @Test
    @Order(2)
    void transientPersistenceFailureIsRedeliveredAndAppliedOnce() throws Exception {
        // Order(1) left an ordinary broker running.
        await().atMost(Duration.ofSeconds(90))
                .until(() -> health.health().getStatus().equals(Status.UP));
        VehicleRef bike = fleet.register("bike-redeliver");
        TelemetryFixtures.insertVehicle(tx, jdbc, bike);
        FAILURES_LEFT.set(1);
        int before = ATTEMPTS.get();

        publish(
                BROKER.uri(),
                "fleet/bike-redeliver/telemetry",
                json("bike-redeliver", Instant.now().minusSeconds(5), 61));

        await().atMost(Duration.ofSeconds(90))
                .until(() -> query.findByVehicleId(bike.id()).isPresent());
        assertThat(query.findByVehicleId(bike.id()).orElseThrow().batteryPercent()).isEqualTo(61);
        assertThat(ATTEMPTS.get() - before)
                .as("one failed attempt, then the redelivery")
                .isEqualTo(2);
    }
}
