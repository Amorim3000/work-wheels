package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.application.TelemetryService;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Steps for WW-105 (features/organization/hubs.feature). Every When goes through the real HTTP API;
 * Given steps that have no product operation yet (allocation, trips, rule capacity) write rows
 * through {@link HubFixtures}; Then steps read the HTTP response or persisted rows. Organizations,
 * personas and vehicle identifiers are created per scenario with random suffixes, so scenarios do
 * not depend on each other.
 */
public class HubSteps {
    private static final String HUBS = "/api/v1/hubs";
    private static final String OPERATOR = "bf1e5b18-4b4e-42df-874e-899838608531";
    private static final Pattern VEHICLE_GIVEN =
            Pattern.compile(
                    "(unallocated and at no hub)|allocated to \\\"([^\\\"]*)\\\", (AVAILABLE|IN_USE)(?: and at no hub|, no hub)|allocated to \\\"([^\\\"]*)\\\", parked at \\\"([^\\\"]*)\\\"");

    private final ApiClient api;
    private final HubFixtures fx;
    private final TelemetryIngestion telemetry;
    private final Map<String, UUID> organizations = new LinkedHashMap<>();
    private final Map<String, UUID> hubs = new HashMap<>();
    private final Map<String, String> identifiers = new HashMap<>();
    private final Map<String, UUID> vehicles = new HashMap<>();
    private final List<String> subjects = new ArrayList<>();
    private Function<UUID, HttpResponse<String>> lastOperation;
    private List<HttpResponse<String>> concurrent;

    /** Set by the unfiltered list step, read by "every listed hub belongs to". */
    private boolean lastListUnfiltered;

    @Autowired
    HubSteps(
            ApiClient api,
            JdbcClient jdbc,
            TransactionTemplate tx,
            FleetApi fleet,
            LatestTelemetryStore store,
            TelemetryMetrics metrics,
            pt.ua.workwheels.telemetry.domain.FaultOutbox faults) {
        this.api = api;
        this.fx = new HubFixtures(jdbc, tx);
        // The MQTT consumer is off in tests; the same ingestion service the consumer calls is built
        // here from the real beans, so an observation goes through the production code path.
        this.telemetry =
                new TelemetryService(
                        fleet,
                        store,
                        faults,
                        metrics,
                        Clock.systemUTC(),
                        Duration.ofMinutes(5),
                        // The lag metric is not asserted here, so it is recorded at once (WW-117).
                        Runnable::run);
    }

    @After
    public void forgetPersonas() {
        subjects.forEach(FleetTestConfiguration.SCENARIO_MEMBERSHIPS::remove);
    }

    // ---- organizations, personas -----------------------------------------------------------

    @Given("the client organizations {string} and {string} exist")
    public void organizations(String a, String b) {
        organizations.put(a, fx.clientOrganization(a));
        organizations.put(b, fx.clientOrganization(b));
    }

    // ---- shared with RulesSteps (WW-23), which builds on the same scenario organizations ------

    /** The scenario organization of that alias. */
    public UUID organizationId(String alias) {
        return org(alias);
    }

    /** Every organization this scenario created, by alias. */
    public java.util.Map<String, UUID> organizations() {
        return java.util.Collections.unmodifiableMap(organizations);
    }

    public void registerOrganization(String alias, UUID id) {
        organizations.put(alias, id);
    }

    public UUID hubId(String name) {
        return hub(name);
    }

    public boolean hasHub(String name) {
        return hubs.containsKey(name);
    }

    /** A signed token for a client-side persona of the scenario organization. */
    public String clientPersonaToken(Role role, String organization) {
        return persona(role, organization);
    }

    private UUID org(String alias) {
        UUID id = organizations.get(alias);
        assertThat(id).as("organization %s", alias).isNotNull();
        return id;
    }

