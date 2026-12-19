package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * WW-28 AC6 (Test WW-171). Readings go through the real ingestion port; the alerts are read through
 * the API as a fleet manager. Each scenario names its vehicles; the real identifiers are unique per
 * run. Thresholds are the defaults, the owner's proposal pending the PO (W28-D3).
 */
public class TelemetryAlertSteps {
    private static final String ALERTS = "/api/v1/telemetry-alerts";
    private static final BigDecimal LAT = new BigDecimal("40.630000");
    private static final BigDecimal LON = new BigDecimal("-8.650000");

    private final ApiClient api;
    private final VehicleFixtures fixtures;
    private final TelemetryIngestion ingestion;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Map<String, String> identifiers = new HashMap<>();
    private final Map<String, Instant> lastAt = new HashMap<>();
    private final Map<String, Integer> lastBattery = new HashMap<>();
    private final Map<String, GeoPosition> lastPosition = new HashMap<>();

    @Autowired
    TelemetryAlertSteps(
            ApiClient api,
            VehicleFixtures fixtures,
            TelemetryIngestion ingestion,
            JdbcClient jdbc,
            TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.api = api;
        this.fixtures = fixtures;
        this.ingestion = ingestion;
    }

    private String id(String name) {
        return identifiers.get(name);
    }

    @Given("an active vehicle {string} that is {word}")
    public void vehicle(String name, String state) {
        String identifier = "WW-AL-" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> created =
                api.send(
                        "POST",
                        "/api/v1/vehicles",
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"Alert\"}}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        fixtures.setActive(identifier, true);
        fixtures.setState(identifier, state);
        identifiers.put(name, identifier);
    }

    private void read(String name, Instant at, int battery, GeoPosition position) {
        ingestion.ingest(
                new VehicleObservation(
                        id(name), at, battery, "hub-alerts", true, List.of(), position));
        lastAt.put(name, at);
        lastBattery.put(name, battery);
        lastPosition.put(name, position);
    }

    @Given("{string} reports {int} percent battery at its parking spot")
    public void firstReading(String name, int battery) {
        read(
                name,
                Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(40),
                battery,
                new GeoPosition(LAT, LON));
    }

    @When("{string} reports {int} percent battery {int} seconds later")
    public void batteryLater(String name, int battery, int seconds) {
        read(name, lastAt.get(name).plusSeconds(seconds), battery, lastPosition.get(name));
    }

    @When("the same reading of {string} is delivered again")
    public void redelivered(String name) {
        read(name, lastAt.get(name), lastBattery.get(name), lastPosition.get(name));
    }

    @When("{string} reports a position about {int} m north {int} seconds later")
    public void moved(String name, int meters, int seconds) {
        // One metre of latitude is about 1/111195 of a degree.
        BigDecimal degrees = BigDecimal.valueOf(meters / 111_195.0);
        GeoPosition before = lastPosition.get(name);
        read(
                name,
                lastAt.get(name).plusSeconds(seconds),
                lastBattery.get(name),
                new GeoPosition(before.latitude().add(degrees), before.longitude()));
    }

    @Given("{string} last reported {int} minutes ago")
    public void silent(String name, int minutes) {
        read(
                name,
                Instant.now().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofMinutes(minutes)),
                80,
                new GeoPosition(LAT, LON));
        // The server clock too: a reading that arrived just now is not offline (BR5, worse of both
        // clocks).
        TenantContext.system(() ->
                tx.execute(status ->
                        jdbc.sql(
                                        "UPDATE vehicle_telemetry_state SET received_at = now() - make_interval(mins => ?)"
                                                + " WHERE vehicle_id = (SELECT id FROM vehicle WHERE identifier = ?)")
                                .params(minutes, id(name))
                                .update()));
    }

    @When("{string} reports again now")
    public void reportsNow(String name) {
        read(name, Instant.now().truncatedTo(ChronoUnit.MILLIS), 80, lastPosition.get(name));
    }

    private List<Map<String, Object>> alertsOf(String name) {
        HttpResponse<String> response = api.send("GET", ALERTS, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonPath.read(
                response.body(), "$.alerts[?(@.vehicleIdentifier == '" + id(name) + "')]");
    }

    @Then("the vehicle alerts show {string} once for {string}")
    public void shownOnce(String kind, String name) {
        assertThat(alertsOf(name)).extracting(a -> a.get("kind")).containsExactly(kind);
    }

    @Then("the vehicle alerts show nothing for {string}")
    public void nothing(String name) {
        assertThat(alertsOf(name)).isEmpty();
    }

    @Then("the vehicle alerts show nothing raised for {string}")
    public void nothingRaised(String name) {
        assertThat(alertsOf(name))
                .extracting(a -> a.get("kind"))
                .doesNotContain("BATTERY_DROP", "MOVEMENT_WITHOUT_TRIP");
    }

    @When("I dismiss the {string} alert of {string}")
    public void dismiss(String kind, String name) {
        String alertId =
                alertsOf(name).stream()
                        .filter(a -> kind.equals(a.get("kind")))
                        .map(a -> (String) a.get("id"))
                        .findFirst()
                        .orElseThrow();
        HttpResponse<String> response = api.send("POST", ALERTS + "/" + alertId + "/dismiss", null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
    }

    @When("I ask for the vehicle alerts")
    public void ask() {
        api.send("GET", ALERTS, null);
    }

    @Then("the vehicle alerts are refused with {int}")
    public void refused(int status) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(status);
    }
}
