package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;
import pt.ua.workwheels.support.HubFixtures;

/**
 * Steps for WW-23 (features/organization/rules-of-use.feature). Organizations, hubs and personas
 * are the WW-105 scenario fixtures ({@link HubSteps}); every When goes through the real HTTP API;
 * Then steps read the response or persisted rows. Allocation, deallocation and parked vehicles have
 * no product operation yet, so they are rows written by {@link HubFixtures}.
 */
public class RulesSteps {
    private static final Map<String, String> FIELD =
            Map.of(
                    "maximum duration", "maxDurationMinutes",
                    "minimum battery", "minBatteryPercent",
                    "turnaround", "turnaroundMinutes",
                    "no-show", "noShowMinutes");

    private final ApiClient api;
    private final HubSteps hubs;
    private final HubFixtures fx;
    private final JdbcClient jdbc;
    private final UseRulesApi rulesApi;
    private final UseRulesProvisioning provisioning;
    private final Map<String, UUID> departments = new HashMap<>();
    private final List<HttpResponse<String>> responses = new ArrayList<>();
    private long version;
    private String snapshot;

    @Autowired
    RulesSteps(
            ApiClient api,
            HubSteps hubs,
            JdbcClient jdbc,
            TransactionTemplate tx,
            UseRulesApi rulesApi,
            UseRulesProvisioning provisioning) {
        this.api = api;
        this.hubs = hubs;
        this.jdbc = jdbc;
        this.fx = new HubFixtures(jdbc, tx);
        this.rulesApi = rulesApi;
        this.provisioning = provisioning;
    }

    // ---- fixtures -------------------------------------------------------------------------------

    private UUID org(String alias) {
        return hubs.organizationId(alias);
    }

    private UUID dept(String name) {
        UUID id = departments.get(name);
        assertThat(id).as("department %s", name).isNotNull();
        return id;
    }

    private void addDepartment(String organization, String name, boolean isDefault) {
        UUID id = UUID.randomUUID();
        fx.system(() ->
                jdbc.sql(
                                "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, ?, 0)")
                        .params(id, org(organization), name, isDefault)
                        .update());
        departments.put(name, id);
    }

    /**
     * WW-23 fixture for "{string} has the departments {string} and {string}". The step text is
     * shared with WW-22's features, so the single step definition is WW-22's ({@code
     * DepartmentSteps.hasDepartments}), which calls this for organizations created by the WW-105/
     * WW-23 fixtures.
     */
    public void departments(String organization, String first, String second) {
        // Every scenario organization is a client organization with its default rules (T009).
        hubs.organizations()
                .values()
                .forEach(id ->
                        fx.system(() -> {
                            provisioning.ensureDefaultRules(id);
                            return null;
                        }));
        addDepartment(organization, first, first.equals("General"));
        addDepartment(organization, second, second.equals("General"));
    }

    @Given("{string} also has the department {string}")
    public void alsoDepartment(String organization, String name) {
        addDepartment(organization, name, false);
    }

    private int storedQuota(String department) {
        return fx.system(() ->
                jdbc.sql("SELECT quota FROM department WHERE id = ?")
                        .param(dept(department))
                        .query(Integer.class)
                        .single());
    }

    /**
     * Used both as a Given (before any request: sets the fixture) and as a Then (after a request:
     * checks the stored row), exactly as the test design words it.
     */
    @Given("the department {string} has configured quota {int}")
    public void configuredQuota(String department, int quota) {
        if (api.last() == null) {
            fx.system(() ->
                    jdbc.sql("UPDATE department SET quota = ? WHERE id = ?")
                            .params(quota, dept(department))
                            .update());
        } else {
            assertThat(storedQuota(department)).isEqualTo(quota);
        }
    }

