package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.json;
import static pt.ua.workwheels.telemetry.support.TelemetryFixtures.publish;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.adapter.mqtt.MqttHealthIndicator;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;

/**
 * WW-59 + WW-25 together, nothing stubbed: a vehicle registered over HTTP, a real MQTT message
 * through a real Mosquitto container, and the vehicle's lifecycle state read back over HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    pt.ua.workwheels.support.FleetTestConfiguration.class
})
class TelemetryFleetEndToEndIT {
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

    @LocalServerPort int port;
    @Autowired LatestTelemetryQuery query;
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

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void faultReportedOverMqttMovesTheRegisteredVehicleToMaintenance() throws Exception {
        String identifier = "E2E-" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> created =
                fleetManagerRequest(
                        "POST",
                        "/api/v1/vehicles",
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"E2E\"}}");
        assertThat(created.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(JsonPath.read(created.body(), "$.id"));
        assertThat((String) JsonPath.read(created.body(), "$.state")).isEqualTo("AVAILABLE");

        publish(
                BROKER.uri(),
                "fleet/" + identifier + "/telemetry",
                json(identifier, Instant.now().minusSeconds(2), 15, "E42"));

        await().atMost(Duration.ofSeconds(20)).until(() -> query.findByVehicleId(id).isPresent());
        var telemetry = query.findByVehicleId(id).orElseThrow();
        assertThat(telemetry.batteryPercent()).isEqualTo(15);
        assertThat(telemetry.lowBattery()).isTrue();
        assertThat(telemetry.faultCodes()).containsExactly("E42");

        HttpResponse<String> listed = fleetManagerRequest("GET", "/api/v1/vehicles", null);
        List<Map<String, Object>> matches =
                JsonPath.read(listed.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).hasSize(1);
        assertThat(matches.get(0)).containsEntry("state", "MAINTENANCE");

        // Recovery message: telemetry updates, lifecycle state is never cleared by telemetry (BR6).
        publish(
                BROKER.uri(),
                "fleet/" + identifier + "/telemetry",
                json(identifier, Instant.now().minusSeconds(1), 90));
        await().atMost(Duration.ofSeconds(20))
                .until(() -> query.findByVehicleId(id).orElseThrow().batteryPercent() == 90);
        listed = fleetManagerRequest("GET", "/api/v1/vehicles", null);
        matches = JsonPath.read(listed.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches.get(0)).containsEntry("state", "MAINTENANCE");
    }

    private HttpResponse<String> fleetManagerRequest(String method, String path, String body)
            throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Authorization", "Bearer " + TestTokens.fleetManager())
                        .header("Accept", "application/json");
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