    private String persona(Role role, String organization) {
        String subject =
                role.name().toLowerCase().replace('_', '-')
                        + "-"
                        + UUID.randomUUID().toString().substring(0, 8);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                subject,
                List.of(
                        new Membership(
                                subject,
                                role,
                                org(organization),
                                UUID.randomUUID(),
                                organization,
                                "Synthetic")));
        subjects.add(subject);
        String group =
                role == Role.CLIENT_MANAGER ? "work-wheels-client-manager" : "work-wheels-employee";
        return TestTokens.token(subject, group);
    }

    private static final Pattern CLIENT_PERSONA =
            Pattern.compile("(a client manager|an employee) of \"([^\"]*)\"");

    @Given(
            "^I am signed in as (an operator technician|a platform admin only|an anonymous caller|(?:a client manager|an employee) of \"[^\"]*\")$")
    public void signedInAs(String who) {
        switch (who) {
            case "an operator technician" -> api.signInWithToken(TestTokens.technician());
            case "a platform admin only" -> api.signInWithToken(TestTokens.admin());
            case "an anonymous caller" -> api.signInWithToken(null);
            default -> {
                Matcher m = CLIENT_PERSONA.matcher(who);
                assertThat(m.matches()).isTrue();
                api.signInWithToken(
                        persona(
                                m.group(1).equals("a client manager")
                                        ? Role.CLIENT_MANAGER
                                        : Role.EMPLOYEE,
                                m.group(2)));
            }
        }
    }

    // ---- fixtures --------------------------------------------------------------------------

    @Given("{string} has a hub {string} with physical capacity {int}")
    public void hubFixture(String organization, String name, int capacity) {
        hubs.putIfAbsent(name, fx.hub(org(organization), name, capacity));
    }

    @Given("{string} has a hub {string} with physical capacity {int} and rule capacity {int}")
    public void hubWithRule(String organization, String name, int capacity, int rule) {
        hubs.put(name, fx.hub(org(organization), name, capacity, rule));
    }

    @Given("{string} has {int} vehicles parked at {string}")
    public void parked(String organization, int n, String hub) {
        fx.vehicles(n, org(organization), hub(hub));
    }

    @Given("{string} has {int} allocated vehicles at no hub")
    public void allocated(String organization, int n) {
        fx.vehicles(n, org(organization), null);
    }

    @Given("{string} has {int} allocated vehicles")
    public void allocatedOnly(String organization, int n) {
        allocated(organization, n);
    }

    @Given("{string} has no hubs and {int} allocated vehicles at no hub")
    public void noHubsAndAllocated(String organization, int n) {
        assertThat(fx.hubCount(org(organization))).isZero();
        allocated(organization, n);
    }

    @Given("{string} has allocated vehicles at no hub: {}")
    public void allocatedByState(String organization, String spec) {
        for (String part : spec.split(",\\s*")) {
            String[] words = part.trim().split(" ");
            int n = Integer.parseInt(words[0]);
            boolean inactive = words[1].equals("inactive");
            String state = inactive ? words[2] : words[1];
            for (int i = 0; i < n; i++) {
                fx.vehicle(org(organization), state, !inactive, null);
            }
        }
    }

    @Given("{string} has vehicles parked at {string} in states {string} of which {int} is inactive")
    public void parkedInStates(String organization, String hub, String states, int inactive) {
        String[] list = states.split(",\\s*");
        for (int i = 0; i < list.length; i++) {
            fx.vehicle(org(organization), list[i], i >= inactive, hub(hub));
        }
    }

    @Given("^the vehicle \"([^\"]*)\" is ((?:unallocated and|allocated to \").*)$")
    public void vehicleSituation(String alias, String situation) {
        Matcher m = VEHICLE_GIVEN.matcher(situation);
        assertThat(m.matches()).as("vehicle situation: %s", situation).isTrue();
        if (m.group(1) != null) {
            vehicle(alias, null, "AVAILABLE", null);
        } else if (m.group(2) != null) {
            vehicle(alias, org(m.group(2)), m.group(3), null);
        } else {
            vehicle(alias, org(m.group(4)), "AVAILABLE", hub(m.group(5)));
        }
    }

    @Given("the vehicles {string} and {string} are allocated to {string}, AVAILABLE and at no hub")
    public void twoVehicles(String a, String b, String organization) {
        vehicle(a, org(organization), "AVAILABLE", null);
        vehicle(b, org(organization), "AVAILABLE", null);
    }

    private UUID vehicle(String alias, UUID organization, String state, UUID hub) {
        String identifier = alias + "-" + UUID.randomUUID().toString().substring(0, 8);
        identifiers.put(alias, identifier);
        UUID id = fx.vehicle(identifier, organization, state, true, hub);
        vehicles.put(alias, id);
        return id;
    }

    private UUID hub(String name) {
        UUID id = hubs.get(name);
        assertThat(id).as("hub %s", name).isNotNull();
        return id;
    }

    // ---- registration ----------------------------------------------------------------------

    @When(
            "I register a hub for {string} named {string}, location {string}, latitude {bigdecimal}, longitude {bigdecimal} and physical capacity {bigdecimal}")
    public void register(
            String organization,
            String name,
            String location,
            BigDecimal lat,
            BigDecimal lon,
            BigDecimal capacity) {
        HttpResponse<String> r =
                api.send(
                        "POST",
                        HUBS,
                        json(
                                Map.of(
                                        "organizationId", org(organization).toString(),
                                        "name", name,
                                        "location", location,
                                        "latitude", lat,
                                        "longitude", lon,
                                        "physicalCapacity", capacity)));
        if (r.statusCode() == 201) {
            hubs.putIfAbsent(name.strip(), UUID.fromString(JsonPath.read(r.body(), "$.id")));
        }
    }

    /** The examples write a name with surrounding spaces in quotes: {@code " North Gate "}. */
    @When(
            "^I register a hub for \"([^\"]*)\" named \"\"(.*)\"\", location \"([^\"]*)\", latitude (\\S+), longitude (\\S+) and physical capacity (\\S+)$")
    public void registerQuotedName(
            String organization,
            String name,
            String location,
            String lat,
            String lon,
            String capacity) {
        register(
                organization,
                name,
                location,
                new BigDecimal(lat),
                new BigDecimal(lon),
                new BigDecimal(capacity));
    }

    @When("I register a hub {string} for {string} with capacity {int}")
    public void registerShort(String name, String organization, int capacity) {
        register(
                organization,
                name,
                "Gate",
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.valueOf(capacity));
    }

    @When(
            "I register a hub with organization {string}, name {string}, location {string}, latitude {string}, longitude {string} and physical capacity {string}")
    public void registerRaw(
            String organization,
            String name,
            String location,
            String lat,
            String lon,
            String capacity) {
        Map<String, Object> body = new LinkedHashMap<>();
        switch (organization) {
            case "(missing)" -> {}
            case "(operator Work Wheels)" -> body.put("organizationId", OPERATOR);
            case "(random id)" -> body.put("organizationId", UUID.randomUUID().toString());
            default -> body.put("organizationId", org(organization).toString());
        }
        body.put(
                "name",
                switch (name) {
                    case "(spaces)" -> "   ";
                    case "(121 chars)" -> "n".repeat(121);
                    default -> name;
                });
        body.put("location", location.equals("(201 ch.)") ? "l".repeat(201) : location);
        putNumber(body, "latitude", lat);
        putNumber(body, "longitude", lon);
        putNumber(body, "physicalCapacity", capacity);
        api.send("POST", HUBS, json(body));
    }

    private static void putNumber(Map<String, Object> body, String field, String raw) {
        if (!raw.equals("(missing)")) {
            body.put(field, new RawJson(raw));
        }
    }

    // ---- capacity changes ------------------------------------------------------------------

    @When("I change the physical capacity of the hub {string} to {int}")
    public void changeCapacity(String hub, int capacity) {
        changeCapacity(hub, capacity, fx.version(hub(hub)));
    }

    @When("I change the physical capacity of the hub {string} to {int} with version {long}")
    public void changeCapacity(String hub, int capacity, long version) {
        api.send(
                "PUT",
                HUBS + "/" + hub(hub) + "/capacity",
                "{\"physicalCapacity\":" + capacity + ",\"version\":" + version + "}");
    }

    @When(
            "I send a capacity change for the hub {string} with physical capacity {string} and version {string}")
    public void changeRaw(String hub, String capacity, String version) {
        Map<String, Object> body = new LinkedHashMap<>();
        putNumber(body, "physicalCapacity", capacity);
        if (version.equals("current")) {
            body.put("version", fx.version(hub(hub)));
        } else if (!version.equals("(missing)")) {
            body.put("version", new RawJson(version));
        }
        api.send("PUT", HUBS + "/" + hub(hub) + "/capacity", json(body));
    }

    @When("I change to physical capacity {int} the hub {string}")
    public void changeAsOperation(int capacity, String hub) {
        lastOperation =
                id ->
                        api.send(
                                "PUT",
                                HUBS + "/" + id + "/capacity",
                                "{\"physicalCapacity\":" + capacity + ",\"version\":0}");
        lastOperation.apply(hub(hub));
    }

    // ---- placement -------------------------------------------------------------------------

    @When("I place the vehicle {string} at the hub {string}")
    public void place(String vehicle, String hub) {
        String vehicleId =
                vehicle.equals("(random id)")
                        ? UUID.randomUUID().toString()
                        : vehicles.get(vehicle).toString();
        String hubId =
                hub.equals("(random id)") ? UUID.randomUUID().toString() : hub(hub).toString();
        api.send(
                "PUT",
                "/api/v1/vehicles/" + vehicleId + "/current-hub",
                "{\"hubId\":\"" + hubId + "\"}");
    }

    @When("I place the vehicle {string} of {string} at the hub {string}")
    public void placeOtherOrganizationsVehicle(String alias, String organization, String hub) {
        UUID vehicle =
                vehicles.containsKey(alias)
                        ? vehicles.get(alias)
                        : vehicle(alias, org(organization), "AVAILABLE", null);
        lastOperation =
                id ->
                        api.send(
                                "PUT",
                                "/api/v1/vehicles/" + vehicle + "/current-hub",
                                "{\"hubId\":\"" + id + "\"}");
        lastOperation.apply(hub(hub));
    }

    @When("two fleet managers place {string} and {string} at the hub {string} at the same time")
    public void placeConcurrently(String a, String b, String hub) {
        UUID hubId = hub(hub);
        String token = TestTokens.fleetManager();
        List<CompletableFuture<HttpResponse<String>>> calls = new ArrayList<>();
        for (String alias : List.of(a, b)) {
            UUID vehicle = vehicles.get(alias);
            ApiClient client = api.copyWithToken(token); // the scoped bean only works here
            calls.add(
                    CompletableFuture.supplyAsync(() -> {
                        return client.send(
                                "PUT",
                                "/api/v1/vehicles/" + vehicle + "/current-hub",
                                "{\"hubId\":\"" + hubId + "\"}");
                    }));
        }
        concurrent = calls.stream().map(CompletableFuture::join).toList();
    }

    @Then("exactly one placement succeeds with status {int}")
    public void exactlyOneSucceeds(int status) {
        assertThat(concurrent.stream().filter(r -> r.statusCode() == status).count()).isEqualTo(1);
    }

    @Then("the other is refused with status {int} and code {string}")
    public void otherRefused(int status, String code) {
        HttpResponse<String> other =
                concurrent.stream().filter(r -> r.statusCode() != 200).findFirst().orElseThrow();
        assertThat(other.statusCode()).isEqualTo(status);
        assertThat((String) JsonPath.read(other.body(), "$.code")).isEqualTo(code);
    }

    @When("the simulator reports the vehicle {string} at telemetry hub {string}")
    public void telemetry(String vehicle, String hubLabel) {
        telemetry.ingest(
                new VehicleObservation(
                        identifiers.get(vehicle), Instant.now(), 80, hubLabel, true, List.of()));
        // The observation must really be stored, or "the current hub did not change" proves
        // nothing.
        assertThat(fx.telemetryHubLabel(vehicles.get(vehicle))).isEqualTo(hubLabel);
    }

    // ---- reads -----------------------------------------------------------------------------

    @When("I read the hub {string} by its id")
    public void read(String hub) {
        api.send("GET", HUBS + "/" + hub(hub), null);
    }

    @When("I list hubs without a filter")
    public void listAll() {
        lastListUnfiltered = true;
        api.send("GET", HUBS, null);
    }

    @When("I list hubs with organizationId of {string}")
    public void listFiltered(String organization) {
        api.send("GET", HUBS + "?organizationId=" + org(organization), null);
    }

    @Then(
            "^(a client manager|an employee) of \"([^\"]*)\" (sees|does not see) the hub \"([^\"]*)\" in the hub list$")
    public void clientSees(String role, String organization, String verb, String hub) {
        String token =
                persona(
                        role.equals("a client manager") ? Role.CLIENT_MANAGER : Role.EMPLOYEE,
                        organization);
        assertListContains(token, hub, verb.equals("sees"));
    }

    @Then("a technician sees the hub {string} in the hub list")
    public void technicianSees(String hub) {
        assertListContains(TestTokens.technician(), hub, true);
    }

    private void assertListContains(String token, String hub, boolean expected) {
        HttpResponse<String> r = api.copyWithToken(token).send("GET", HUBS, null);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        List<String> ids = JsonPath.read(r.body(), "$[*].id");
        if (expected) {
            assertThat(ids).contains(hub(hub).toString());
        } else {
            assertThat(ids).doesNotContain(hub(hub).toString());
        }
    }

    // ---- assertions --------------------------------------------------------------------------

    @Then(
            "the hub {string} belongs to {string} with physical capacity {int}, no rule capacity, effective capacity {int} and current count {int}")
    public void hubBody(String name, String organization, int physical, int effective, int count) {
        String body = api.last().body();
        assertThat((String) JsonPath.read(body, "$.name")).isEqualTo(name);
        assertThat((String) JsonPath.read(body, "$.organizationId"))
                .isEqualTo(org(organization).toString());
        assertThat(((Number) JsonPath.read(body, "$.physicalCapacity")).intValue())
                .isEqualTo(physical);
        assertThat((Object) JsonPath.read(body, "$.ruleCapacity")).isNull();
        assertThat(((Number) JsonPath.read(body, "$.effectiveCapacity")).intValue())
                .isEqualTo(effective);
        assertThat(((Number) JsonPath.read(body, "$.currentCount")).intValue()).isEqualTo(count);
        assertThat(fx.physical(hub(name))).as("persisted").isEqualTo(physical);
    }

    @Then("the hub {string} belongs to {string} with physical capacity {int}")
    public void hubPersisted(String name, String organization, int physical) {
        assertThat((String) JsonPath.read(api.last().body(), "$.organizationId"))
                .isEqualTo(org(organization).toString());
        assertThat(fx.physical(hub(name))).isEqualTo(physical);
    }

    @Then("the response has no warnings")
    public void noWarnings() {
        assertThat((List<?>) JsonPath.read(api.last().body(), "$.warnings")).isEmpty();
    }

    @Then("the response warnings are {string}")
    public void warnings(String expected) {
        if (api.last().statusCode() >= 400) {
            assertThat(expected).isEqualTo("(none)");
            return;
        }
        List<String> codes = JsonPath.read(api.last().body(), "$.warnings[*].code");
        assertThat(codes)
                .isEqualTo(
                        expected.equals("(none)") ? List.of() : List.of(expected.split(",\\s*")));
    }

    @Then("the warning {string} reports {int} effective places for {int} allocated vehicles")
    public void warningNumbers(String code, int places, int vehicles) {
        String body = api.last().body();
        assertThat((String) JsonPath.read(body, "$.warnings[0].code")).isEqualTo(code);
        assertThat(((Number) JsonPath.read(body, "$.warnings[0].sumEffectiveCapacity")).intValue())
                .isEqualTo(places);
        assertThat(((Number) JsonPath.read(body, "$.warnings[0].allocatedVehicles")).intValue())
                .isEqualTo(vehicles);
    }

    @Then("the error lists fields {string}")
    public void errorFields(String fields) {
        List<String> actual = JsonPath.read(api.last().body(), "$.fields[*].field");
        assertThat(actual).containsExactlyInAnyOrder(fields.split(",\\s*"));
    }

    @Then("no hub was stored")
    public void noHubStored() {
        organizations.values().forEach(o -> assertThat(fx.hubCount(o)).isZero());
        assertThat(fx.hubCount(UUID.fromString(OPERATOR))).isZero();
    }

    @Then("the hub {string} holds {int} vehicles")
    public void holds(String hub, int n) {
        assertThat(fx.occupancy(hub(hub))).isEqualTo(n);
    }

    @Then("the hub {string} reports current count {int} and effective capacity {int}")
    public void reports(String hub, int count, int effective) {
        HttpResponse<String> r =
                api.copyWithToken(TestTokens.fleetManager())
                        .send("GET", HUBS + "/" + hub(hub), null);
        assertThat(((Number) JsonPath.read(r.body(), "$.currentCount")).intValue())
                .isEqualTo(count);
        assertThat(((Number) JsonPath.read(r.body(), "$.effectiveCapacity")).intValue())
                .isEqualTo(effective);
    }

    @Then("^the vehicle \"([^\"]*)\" is (?:still )?at (no hub|hub \"[^\"]*\"|\"[^\"]*\")$")
    public void vehicleAt(String vehicle, String where) {
        UUID expected =
                where.equals("no hub")
                        ? null
                        : hub(where.replaceFirst("^hub ", "").replace("\"", ""));
        assertThat(fx.currentHub(vehicles.get(vehicle))).isEqualTo(expected);
    }

    @Then("the hub {string} has physical capacity {int}")
    public void physical(String hub, int capacity) {
        assertThat(fx.physical(hub(hub))).isEqualTo(capacity);
    }

    @Then(
            "the hub {string} has physical capacity {int}, rule capacity {int} and effective capacity {int}")
    public void physicalRuleEffective(String hub, int physical, int rule, int effective) {
        assertThat(fx.physical(hub(hub))).isEqualTo(physical);
        assertThat(fx.rule(hub(hub))).isEqualTo(rule);
        HttpResponse<String> r =
                api.copyWithToken(TestTokens.fleetManager())
                        .send("GET", HUBS + "/" + hub(hub), null);
        assertThat(((Number) JsonPath.read(r.body(), "$.effectiveCapacity")).intValue())
                .as("effective capacity read from the API")
                .isEqualTo(effective);
    }

    @Then("the hub {string} has physical capacity {int} and holds {int} vehicles")
    public void physicalAndHolds(String hub, int capacity, int n) {
        physical(hub, capacity);
        holds(hub, n);
    }

    @Then("the sum of effective capacities of {string} is {int}")
    public void sum(String organization, long expected) {
        assertThat(fx.sumEffective(org(organization))).isEqualTo(expected);
    }

    @Then("{string} has {int} hubs")
    public void hubCount(String organization, long n) {
        assertThat(fx.hubCount(org(organization))).isEqualTo(n);
    }

    @Then("{string} has exactly {int} hub named {string}")
    public void namedCount(String organization, long n, String name) {
        assertThat(named(organization, name)).hasSize((int) n);
    }

    @Then("{string} has exactly {int} hub named {string} with physical capacity {int}")
    public void namedWithCapacity(String organization, long n, String name, int capacity) {
        List<UUID> found = named(organization, name);
        assertThat(found).hasSize((int) n);
        found.forEach(id -> assertThat(fx.physical(id)).isEqualTo(capacity));
    }

    @Then(
            "{string} still has exactly the hub {string} with physical capacity {int} and {int} vehicles")
    public void stillExactly(String organization, String name, int capacity, int n) {
        assertThat(fx.hubCount(org(organization))).isEqualTo(1);
        namedWithCapacity(organization, 1, name, capacity);
        holds(name, n);
    }

    private List<UUID> named(String organization, String name) {
        return fx.namedHubs(org(organization), name);
    }

    @Then("every listed hub belongs to {string}")
    public void everyListed(String organization) {
        List<String> owners = JsonPath.read(api.last().body(), "$[*].organizationId");
        assertThat(owners).allMatch(o -> o.equals(org(organization).toString()));
        if (lastListUnfiltered) {
            // Without a filter the caller sees all of its own hubs: an always-empty list must fail.
            assertThat(owners).hasSize((int) fx.hubCount(org(organization)));
        }
    }

    @Then("the response equals, apart from {string}, the response for reading a random hub id")
    public void sameAsRandomRead(String ignored) {
        compare(api.last(), api.send("GET", HUBS + "/" + UUID.randomUUID(), null), ignored);
    }

    @Then("the response equals, apart from {string}, the response for reading the hub id {string}")
    public void sameAsMalformedRead(String ignored, String id) {
        HttpResponse<String> mine = api.last();
        compare(mine, api.send("GET", HUBS + "/" + id, null), ignored);
    }

    @Then(
            "the response equals, apart from {string}, the response for the same operation on a random hub id")
    public void sameAsRandomOperation(String ignored) {
        HttpResponse<String> mine = api.last();
        compare(mine, lastOperation.apply(UUID.randomUUID()), ignored);
    }

    private static void compare(HttpResponse<String> a, HttpResponse<String> b, String ignored) {
        assertThat(a.statusCode()).isEqualTo(b.statusCode());
        Map<String, Object> left = new HashMap<>(JsonPath.read(a.body(), "$"));
        Map<String, Object> right = new HashMap<>(JsonPath.read(b.body(), "$"));
        left.remove(ignored);
        right.remove(ignored);
        assertThat(left).isEqualTo(right);
    }

    // ---- JSON ------------------------------------------------------------------------------

    /** A number written verbatim, so the API sees exactly the text of the example. */
    private record RawJson(String text) {}

    private static String json(Map<String, ?> body) {
        StringBuilder out = new StringBuilder("{");
        body.forEach((k, v) -> {
            if (out.length() > 1) out.append(',');
            out.append('"').append(k).append("\":");
            if (v instanceof RawJson raw) out.append(raw.text());
            else if (v instanceof Number n)
                out.append(n instanceof BigDecimal d ? d.toPlainString() : n.toString());
            else
                out.append('"')
                        .append(v.toString().replace("\\", "\\\\").replace("\"", "\\\""))
                        .append('"');
        });
        return out.append('}').toString();
    }
}