    @Given("{string} has allocated vehicles: {}")
    public void allocatedByState(String organization, String spec) {
        for (String part : spec.split(",\\s*")) {
            String[] words = part.trim().split(" ");
            int n = Integer.parseInt(words[0]);
            boolean inactive = words.length > 2 && words[2].equals("inactive");
            for (int i = 0; i < n; i++) {
                fx.vehicle(org(organization), words[1], !inactive, null);
            }
        }
    }

    @When("the allocated vehicles of {string} become {int}")
    public void allocatedBecome(String organization, int target) {
        UUID id = org(organization);
        List<UUID> current =
                fx.system(() ->
                        jdbc.sql("SELECT id FROM vehicle WHERE organization_id = ? ORDER BY id")
                                .param(id)
                                .query(UUID.class)
                                .list());
        if (current.size() < target) {
            fx.vehicles(target - current.size(), id, null);
        }
        for (UUID v : current.subList(0, Math.max(0, current.size() - target))) {
            fx.system(() ->
                    jdbc.sql("UPDATE vehicle SET organization_id = NULL WHERE id = ?")
                            .param(v)
                            .update());
        }
    }

    @Given("{string} has a hub {string} with physical capacity {int} and no rule capacity")
    public void hubNoRule(String organization, String name, int physical) {
        hubs.hubFixture(organization, name, physical);
    }

    @Given("{string} has {int} allocated vehicles of which {int} are parked at {string}")
    public void allocatedAndParked(String organization, int f, int parked, String hub) {
        fx.vehicles(parked, org(organization), hubs.hubId(hub));
        fx.vehicles(f - parked, org(organization), null);
    }

    @Given("the department {string} restricts {string}")
    public void restricts(String department, String types) {
        UUID id = dept(department);
        UUID organization =
                fx.system(() ->
                        jdbc.sql("SELECT organization_id FROM department WHERE id = ?")
                                .param(id)
                                .query(UUID.class)
                                .single());
        fx.system(() -> {
            for (String type : list(types)) {
                jdbc.sql(
                                "INSERT INTO department_vehicle_type_restriction (department_id, organization_id, vehicle_type) VALUES (?, ?, ?)")
                        .params(id, organization, type)
                        .update();
            }
            return null;
        });
    }

    // ---- quota ----------------------------------------------------------------------------------

    private HttpResponse<String> putQuota(String department, String rawJsonValue) {
        String body = rawJsonValue == null ? "{}" : "{\"quota\": " + rawJsonValue + "}";
        return api.send("PUT", "/api/v1/departments/" + dept(department) + "/quota", body);
    }

    @When("I set the quota of {string} to {int}")
    public void setQuota(String department, int quota) {
        putQuota(department, Integer.toString(quota));
    }

    @When("I send a quota of {} for {string}")
    public void sendQuota(String raw, String department) {
        putQuota(department, raw.equals("(missing)") ? null : raw);
    }

    @Then("the error detail mentions {int} allocated vehicles")
    public void detailMentions(int f) {
        assertThat((String) JsonPath.read(api.last().body(), "$.detail"))
                .contains(f + " allocated vehicles");
    }

    @When("^I set the quota of \"([^\"]*)\", \"([^\"]*)\" and \"([^\"]*)\" to (\\d+) each$")
    public void setThree(String one, String two, String three, String quota) {
        for (String d : List.of(one, two, three)) {
            responses.add(putQuota(d, quota));
        }
    }

    @Then("every response status is {int}")
    public void everyStatus(int status) {
        assertThat(responses).isNotEmpty();
        responses.forEach(r -> assertThat(r.statusCode()).as(r.body()).isEqualTo(status));
    }

    @Then("each of the three departments has configured quota {int}")
    public void eachQuota(int quota) {
        for (String d : List.of("General", "Administration", "Cardiology")) {
            assertThat(storedQuota(d)).as(d).isEqualTo(quota);
        }
    }

    @When("I read the quota of {string}")
    public void readQuota(String department) {
        api.send("GET", "/api/v1/departments/" + dept(department) + "/quota", null);
    }

