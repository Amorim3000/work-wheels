package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;

/**
 * WW-28 AC6 through the real ingestion port and the HTTP API: a battery drop or a movement with no
 * trip raises one alert per reading, a vehicle in a trip raises none, a silent vehicle shows as
 * offline until a fresh reading arrives, and only a fleet manager reads or dismisses alerts.
 * Thresholds are the defaults (W28-D3, approved 20 Dec): 15 points within 10 min; any movement.
 */
@SpringBootTest(properties = "work-wheels.booking.reassignment-sweep-ms=86400000")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TelemetryAlertIT {
    private static final MosquittoBroker BROKER = new MosquittoBroker().start();
    private static final GeoPosition HERE =
            new GeoPosition(new BigDecimal("40.630000"), new BigDecimal("-8.650000"));
    // About 111 m north.
    private static final GeoPosition NORTH =
            new GeoPosition(new BigDecimal("40.631000"), new BigDecimal("-8.650000"));

    @DynamicPropertySource
    static void mqtt(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.telemetry.mqtt.enabled", () -> "true");
        registry.add("work-wheels.telemetry.mqtt.broker-uri", BROKER::uri);
    }

    @AfterAll
    static void stopBroker() {
        BROKER.stop();
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;
    @Autowired private TelemetryIngestion ingestion;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    // Operator organization and department of migration V4.
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID FLEET_OPERATIONS =
            UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
    private String manager;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Telemetry Alert Org " + UUID.randomUUID());
        hubId = UUID.randomUUID();
        manager =
                TestTokens.token(
                        db.member(OPERATOR, FLEET_OPERATIONS, Role.FLEET_MANAGER),
                        "work-wheels-fleet-manager");
        db.system(() ->
                jdbc.sql(
                                "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                        + " VALUES (?, ?, 'Alert Hub', 'Aveiro', 40.63, -8.65, 10, 0)")
                        .params(hubId, org.id())
                        .update());
    }

    private String bike(String state) {
        String identifier = "WW-AL-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hubId);
        db.system(() ->
                jdbc.sql("UPDATE vehicle SET active = true, state = ? WHERE identifier = ?")
                        .params(state, identifier)
                        .update());
        return identifier;
    }

    private void reading(String identifier, Instant at, int battery, GeoPosition position) {
        ingestion.ingest(
                new VehicleObservation(
                        identifier, at, battery, hubId.toString(), true, List.of(), position));
    }

    private Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private MockHttpServletResponse alerts(String token) throws Exception {
        return mvc.perform(
                        get("/api/v1/telemetry-alerts")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn()
                .getResponse();
    }

    private List<Map<String, Object>> alertsOf(String identifier) throws Exception {
        MockHttpServletResponse r = alerts(manager);
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        return JsonPath.read(
                r.getContentAsString(), "$.alerts[?(@.vehicleIdentifier == '" + identifier + "')]");
    }

    private List<Map<String, Object>> raisedFor(String identifier) throws Exception {
        return alertsOf(identifier).stream().filter(a -> !"OFFLINE".equals(a.get("kind"))).toList();
    }

    @Test
    void aBatteryDropWithNoTripRaisesOneAlertEvenIfTheReadingIsRedelivered() throws Exception {
        String bike = bike("AVAILABLE");
        Instant t0 = now().minusSeconds(60);
        reading(bike, t0, 80, HERE);
        reading(bike, t0.plusSeconds(30), 60, HERE);
        reading(bike, t0.plusSeconds(30), 60, HERE); // redelivery (AC3)

        List<Map<String, Object>> alerts = alertsOf(bike);
        assertThat(alerts).hasSize(1);
        assertThat(alerts.getFirst())
                .containsEntry("kind", "BATTERY_DROP")
                .containsEntry("dismissible", true);
        assertThat((String) alerts.getFirst().get("detail")).contains("80%").contains("60%");
    }

    @Test
    void aSmallOrSlowDropAndAnyChangeDuringATripRaiseNothing() throws Exception {
        String small = bike("AVAILABLE");
        Instant t0 = now().minusSeconds(900);
        reading(small, t0, 80, HERE);
        reading(small, t0.plusSeconds(30), 66, HERE); // 14 points
        String slow = bike("AVAILABLE");
        reading(slow, t0, 80, HERE);
        reading(slow, t0.plus(Duration.ofMinutes(10)), 50, HERE); // window not shorter than 10 min
        String riding = bike("IN_USE");
        reading(riding, t0, 80, HERE);
        reading(riding, t0.plusSeconds(30), 40, NORTH);

        assertThat(raisedFor(small)).isEmpty();
        assertThat(raisedFor(slow)).isEmpty();
        // The readings are old on purpose, so OFFLINE may be listed; only raised alerts count here.
        assertThat(raisedFor(riding)).isEmpty();
    }

    @Test
    void movementWithNoTripRaisesAnAlertThatTheManagerDismisses() throws Exception {
        String bike = bike("RESERVED");
        Instant t0 = now().minusSeconds(40);
        reading(bike, t0, 80, HERE);
        reading(bike, t0.plusSeconds(10), 80, NORTH);

        List<Map<String, Object>> alerts = alertsOf(bike);
        assertThat(alerts)
                .singleElement()
                .satisfies(a -> {
                    assertThat(a).containsEntry("kind", "MOVEMENT_WITHOUT_TRIP");
                    assertThat((String) a.get("detail")).contains("111 m");
                });
        String id = (String) alerts.getFirst().get("id");

        String employee =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        "work-wheels-employee");
        assertThat(dismiss(id, employee).getStatus()).isEqualTo(403);
        assertThat(dismiss(id, manager).getStatus()).isEqualTo(204);
        assertThat(alertsOf(bike)).isEmpty();
        MockHttpServletResponse again = dismiss(id, manager);
        assertThat(again.getStatus()).isEqualTo(404);
        assertThat(again.getContentAsString()).contains("ALERT_NOT_FOUND");
        assertThat(dismiss(UUID.randomUUID().toString(), manager).getStatus()).isEqualTo(404);
    }

    @Test
    void aSilentVehicleIsOfflineUntilAFreshReadingArrives() throws Exception {
        String bike = bike("AVAILABLE");
        Instant old = now().minusSeconds(120);
        reading(bike, old, 80, HERE);
        db.system(() ->
                jdbc.sql(
                                "UPDATE vehicle_telemetry_state SET received_at = ? WHERE vehicle_id ="
                                        + " (SELECT id FROM vehicle WHERE identifier = ?)")
                        .params(java.sql.Timestamp.from(old), bike)
                        .update());

        assertThat(alertsOf(bike))
                .singleElement()
                .satisfies(a -> {
                    assertThat(a)
                            .containsEntry("kind", "OFFLINE")
                            .containsEntry("dismissible", false);
                    assertThat(a.get("id")).isNull();
                });

        reading(bike, now(), 80, HERE);
        assertThat(alertsOf(bike)).isEmpty();
    }

    @Test
    void anInactiveOrRetiredVehicleIsNotReportedOffline() throws Exception {
        String inactive = bike("AVAILABLE");
        String retired = bike("RETIRED");
        Instant old = now().minusSeconds(600);
        reading(inactive, old, 80, HERE);
        reading(retired, old, 80, HERE);
        db.system(() ->
                jdbc.sql("UPDATE vehicle SET active = false WHERE identifier = ?")
                        .param(inactive)
                        .update());

        assertThat(alertsOf(inactive)).isEmpty();
        assertThat(alertsOf(retired)).isEmpty();
    }

    @Test
    void onlyAFleetManagerReadsAlerts() throws Exception {
        String clientManager =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER),
                        "work-wheels-client-manager");
        assertThat(alerts(clientManager).getStatus()).isEqualTo(403);
        assertThat(
                        mvc.perform(get("/api/v1/telemetry-alerts"))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(401);
    }

    private MockHttpServletResponse dismiss(String id, String token) throws Exception {
        return mvc.perform(
                        post("/api/v1/telemetry-alerts/" + id + "/dismiss")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn()
                .getResponse();
    }
}
