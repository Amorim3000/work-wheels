package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-29 acceptance over the running HTTP application. The scenario builds real tenant rows and
 * talks to {@code GET /api/v1/availability}; nothing is stubbed. Identifiers are suffixed so the
 * global unique constraint survives repeated runs.
 */
public class AvailabilitySearchSteps {
    private static final String AVAILABILITY = "/api/v1/availability";

    private final ApiClient api;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final FleetApi fleet;

    private OrganizationFixtures db;
    private Org org;
    private UUID department;
    private UUID hub;
    private String employeeToken;
    private Instant base;
    private final Map<String, String> identifiers = new HashMap<>();
    private final Map<String, UUID> vehicleIds = new HashMap<>();
    private final Map<String, UUID> hubs = new HashMap<>();

    @Autowired
    AvailabilitySearchSteps(
            ApiClient api, JdbcClient jdbc, TransactionTemplate tx, FleetApi fleet) {
        this.api = api;
        this.jdbc = jdbc;
        this.tx = tx;
        this.fleet = fleet;
    }

    @Given("a WW-29 search organization with a hub and an employee")
    public void organization() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("WW-29 Search Org");
        department = org.defaultDepartment();
        String employee =
                db.member("db-employee-" + UUID.randomUUID(), org.id(), department, Role.EMPLOYEE);
        employeeToken = TestTokens.token(employee, "work-wheels-employee");
        api.signInWithToken(employeeToken);
        hub = hub("Outpatient Clinic", 40.6300, -8.6500);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?").param(department).update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            return null;
        });
    }

    @Given("the WW-29 search times start at now plus 2 hours")
    public void baseTime() {
        base = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
    }

    @Given("the department quota of the WW-29 organization is {int}")
    public void quota(int value) {
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = ? WHERE id = ?")
                    .params(value, department)
                    .update();
            return null;
        });
    }

    @Given(
            "the WW-29 vehicle {string} of type {string} at the searched hub with fresh battery {int}")
    public void freshVehicle(String alias, String type, int battery) {
        UUID id = vehicle(alias, type, hub);
        telemetry(id, battery, Instant.now().minusSeconds(1));
    }

    @Given(
            "the WW-29 vehicle {string} of type {string} at the searched hub with stale battery {int}")
    public void staleVehicle(String alias, String type, int battery) {
        UUID id = vehicle(alias, type, hub);
        telemetry(id, battery, Instant.now().minusSeconds(3600));
    }

    @Given("the WW-29 vehicle {string} of type {string} at the searched hub with no telemetry")
    public void unknownVehicle(String alias, String type) {
        vehicle(alias, type, hub);
    }

    @Given(
            "the WW-29 vehicle {string} of type {string} at another WW-29 hub with fresh battery {int}")
    public void vehicleAtAnotherHub(String alias, String type, int battery) {
        UUID other =
                hubs.computeIfAbsent("another", name -> hub("Main Building", 40.6310, -8.6500));
        UUID id = vehicle(alias, type, other);
        telemetry(id, battery, Instant.now().minusSeconds(1));
    }

    @Given("the WW-29 vehicle {string} is inactive")
    public void inactive(String alias) {
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = false WHERE id = ?")
                    .param(vehicleIds.get(alias))
                    .update();
            return null;
        });
    }

    @Given("the WW-29 vehicle {string} is in maintenance")
    public void maintenance(String alias) {
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET state = 'MAINTENANCE' WHERE id = ?")
                    .param(vehicleIds.get(alias))
                    .update();
            return null;
        });
    }

    @Given(
            "the WW-29 employee books the searched hub type {string} at the base time for {int} minutes")
    public void book(String type, int minutes) {
        var response =
                api.send(
                        "POST",
                        "/api/v1/bookings",
                        """
                        {"hubId":"%s","type":"%s","start":"%s","durationMinutes":%d}
                        """
                                .formatted(hub, type, base, minutes));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    @When(
            "I search availability for type {string} at the base time plus {int} minutes for {int} minutes")
    public void searchAtBase(String type, int offsetMinutes, int duration) {
        search(hub, type, base.plusSeconds(offsetMinutes * 60L).toString(), duration);
    }

    @When("I search availability for type {string} starting at {string} for {int} minutes")
    public void searchAtRaw(String type, String start, int duration) {
        search(hub, type, start, duration);
    }

    @When(
            "I search availability without a hub for type {string} starting at {string} for {int} minutes")
    public void searchWithoutHub(String type, String start, int duration) {
        search(null, type, start, duration);
    }

    @When(
            "I search availability for type {string} for the hub {string} at the base time plus {int} minutes for {int} minutes")
    public void searchAtHub(String type, String hubId, int offsetMinutes, int duration) {
        search(
                UUID.fromString(hubId),
                type,
                base.plusSeconds(offsetMinutes * 60L).toString(),
                duration);
    }

    @When("the WW-29 caller is signed in as a client manager")
    public void clientManager() {
        String subject =
                db.member(
                        "db-manager-" + UUID.randomUUID(),
                        org.id(),
                        department,
                        Role.CLIENT_MANAGER);
        api.signInWithToken(TestTokens.token(subject, "work-wheels-client-manager"));
    }

    @Then("the availability response status is {int}")
    public void responseStatus(int status) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(status);
    }

    @Then("the listed availability identifiers are exactly {string}")
    public void listedExactly(String aliases) {
        assertThat(listedIdentifiers())
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(aliases.split(",\\s*")).map(identifiers::get).toList());
    }

    @Then("the listed availability identifiers are none")
    public void listedNone() {
        assertThat(listedIdentifiers()).isEmpty();
    }

    @Then("the availability vehicle {string} shows battery {int}")
    public void showsBattery(String alias, int percent) {
        assertThat(
                        read(
                                "$.vehicles[?(@.identifier == '"
                                        + identifiers.get(alias)
                                        + "')].batteryPercent"))
                .containsExactly(percent);
        assertThat(
                        read(
                                "$.vehicles[?(@.identifier == '"
                                        + identifiers.get(alias)
                                        + "')].batteryUnknown"))
                .containsExactly(false);
    }

    @Then("the availability vehicle {string} shows unknown battery")
    public void showsUnknownBattery(String alias) {
        assertThat(
                        read(
                                "$.vehicles[?(@.identifier == '"
                                        + identifiers.get(alias)
                                        + "')].batteryUnknown"))
                .containsExactly(true);
        assertThat(
                        read(
                                "$.vehicles[?(@.identifier == '"
                                        + identifiers.get(alias)
                                        + "')].batteryPercent"))
                .containsExactly((Object) null);
    }

    @Then("the availability response reason is {string}")
    public void reason(String value) {
        assertThat((Object) JsonPath.read(api.last().body(), "$.reason")).isEqualTo(value);
    }

    @Then("the availability response reason is empty")
    public void reasonEmpty() {
        Object value = JsonPath.read(api.last().body(), "$.reason");
        assertThat(value).isNull();
    }

    @Then("the availability next free start is the base time plus {int} minutes")
    public void nextFreeStart(int minutes) {
        assertThat((String) JsonPath.read(api.last().body(), "$.alternatives.nextFreeStart.start"))
                .isEqualTo(base.plusSeconds(minutes * 60L).toString());
    }

    @Then("the availability response has no other hubs")
    public void noOtherHubs() {
        List<?> hubsFound = JsonPath.read(api.last().body(), "$.alternatives.otherHubs");
        assertThat(hubsFound).isEmpty();
    }

    @Then("the availability error code is {string}")
    public void errorCode(String code) {
        assertThat((String) JsonPath.read(api.last().body(), "$.code")).isEqualTo(code);
    }

    @Then("the availability error lists fields {string}")
    public void errorFields(String expected) {
        List<String> fields = JsonPath.read(api.last().body(), "$.fields[*].field");
        assertThat(fields)
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(expected.split(",\\s*")).toList());
    }

    // ---- helpers ------------------------------------------------------------------------------

    private void search(UUID hubId, String type, String start, int duration) {
        String query =
                "?type="
                        + encode(type)
                        + "&start="
                        + encode(start)
                        + "&durationMinutes="
                        + duration;
        if (hubId != null) {
            query = "?hubId=" + hubId + "&" + query.substring(1);
        }
        api.send("GET", AVAILABILITY + query, null);
    }

    private List<String> listedIdentifiers() {
        return JsonPath.read(api.last().body(), "$.vehicles[*].identifier");
    }

    private List<Object> read(String path) {
        return JsonPath.read(api.last().body(), path);
    }

    private UUID hub(String name, double latitude, double longitude) {
        UUID id = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude,"
                                    + " physical_capacity, version) VALUES (?, ?, ?, 'Aveiro', ?, ?, 20, 0)")
                    .params(id, org.id(), name + " " + id, latitude, longitude)
                    .update();
            return null;
        });
        return id;
    }

    private UUID vehicle(String alias, String type, UUID atHub) {
        String actual = alias + "-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id =
                fleet.registerIfAbsent(actual, type, Map.of("model", "Model X"), org.id(), atHub)
                        .id();
        identifiers.put(alias, actual);
        vehicleIds.put(alias, id);
        return id;
    }

    private void telemetry(UUID vehicleId, int percent, Instant observedAt) {
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked,"
                                    + " fault_codes, observed_at, received_at)"
                                    + " VALUES (?, ?, ?, false, '{}', ?, ?)")
                    .params(
                            vehicleId,
                            percent,
                            hub.toString(),
                            java.sql.Timestamp.from(observedAt),
                            java.sql.Timestamp.from(Instant.now()))
                    .update();
            return null;
        });
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