    @Then("the quota is configured {int}, allocated vehicles {int} and effective {int}")
    public void quotaIs(int configured, int allocated, int effective) {
        String body = api.last().body();
        assertThat(api.last().statusCode()).as(body).isEqualTo(200);
        assertThat(
                        List.of(
                                (int) JsonPath.read(body, "$.configuredQuota"),
                                (int) JsonPath.read(body, "$.allocatedVehicles"),
                                (int) JsonPath.read(body, "$.effectiveQuota")))
                .containsExactly(configured, allocated, effective);
    }

    @When("I create a client organization named {string}")
    public void createOrganization(String alias) {
        String name = alias + " " + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> r =
                api.send("POST", "/api/v1/organizations", "{\"name\": \"" + name + "\"}");
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        hubs.registerOrganization(alias, UUID.fromString(JsonPath.read(r.body(), "$.id")));
        departments.put(
                alias + "/General",
                UUID.fromString(JsonPath.read(r.body(), "$.defaultDepartmentId")));
    }

    @Given("{string} receives {int} allocated vehicles")
    public void receives(String organization, int n) {
        fx.vehicles(n, org(organization), null);
    }

    @When("a client manager of {string} reads the quota of its {string} department")
    public void clientManagerReads(String organization, String department) {
        api.signInWithToken(hubs.clientPersonaToken(Role.CLIENT_MANAGER, organization));
        api.send(
                "GET",
                "/api/v1/departments/"
                        + departments.get(organization + "/" + department)
                        + "/quota",
                null);
    }

    // ---- rules ----------------------------------------------------------------------------------

    private String rulesPath(String organization) {
        return "/api/v1/organizations/" + org(organization) + "/rules";
    }

    private Map<String, Object> currentRules(String organization) {
        return TenantContext.call(
                Scope.of(org(organization)),
                () -> {
                    UseRules r = rulesApi.rulesFor(org(organization)).orElseThrow();
                    Map<String, Object> m = new HashMap<>();
                    m.put("maxDurationMinutes", r.maxDuration().toMinutes());
                    m.put("minBatteryPercent", r.minBatteryPercent());
                    m.put("turnaroundMinutes", r.turnaround().toMinutes());
                    m.put("noShowMinutes", r.noShow().toMinutes());
                    m.put("version", r.version());
                    return m;
                });
    }

    private HttpResponse<String> putRules(String organization, Map<String, Object> values) {
        return api.send("PUT", rulesPath(organization), jsonOf(values));
    }

    @Then(
            "the rules are maximum duration {int} minutes, minimum battery {int} percent, turnaround {int} minutes and no-show {int} minutes")
    public void rulesAre(int max, int battery, int turnaround, int noShow) {
        Map<String, Object> stored = currentRules("Client A");
        assertThat(
                        List.of(
                                stored.get("maxDurationMinutes"),
                                stored.get("minBatteryPercent"),
                                stored.get("turnaroundMinutes"),
                                stored.get("noShowMinutes")))
                .containsExactly((long) max, battery, (long) turnaround, (long) noShow);
        if (api.last().statusCode() == 200) {
            String body = api.last().body();
            assertThat((int) JsonPath.read(body, "$.maxDurationMinutes")).isEqualTo(max);
            assertThat((int) JsonPath.read(body, "$.minBatteryPercent")).isEqualTo(battery);
            assertThat((int) JsonPath.read(body, "$.turnaroundMinutes")).isEqualTo(turnaround);
            assertThat((int) JsonPath.read(body, "$.noShowMinutes")).isEqualTo(noShow);
        }
    }

    @Then("the deposit is {int} cents in {string}")
    public void deposit(int cents, String currency) {
        HttpResponse<String> r = api.send("GET", rulesPath("Client A"), null);
        assertThat((int) JsonPath.read(r.body(), "$.depositAmountCents")).isEqualTo(cents);
        assertThat((String) JsonPath.read(r.body(), "$.depositCurrency")).isEqualTo(currency);
    }

    @Given("the rules of {string} are at version v")
    public void atVersion(String organization) {
        version = ((Number) currentRules(organization).get("version")).longValue();
    }

    @When("I change the maximum duration of {string} to {int} minutes with version v")
    public void changeMaxWithV(String organization, int minutes) {
        Map<String, Object> values = new HashMap<>(currentRules(organization));
        values.put("maxDurationMinutes", minutes);
        values.put("version", version);
        putRules(organization, values);
    }

    @Then("the rules version is greater than v")
    public void versionGreater() {
        assertThat(((Number) JsonPath.read(api.last().body(), "$.version")).longValue())
                .isGreaterThan(version);
    }

    @Then(
            "the published rules for {string} have maximum duration {int} minutes and the same version")
    public void published(String organization, int minutes) {
        Map<String, Object> stored = currentRules(organization);
        assertThat(stored.get("maxDurationMinutes")).isEqualTo((long) minutes);
        assertThat(((Number) stored.get("version")).longValue())
                .isEqualTo(((Number) JsonPath.read(api.last().body(), "$.version")).longValue());
    }

    @When(
            "^I change the (maximum duration|minimum battery|turnaround|no-show) of \"([^\"]*)\" to (\\S+) with the current version$")
    public void changeOne(String rule, String organization, String value) {
        Map<String, Object> values = new HashMap<>(currentRules(organization));
        values.put(FIELD.get(rule), value);
        putRules(organization, values);
    }

    @Then("^the (maximum duration|minimum battery|turnaround|no-show) of \"([^\"]*)\" is (\\d+)$")
    public void ruleIs(String rule, String organization, long value) {
        assertThat(((Number) currentRules(organization).get(FIELD.get(rule))).longValue())
                .isEqualTo(value);
    }

    @When(
            "^I change the rules of \"([^\"]*)\" to maximum duration (\\S+), minimum battery (\\S+), turnaround (\\S+) and no-show (\\S+) with the current version(?: and depositAmountCents (\\d+))?$")
    public void changeAll(
            String organization,
            String max,
            String battery,
            String turnaround,
            String noShow,
            String deposit) {
        Map<String, Object> values = new HashMap<>();
        values.put("maxDurationMinutes", max);
        values.put("minBatteryPercent", battery);
        values.put("turnaroundMinutes", turnaround);
        values.put("noShowMinutes", noShow);
        values.put("version", currentRules(organization).get("version"));
        if (deposit != null) {
            values.put("depositAmountCents", deposit);
        }
        putRules(organization, values);
    }

    // ---- vehicle types --------------------------------------------------------------------------

    private static List<String> list(String types) {
        return types.equals("(none)")
                ? List.of()
                : Arrays.stream(types.split(",\\s*")).map(String::strip).toList();
    }

    private static String json(List<String> types) {
        return "{\"restricted\": ["
                + String.join(", ", types.stream().map(t -> "\"" + t + "\"").toList())
                + "]}";
    }

    private String typesPath(String department) {
        return "/api/v1/departments/" + dept(department) + "/vehicle-types";
    }

    @When("I read the vehicle types of {string}")
    public void readTypes(String department) {
        api.send("GET", typesPath(department), null);
    }

    @Then("the restricted types are {string} and the allowed types are {string}")
    public void typesAre(String restricted, String allowed) {
        String body = api.last().body();
        assertThat((List<String>) JsonPath.read(body, "$.restricted"))
                .containsExactlyInAnyOrderElementsOf(list(restricted));
        assertThat((List<String>) JsonPath.read(body, "$.allowed"))
                .containsExactlyInAnyOrderElementsOf(list(allowed));
    }

    @When("I restrict {string} for {string}")
    public void restrict(String types, String department) {
        api.send("PUT", typesPath(department), json(list(types)));
    }

    @When("I set the restricted types of {string} to {string}")
    public void setRestricted(String department, String types) {
        api.send("PUT", typesPath(department), json(list(types)));
    }

    @Then("the allowed types of {string} are {string}")
    public void allowedAre(String department, String allowed) {
        HttpResponse<String> r =
                api.copyWithToken(currentToken()).send("GET", typesPath(department), null);
        assertThat((List<String>) JsonPath.read(r.body(), "$.allowed"))
                .containsExactlyInAnyOrderElementsOf(list(allowed));
    }

    @Then("the restricted types of {string} are {string}")
    public void restrictedAre(String department, String restricted) {
        List<String> stored =
                fx.system(() ->
                        jdbc.sql(
                                        "SELECT vehicle_type FROM department_vehicle_type_restriction WHERE department_id = ?")
                                .param(dept(department))
                                .query(String.class)
                                .list());
        assertThat(stored).containsExactlyInAnyOrderElementsOf(list(restricted));
    }

    // ---- hub rule capacity ----------------------------------------------------------------------

    private void putRule(String hub, String value) {
        api.send(
                "PUT",
                "/api/v1/hubs/" + hubs.hubId(hub) + "/rule-capacity",
                "{\"ruleCapacity\": " + value + "}");
    }

    @When("I set the rule capacity of the hub {string} to {int}")
    public void setRule(String hub, int value) {
        putRule(hub, Integer.toString(value));
    }

    @When("I clear the rule capacity of the hub {string}")
    public void clearRule(String hub) {
        putRule(hub, "null");
    }

    @Then("the hub {string} has rule capacity {word} and effective capacity {int}")
    public void ruleAndEffective(String hub, String rule, int effective) {
        hasRule(hub, rule);
        hasEffective(hub, effective);
    }

    @Then("the hub {string} has rule capacity {word}")
    public void hasRule(String hub, String rule) {
        Integer stored = fx.rule(hubs.hubId(hub));
        assertThat(stored).isEqualTo(rule.equals("none") ? null : Integer.valueOf(rule));
    }

    @Then("the hub {string} has effective capacity {int}")
    public void hasEffective(String hub, int effective) {
        // Read from the product (WW-105's hub read), never recomputed from the stored columns.
        HttpResponse<String> r =
                api.copyWithToken(currentToken())
                        .send("GET", "/api/v1/hubs/" + hubs.hubId(hub), null);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        assertThat((int) JsonPath.read(r.body(), "$.effectiveCapacity")).isEqualTo(effective);
    }

    // ---- access (AC6) ---------------------------------------------------------------------------

    private String currentToken() {
        return api.currentToken();
    }

    /** Quota, rules, restrictions and hub rules of the organization, as persisted. */
    private String valuesOf(UUID organization) {
        return fx.system(() ->
                jdbc.sql(
                                "SELECT coalesce((SELECT string_agg(id || '=' || quota, ',' ORDER BY id) FROM department WHERE organization_id = :o), '')"
                                        + " || '|' || coalesce((SELECT max_duration_minutes || '/' || min_battery_percent || '/' || turnaround_minutes || '/' || no_show_minutes || '/' || version FROM use_rules WHERE organization_id = :o), '')"
                                        + " || '|' || coalesce((SELECT string_agg(department_id || ':' || vehicle_type, ',' ORDER BY department_id, vehicle_type) FROM department_vehicle_type_restriction WHERE organization_id = :o), '')"
                                        + " || '|' || coalesce((SELECT string_agg(id || ':' || coalesce(rule_capacity::text, 'none'), ',' ORDER BY id) FROM hub WHERE organization_id = :o), '')")
                        .param("o", organization)
                        .query(String.class)
                        .single());
    }

    private static final Pattern OPERATION =
            Pattern.compile(
                    "set the quota of \"([^\"]*)\" to (\\d+)|change the maximum duration to (\\d+) minutes|restrict \"([^\"]*)\" for \"([^\"]*)\"|set the rule capacity of the hub \"([^\"]*)\" to (\\d+)|read the rules");

    @When(
            "^I (set the quota of \"[^\"]*\" to \\d+|change the maximum duration to \\d+ minutes|restrict \"[^\"]*\" for \"[^\"]*\"|set the rule capacity of the hub \"[^\"]*\" to \\d+|read the rules) of \"([^\"]*)\"$")
    public void operation(String operation, String organization) {
        snapshot = valuesOf(org(organization));
        Matcher m = OPERATION.matcher(operation);
        assertThat(m.matches()).isTrue();
        if (m.group(1) != null) {
            putQuota(m.group(1), m.group(2));
        } else if (m.group(3) != null) {
            Map<String, Object> values = new HashMap<>(currentRules(organization));
            values.put("maxDurationMinutes", m.group(3));
            api.send("PUT", rulesPath(organization), jsonOf(values));
        } else if (m.group(4) != null) {
            api.send("PUT", typesPath(m.group(5)), json(list(m.group(4))));
        } else if (m.group(6) != null) {
            putRule(m.group(6), m.group(7));
        } else {
            api.send("GET", rulesPath(organization), null);
        }
    }

    private static String jsonOf(Map<String, Object> values) {
        StringBuilder json = new StringBuilder("{");
        values.forEach((k, v) -> json.append('"').append(k).append("\": ").append(v).append(','));
        json.setLength(json.length() - 1);
        return json.append('}').toString();
    }

    @Then("the values of {string} are unchanged")
    public void unchanged(String organization) {
        assertThat(valuesOf(org(organization))).isEqualTo(snapshot);
    }

    private static final Pattern RESOURCE =
            Pattern.compile("organization|department \"([^\"]*)\"|hub \"([^\"]*)\"");

    @When(
            "^I (read the rules|read the quota|read the vehicle types|set the rule capacity to \\d+) using the id of \"([^\"]*)\"'s (organization|department \"[^\"]*\"|hub \"[^\"]*\")$")
    public void usingIdOf(String operation, String organization, String resource) {
        Matcher m = RESOURCE.matcher(resource);
        assertThat(m.matches()).isTrue();
        UUID id;
        if (m.group(1) != null) {
            id = dept(m.group(1));
        } else if (m.group(2) != null) {
            if (!hubs.hasHub(m.group(2))) {
                hubs.hubFixture(organization, m.group(2), 10);
            }
            id = hubs.hubId(m.group(2));
        } else {
            id = org(organization);
        }
        HttpResponse<String> real = send(operation, id);
        responses.add(send(operation, UUID.randomUUID()));
        api.setLast(real);
    }

    private HttpResponse<String> send(String operation, UUID id) {
        return switch (operation) {
            case "read the rules" ->
                    api.send("GET", "/api/v1/organizations/" + id + "/rules", null);
            case "read the quota" -> api.send("GET", "/api/v1/departments/" + id + "/quota", null);
            case "read the vehicle types" ->
                    api.send("GET", "/api/v1/departments/" + id + "/vehicle-types", null);
            default ->
                    api.send(
                            "PUT",
                            "/api/v1/hubs/" + id + "/rule-capacity",
                            "{\"ruleCapacity\": " + operation.replaceAll("\\D", "") + "}");
        };
    }

    @Then(
            "the response equals, apart from {string}, the response for the same operation on a random id")
    public void equalsRandom(String ignored) {
        HttpResponse<String> random = responses.get(responses.size() - 1);
        assertThat(api.last().statusCode()).isEqualTo(random.statusCode());
        assertThat(withoutField(api.last().body(), ignored))
                .isEqualTo(withoutField(random.body(), ignored));
    }

    private static Map<String, Object> withoutField(String body, String field) {
        Map<String, Object> map = new HashMap<>(JsonPath.read(body, "$"));
        map.remove(field);
        return map;
    }
}
