package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.AuthentikClient;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.SystemJdbc;
import pt.ua.workwheels.support.TestTokens;
import tools.jackson.databind.json.JsonMapper;

/**
 * WW-22 departments and employees (features/organization/departments.feature). Every scenario
 * creates its own organizations and people; their subjects carry the database prefix, so the real
 * membership service, row-level security and the claimed-and-held role intersection decide. Tokens
 * claim the roles the person holds when the token is issued, as Authentik's groups would. Persisted
 * rows are read through a separate cross-organization verification connection.
 */
public class DepartmentSteps {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}\"]+)}");

    private final ApiClient api;
    private final JdbcClient appJdbc;
    private final TransactionTemplate tx;
    private final Environment environment;
    private final MembershipService memberships;
    private final AuthentikClient authentik;

    private OrganizationFixtures db;
    private JdbcClient verify;
    private final Map<String, Org> orgs = new LinkedHashMap<>();
    private final RulesSteps rules;
    private final HubSteps hubs;
    private final Map<String, String> people = new HashMap<>();
    private final Map<String, String> orgOf = new HashMap<>();
    private final Map<String, List<String>> personSnapshot = new HashMap<>();
    private final Map<String, List<String>> orgSnapshot = new HashMap<>();
    private Map<String, List<String>> tableSnapshot = Map.of();
    private final List<HttpResponse<String>> responses = new ArrayList<>();
    private String signedIn;
    private String sessionToken;
    private String bearerToken;

    @Autowired
    public DepartmentSteps(
            ApiClient api,
            JdbcClient appJdbc,
            TransactionTemplate tx,
            Environment environment,
            MembershipService memberships,
            AuthentikClient authentik,
            RulesSteps rules,
            HubSteps hubs) {
        this.rules = rules;
        this.hubs = hubs;
        this.api = api;
        this.appJdbc = appJdbc;
        this.tx = tx;
        this.environment = environment;
        this.memberships = memberships;
        this.authentik = authentik;
    }

    // ---- organizations and people ----

    @Given(
            "the client organizations {string} and {string} exist, each with its default department {string}")
    public void organizations(String a, String b, String general) {
        assertThat(general).isEqualTo("General");
        db = new OrganizationFixtures(appJdbc, tx);
        verify = SystemJdbc.client(environment);
        orgs.put(a, db.client(a));
        orgs.put(b, db.client(b));
        // The WW-105/WW-23 vehicle steps ("{org} has {n} allocated vehicles") use these too.
        hubs.registerOrganization(a, orgs.get(a).id());
        hubs.registerOrganization(b, orgs.get(b).id());
    }

    @Given("{string} is the only active client manager of {string}")
    public void onlyClientManager(String person, String org) {
        member(person, org, "General", "CLIENT_MANAGER");
    }

    /**
     * Creates the person on first mention; for a person already known (bound by an invitation in
     * the same scenario) it checks the stored rows instead.
     */
    @Given("{string} is a member of {string} in {string} with roles {string}")
    public void member(String person, String org, String department, String roles) {
        if (people.containsKey(person)) {
            assertThat(orgOf.get(person)).isEqualTo(org);
            assertThat(rolesOf(person)).isEqualTo(sorted(roles));
            assertThat(departmentsOf(person)).containsOnly(department);
            return;
        }
        String subject =
                FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + person + "-" + UUID.randomUUID();
        db.member(subject, orgs.get(org).id(), department(org, department), roles(roles));
        people.put(person, subject);
        orgOf.put(person, org);
    }

    @Given("{string} also holds the role {string} in {string}")
    public void alsoHolds(String person, String role, String org) {
        db.system(() ->
                appJdbc.sql(
                                "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, ?, ?, ?)")
                        .params(
                                subject(person),
                                role,
                                orgs.get(org).id(),
                                orgs.get(org).defaultDepartment())
                        .update());
    }

    @Given("{string} has the department {string}")
    public void orgHasDepartment(String org, String name) {
        db.department(orgs.get(org).id(), name);
    }

    @Given("{string} has the departments {string} and {string}")
    public void hasDepartments(String org, String one, String two) {
        if (!orgs.containsKey(org)) {
            // The same step text in WW-23's rules-of-use.feature, whose organizations come from
            // the WW-105/WW-23 fixtures (HubSteps): its own fixture creates the departments.
            rules.departments(org, one, two);
            return;
        }
        orgHasDepartment(org, one);
        orgHasDepartment(org, two);
    }

    @Given("{string} has the profile name {string} and e-mail {string}")
    public void profile(String person, String name, String email) {
        verify.sql("UPDATE account SET display_name = ?, email = ? WHERE subject = ?")
                .params(name, email, subject(person))
                .update();
    }

    @Given("the account of {string} is deactivated")
    public void deactivated(String person) {
        db.deactivate(subject(person));
    }

    @Given("{string} has no bookings")
    public void noBookings(String person) {
        // Asserted on the booking table, which exists since WW-30 (the old "no module" premise is
        // gone).
        assertThat(
                        verify.sql("SELECT count(*) FROM booking WHERE subject = ?")
                                .param(subject(person))
                                .query(Long.class)
                                .single())
                .isZero();
    }

    // ---- signing in ----

    @Given("I am signed in as {string}")
    public void signedInAs(String person) {
        signedIn = person;
        api.signInWithToken(tokenOf(person));
        snapshot();
    }

    @Given("I am signed in as {string}, an employee of {string}")
    public void signedInAsEmployee(String person, String org) {
        member(person, org, "General", "EMPLOYEE");
        signedInAs(person);
    }

    @Given("I am signed in with the single role {string}")
    public void singleRole(String role) {
        switch (role) {
            case "EMPLOYEE" -> signedInAsEmployee("probe", "Org A");
            case "TECHNICIAN" -> signInWith(TestTokens.technician());
            case "FLEET_MANAGER" -> signInWith(TestTokens.fleetManager());
            case "CLIENT_MANAGER" -> {
                // WW-86 AC4: a client manager of a client organization, created on first use.
                member("probe-cm", "Org A", "General", "CLIENT_MANAGER");
                signedInAs("probe-cm");
            }
            case "ADMIN" -> signInWith(TestTokens.admin());
            default -> throw new IllegalArgumentException(role);
        }
    }

    @Given("I am signed in as the platform admin")
    public void platformAdmin() {
        signInWith(TestTokens.admin());
    }

    @Given("{string} has an open browser session and a bearer token issued before the change")
    public void sessionAndBearer(String person) {
        // No real BFF session here (no Authentik sign-in in this suite): both send a token issued
        // now. DepartmentsApiIT proves the session chain itself.
        sessionToken = tokenOf(person);
        bearerToken = tokenOf(person);
    }

    private void signInWith(String token) {
        signedIn = null;
        api.signInWithToken(token);
        snapshot();
    }

    // ---- requests ----

    @When("I create the department {string}")
    public void createDepartment(String name) {
        String body;
        try {
            body = JSON.writeValueAsString(Map.of("name", expandName(name)));
        } catch (tools.jackson.core.JacksonException e) {
            throw new IllegalStateException(e);
        }
        record(api.send("POST", "/api/v1/departments", body));
    }

    /** DEC-20: read through WW-23's quota endpoint, as the signed-in client manager. */
    @Then("the quota of department {string} is {int}")
    public void quotaOf(String name, int quota) {
        HttpResponse<String> list = api.send("GET", "/api/v1/departments", null);
        assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
        List<String> ids =
                JsonPath.read(list.body(), "$[?(@.name == '" + expandName(name) + "')].id");
        assertThat(ids).as("department %s", name).hasSize(1);
        HttpResponse<String> read =
                api.send("GET", "/api/v1/departments/" + ids.get(0) + "/quota", null);
        assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
        assertThat((int) JsonPath.read(read.body(), "$.configuredQuota")).isEqualTo(quota);
    }

    @When("I list the departments")
    public void listDepartments() {
        record(api.send("GET", "/api/v1/departments", null));
    }

    @When("I list the members")
    public void listMembers() {
        record(api.send("GET", "/api/v1/memberships", null));
    }

    @When("^I send (GET|POST|PUT) \"([^\"]*)\" with body \"(.*)\"$")
    public void sendWithBody(String method, String path, String body) {
        record(api.send(method, resolve(path), resolve(body)));
    }

    @When("I send {string}")
    public void sendRequest(String request) {
        String[] parts = request.split(" ", 2);
        String body = parts[0].equals("POST") || parts[0].equals("PUT") ? "{}" : null;
        record(api.send(parts[0], resolve(parts[1]), body));
    }

    @When("I send {string} without credentials")
    public void anonymous(String request) {
        api.signInWithToken(null);
        String[] parts = request.split(" ", 2);
        record(api.send(parts[0], resolve(parts[1]), null));
    }

    @When("I set the placement of {string} to department {string} and roles {string}")
    public void place(String person, String department, String roles) {
        record(
                api.send(
                        "PUT",
                        "/api/v1/memberships/" + subject(person),
                        placement(department(orgOf(person), department), roles)));
    }

    @When(
            "I set the placement of {string} to the department {string} of {string} and roles {string}")
    public void placeForeign(String person, String department, String org, String roles) {
        record(
                api.send(
                        "PUT",
                        "/api/v1/memberships/" + subject(person),
                        placement(department(org, department), roles)));
    }

    @When("I set the placement of {string} to a department with a random id and roles {string}")
    public void placeRandom(String person, String roles) {
        record(
                api.send(
                        "PUT",
                        "/api/v1/memberships/" + subject(person),
                        placement(UUID.randomUUID(), roles)));
    }

    @When("I read the member {string}")
    public void readMember(String person) {
        record(api.send("GET", "/api/v1/memberships/" + subject(person), null));
    }

    @When("I read a member with a random subject")
    public void readRandom() {
        record(api.send("GET", "/api/v1/memberships/" + randomSubject(), null));
    }

    @When(
            "{int} identical placements of {string} to department {string} and roles {string} are submitted at the same time")
    public void concurrentIdentical(int n, String person, String department, String roles)
            throws Exception {
        String token = tokenOf(signedIn);
        String body = placement(department(orgOf(person), department), roles);
        List<Callable<HttpResponse<String>>> calls = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ApiClient client = api.copyWithToken(token);
            calls.add(() -> client.send("PUT", "/api/v1/memberships/" + subject(person), body));
        }
        responses.addAll(together(calls));
    }

    @When(
            "{string} and a second client manager {string} of {string} place {string} at the same time in {string} and {string}")
    public void concurrentDifferent(
            String first, String second, String org, String person, String one, String two)
            throws Exception {
        member(second, org, "General", "CLIENT_MANAGER");
        String path = "/api/v1/memberships/" + subject(person);
        String bodyOne = placement(department(org, one), "EMPLOYEE");
        String bodyTwo = placement(department(org, two), "EMPLOYEE");
        String tokenOne = tokenOf(first);
        String tokenTwo = tokenOf(second);
        ApiClient firstClient = api.copyWithToken(tokenOne);
        ApiClient secondClient = api.copyWithToken(tokenTwo);
        responses.addAll(
                together(
                        List.of(
                                () -> firstClient.send("PUT", path, bodyOne),
                                () -> secondClient.send("PUT", path, bodyTwo))));
    }

    @When("{string} of {string} signs in")
    public void signsIn(String person, String org) {
        if (!people.containsKey(person)) {
            // Not introduced earlier in the scenario: an employee of that organization (test design
            // header).
            member(person, org, "General", "EMPLOYEE");
        }
        assertThat(orgOf.get(person)).isEqualTo(org);
        signedInAs(person);
    }

    @When("{string} invites {string} as {string} of {string} and the invitation is accepted")
    public void invitesAndAccepted(String inviter, String email, String role, String org) {
        given(authentik.userExists(anyString())).willReturn(false);
        given(authentik.createInvitation(anyString(), any(), any())).willReturn(UUID.randomUUID());
        signedInAs(inviter);
        HttpResponse<String> invited =
                api.send(
                        "POST",
                        "/api/v1/invitations",
                        "{\"email\":\""
                                + email
                                + "\",\"name\":\"Nova\",\"role\":\""
                                + role
                                + "\"}");
        assertThat(invited.statusCode()).as(invited.body()).isEqualTo(201);
        String invitation = JsonPath.read(invited.body(), "$.id");
        String person = email.substring(0, email.indexOf('@'));
        String subject =
                FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + person + "-" + UUID.randomUUID();
        String token =
                TestTokens.tokenWithClaims(
                        subject,
                        Map.of("ww_invite", invitation, "ww_role", role, "email", email),
                        group(role));
        HttpResponse<String> me = api.copyWithToken(token).send("GET", "/api/v1/me", null);
        assertThat(me.statusCode()).as(me.body()).isEqualTo(200);
        people.put(person, subject);
        orgOf.put(person, org);
    }

    // ---- outcomes ----

    @Then("the response has name {string} and isDefault {word}")
    public void nameAndDefault(String name, String isDefault) {
        nameIs(name);
        assertThat((Boolean) JsonPath.read(api.last().body(), "$.isDefault"))
                .isEqualTo(Boolean.valueOf(isDefault));
    }

    @Then("the response has name {string}")
    public void nameIs(String name) {
        assertThat((String) JsonPath.read(api.last().body(), "$.name")).isEqualTo(expandName(name));
    }

    @Then("the department list of {string} contains {string} exactly {int} time")
    public void containsTimes(String org, String name, int times) {
        assertThat(departmentNames(org).stream().filter(name::equals).count()).isEqualTo(times);
    }

    @Then("the department list of {string} contains {string}")
    public void contains(String org, String name) {
        assertThat(departmentNames(org)).contains(name);
    }

    @Then("the department list of {string} does not contain {string}")
    public void doesNotContain(String org, String name) {
        assertThat(departmentNames(org)).doesNotContain(name);
    }

    @Then(
            "the department list of {string} contains exactly {int} department whose name equals {string} ignoring case")
    public void containsIgnoringCase(String org, int count, String name) {
        assertThat(departmentNames(org).stream().filter(name::equalsIgnoreCase).count())
                .isEqualTo(count);
    }

    @Then("the department list of {string} is unchanged")
    public void departmentsUnchanged(String org) {
        assertThat(orgRows(org)).isEqualTo(orgSnapshot.get(org));
    }

    @Then("the department names are, in this order, {}")
    public void namesInOrder(String quoted) {
        List<String> names = JsonPath.read(api.last().body(), "$[*].name");
        assertThat(names).containsExactlyElementsOf(quotedList(quoted));
    }

    @Then("exactly one department is marked default, and it is {string}")
    public void oneDefaultInResponse(String name) {
        List<String> defaults = JsonPath.read(api.last().body(), "$[?(@.isDefault == true)].name");
        assertThat(defaults).containsExactly(name);
    }

    @Then("exactly one department of {string} is marked default, and it is {string}")
    public void oneDefault(String org, String name) {
        assertThat(
                        verify.sql(
                                        "SELECT name FROM department WHERE organization_id = ? AND is_default")
                                .param(orgs.get(org).id())
                                .query(String.class)
                                .list())
                .containsExactly(name);
    }

    @Then("the member {string} has department {string} and roles {string}")
    public void hasDepartmentAndRoles(String person, String department, String roles) {
        hasDepartment(person, department);
        hasRoles(person, roles);
    }

    @Then("the member {string} has roles {string}")
    public void hasRoles(String person, String roles) {
        assertThat(rolesOf(person)).isEqualTo(sorted(roles));
    }

    @Then("the member {string} has department {string}")
    public void hasDepartment(String person, String department) {
        assertThat(departmentsOf(person)).containsOnly(department);
    }

    @Then("the response lists roles {string}")
    public void responseRoles(String roles) {
        List<String> listed = JsonPath.read(api.last().body(), "$.roles");
        assertThat(listed).containsExactlyElementsOf(sorted(roles));
    }

    @Then("every membership row of {string} in {string} has department {string}")
    public void everyRow(String person, String org, String department) {
        List<UUID> departments =
                verify.sql(
                                "SELECT department_id FROM membership WHERE subject = ? AND organization_id = ?")
                        .params(subject(person), orgs.get(org).id())
                        .query(UUID.class)
                        .list();
        assertThat(departments).isNotEmpty().containsOnly(department(org, department));
    }

    @Then(
            "the CLIENT_MANAGER membership of {string} keeps its organization {string} and its creation time")
    public void clientManagerRowKept(String person, String org) {
        String before =
                personSnapshot.get(person).stream()
                        .filter(r -> r.startsWith("CLIENT_MANAGER|"))
                        .findFirst()
                        .orElseThrow();
        String after =
                rows(person).stream()
                        .filter(r -> r.startsWith("CLIENT_MANAGER|"))
                        .findFirst()
                        .orElseThrow();
        String[] b = before.split("\\|");
        String[] a = after.split("\\|");
        assertThat(a[1]).isEqualTo(orgs.get(org).id().toString()).isEqualTo(b[1]);
        assertThat(a[3]).as("created_at").isEqualTo(b[3]);
    }

    @Then("the membership rows of {string} are unchanged")
    public void rowsUnchanged(String person) {
        assertThat(rows(person)).isEqualTo(personSnapshot.get(person));
    }

    @Then("nothing of {string} changed")
    public void nothingChanged(String org) {
        assertThat(orgRows(org)).isEqualTo(orgSnapshot.get(org));
    }

    @Then("on her next request {string} is allowed {string}")
    public void allowed(String person, String request) {
        assertThat(sendAs(tokenOf(person), request).statusCode()).isEqualTo(200);
    }

    @Then("on her next request {string} is refused with 403 on {string}")
    public void refused(String person, String request) {
        assertThat(sendAs(tokenOf(person), request).statusCode()).as(request).isEqualTo(403);
    }

    @Then("on her next request {string} is refused with 403 on each of:")
    public void refusedOnEach(String person, DataTable table) {
        String token = tokenOf(person);
        for (Map<String, String> row : table.asMaps()) {
            assertThat(sendAs(token, row.get("request")).statusCode())
                    .as(row.get("request"))
                    .isEqualTo(403);
        }
    }

    @Then(
            "on the next request through the browser session {string} is refused with 403 on {string}")
    public void sessionRefused(String person, String request) {
        assertThat(sendAs(sessionToken, request).statusCode()).isEqualTo(403);
    }

    @Then("on the next request with the bearer token {string} is refused with 403 on {string}")
    public void bearerRefused(String person, String request) {
        assertThat(sendAs(bearerToken, request).statusCode()).isEqualTo(403);
    }

    @Then("on the next request through the browser session {string} is allowed {string}")
    public void sessionAllowed(String person, String request) {
        assertThat(sendAs(sessionToken, request).statusCode()).isEqualTo(200);
    }

    @Then(
            "the member {string} is listed with name {string}, e-mail {string}, department {string}, roles {string} and status {string}")
    public void listedWithEverything(
            String person,
            String name,
            String email,
            String department,
            String roles,
            String status) {
        Map<String, Object> member = listed(person);
        assertThat(member.get("name")).isEqualTo(name);
        assertThat(member.get("email")).isEqualTo(email);
        assertThat(member.get("departmentName")).isEqualTo(department);
        assertThat(member.get("roles")).isEqualTo(sorted(roles));
        assertThat(member.get("status")).isEqualTo(status);
    }

    @Then("the member {string} is listed with roles {string}")
    public void listedWithRoles(String person, String roles) {
        assertThat(listed(person).get("roles")).isEqualTo(sorted(roles));
    }

    @Then("the member {string} is listed with status {string}")
    public void listedWithStatus(String person, String status) {
        assertThat(listed(person).get("status")).isEqualTo(status);
    }

    @Then("no member of {string} is listed")
    public void noneOf(String org) {
        List<String> listed = JsonPath.read(api.last().body(), "$[*].subject");
        assertThat(listed).doesNotContainAnyElementsOf(subjectsOf(org));
    }

    @Then("no row of any table changed except the department of the membership rows of {string}")
    public void onlyMembershipRowsChanged(String person) {
        Map<String, List<String>> after = tables();
        String subject = subject(person);
        for (String table : after.keySet()) {
            List<String> added = new ArrayList<>(after.get(table));
            tableSnapshot.getOrDefault(table, List.of()).forEach(added::remove);
            List<String> removed = new ArrayList<>(tableSnapshot.getOrDefault(table, List.of()));
            after.get(table).forEach(removed::remove);
            if (table.equals("membership")) {
                assertThat(added).allMatch(r -> r.contains(subject));
                assertThat(removed).allMatch(r -> r.contains(subject));
                assertThat(added).hasSameSizeAs(removed);
            } else {
                assertThat(added).as(table).isEmpty();
                assertThat(removed).as(table).isEmpty();
            }
        }
    }

    @Then("the department attributed to a new booking of {string} is {string}")
    public void bookingDepartment(String person, String department) {
        assertThat(memberships.bookingDepartmentOf(subject(person)))
                .contains(department(orgOf(person), department));
    }

    @Then("both responses have status {int} and the same body")
    public void bothSameBody(int status) {
        assertThat(lastTwo()).allMatch(r -> r.statusCode() == status);
        assertThat(lastTwo().get(0).body()).isEqualTo(lastTwo().get(1).body());
    }

    @Then("both responses have status {int} and error code {string}")
    public void bothStatusAndCode(int status, String code) {
        for (HttpResponse<String> r : lastTwo()) {
            assertThat(r.statusCode()).as(r.body()).isEqualTo(status);
            assertThat((String) JsonPath.read(r.body(), "$.code")).isEqualTo(code);
        }
    }

    @Then("both responses have the same status and error code")
    public void bothSame() {
        List<HttpResponse<String>> two = lastTwo();
        assertThat(two.get(0).statusCode()).isEqualTo(two.get(1).statusCode());
        assertThat((String) JsonPath.read(two.get(0).body(), "$.code"))
                .isEqualTo(JsonPath.read(two.get(1).body(), "$.code"));
    }

    @Then("both bodies are equal except for {string}")
    public void bodiesEqualExcept(String field) throws Exception {
        List<HttpResponse<String>> two = lastTwo();
        Map<?, ?> one = JSON.readValue(two.get(0).body(), Map.class);
        Map<?, ?> other = JSON.readValue(two.get(1).body(), Map.class);
        one.remove(field);
        other.remove(field);
        assertThat(one).isEqualTo(other);
    }

    @Then("{string} has exactly {int} membership row with role {string}")
    public void rowsWithRole(String person, int count, String role) {
        assertThat(rows(person).stream().filter(r -> r.startsWith(role + "|")).count())
                .isEqualTo(count);
    }

    @Then("{string} has exactly {int} membership row in total")
    public void rowsInTotal(String person, int count) {
        assertThat(rows(person)).hasSize(count);
    }

    @Then(
            "{string} has exactly {int} membership row with role {string} and exactly {int} with role {string}")
    public void rowsWithRoles(String person, int one, String roleOne, int two, String roleTwo) {
        rowsWithRole(person, one, roleOne);
        rowsWithRole(person, two, roleTwo);
    }

    @Then("every response has status {int}")
    public void everyStatus(int status) {
        assertThat(responses).isNotEmpty().allMatch(r -> r.statusCode() == status);
    }

    @Then(
            "every membership row of {string} carries the same department, and it is {string} or {string}")
    public void sameDepartment(String person, String one, String two) {
        List<String> departments = departmentsOf(person);
        assertThat(departments.stream().distinct().count()).isEqualTo(1);
        assertThat(departments.get(0)).isIn(one, two);
    }

    @Then("the response does not mention {string} nor any department id of {string}")
    public void noDepartmentOf(String name, String org) {
        String body = api.last().body();
        assertThat(body).doesNotContain(name);
        verify.sql("SELECT id FROM department WHERE organization_id = ?")
                .param(orgs.get(org).id())
                .query(UUID.class)
                .list()
                .forEach(id -> assertThat(body).doesNotContain(id.toString()));
    }

    @Then("the response does not mention {string} nor any subject, name or e-mail of {string}")
    public void noMemberOf(String person, String org) {
        String body = api.last().body();
        assertThat(body).doesNotContain(subject(person));
        verify.sql(
                        "SELECT m.subject, a.display_name, a.email FROM membership m JOIN account a ON a.subject = m.subject WHERE m.organization_id = ?")
                .param(orgs.get(org).id())
                .query((rs, n) -> Arrays.asList(rs.getString(1), rs.getString(2), rs.getString(3)))
                .list()
                .forEach(values ->
                        values.stream()
                                .filter(v -> v != null)
                                .forEach(v -> assertThat(body).doesNotContain(v)));
    }

    @Given("row-level security is enabled and forced on {string}, {string}, {string} and {string}")
    public void rlsForced(String a, String b, String c, String d) {
        for (String table : List.of(a, b, c, d)) {
            assertThat(
                            verify.sql(
                                            "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = to_regclass(?)")
                                    .param(table)
                                    .query(Boolean.class)
                                    .single())
                    .as(table)
                    .isTrue();
        }
    }

    @Given("the application connects with a database role without BYPASSRLS")
    public void noBypass() {
        assertThat(
                        appJdbc.sql(
                                        "SELECT rolbypassrls OR rolsuper FROM pg_roles WHERE rolname = current_user")
                                .query(Boolean.class)
                                .single())
                .isFalse();
    }

    @Then("GET {string} answers {int} with organization {string} and roles {string}")
    public void me(String path, int status, String org, String roles) {
        HttpResponse<String> response = api.send("GET", path, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat((String) JsonPath.read(response.body(), "$.organization.id"))
                .isEqualTo(orgs.get(org).id().toString());
        // /me lists Spring authorities (ROLE_ prefix), its existing contract; the role is the rest.
        List<String> listed = JsonPath.read(response.body(), "$.roles");
        assertThat(listed.stream().map(r -> r.replaceFirst("^ROLE_", "")).toList())
                .containsExactlyInAnyOrderElementsOf(sorted(roles));
    }

    // ---- helpers ----

    private void record(HttpResponse<String> response) {
        responses.add(response);
    }

    private List<HttpResponse<String>> lastTwo() {
        assertThat(responses).hasSizeGreaterThanOrEqualTo(2);
        return responses.subList(responses.size() - 2, responses.size());
    }

    private static List<HttpResponse<String>> together(List<Callable<HttpResponse<String>>> calls)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(calls.size())) {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (Callable<HttpResponse<String>> call : calls) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return call.call();
                        }));
            }
            start.countDown();
            List<HttpResponse<String>> result = new ArrayList<>();
            for (Future<HttpResponse<String>> f : futures) {
                result.add(f.get());
            }
            return result;
        }
    }

    private HttpResponse<String> sendAs(String token, String request) {
        String[] parts = request.split(" ", 2);
        String body = parts[0].equals("POST") || parts[0].equals("PUT") ? "{}" : null;
        return api.copyWithToken(token).send(parts[0], parts[1], body);
    }

    /** A token claiming the roles the person holds now (Authentik groups mirror the roles). */
    private String tokenOf(String person) {
        return TestTokens.token(
                subject(person),
                rolesOf(person).stream().map(DepartmentSteps::group).toArray(String[]::new));
    }

    private static String group(String role) {
        return "work-wheels-" + role.toLowerCase().replace('_', '-');
    }

    private void snapshot() {
        people.keySet().forEach(p -> personSnapshot.put(p, rows(p)));
        orgs.keySet().forEach(o -> orgSnapshot.put(o, orgRows(o)));
        tableSnapshot = tables();
    }

    private Map<String, List<String>> tables() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (String table :
                verify.sql(
                                "SELECT tablename FROM pg_tables WHERE schemaname = current_schema() ORDER BY tablename")
                        .query(String.class)
                        .list()) {
            result.put(
                    table,
                    verify.sql("SELECT t::text FROM \"" + table + "\" t")
                            .query(String.class)
                            .list());
        }
        return result;
    }

    private List<String> rows(String person) {
        return verify.sql(
                        "SELECT role || '|' || coalesce(organization_id::text, '-') || '|' || coalesce(department_id::text, '-') || '|' || created_at::text FROM membership WHERE subject = ? ORDER BY role")
                .param(subject(person))
                .query(String.class)
                .list();
    }

    private List<String> orgRows(String org) {
        UUID id = orgs.get(org).id();
        List<String> result =
                new ArrayList<>(
                        verify.sql(
                                        "SELECT d::text FROM department d WHERE organization_id = ? ORDER BY id")
                                .param(id)
                                .query(String.class)
                                .list());
        result.addAll(
                verify.sql(
                                "SELECT m::text FROM membership m WHERE organization_id = ? ORDER BY subject, role")
                        .param(id)
                        .query(String.class)
                        .list());
        return result;
    }

    private List<String> rolesOf(String person) {
        return verify.sql("SELECT role FROM membership WHERE subject = ? ORDER BY role")
                .param(subject(person))
                .query(String.class)
                .list();
    }

    private List<String> departmentsOf(String person) {
        return verify.sql(
                        "SELECT d.name FROM membership m JOIN department d ON d.id = m.department_id WHERE m.subject = ?")
                .param(subject(person))
                .query(String.class)
                .list();
    }

    private List<String> departmentNames(String org) {
        return verify.sql("SELECT name FROM department WHERE organization_id = ?")
                .param(orgs.get(org).id())
                .query(String.class)
                .list();
    }

    private List<String> subjectsOf(String org) {
        return verify.sql("SELECT DISTINCT subject FROM membership WHERE organization_id = ?")
                .param(orgs.get(org).id())
                .query(String.class)
                .list();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> listed(String person) {
        List<Map<String, Object>> found =
                JsonPath.read(api.last().body(), "$[?(@.subject == '" + subject(person) + "')]");
        assertThat(found).as(api.last().body()).hasSize(1);
        return found.get(0);
    }

    // ---- shared with the WW-86 account-administration steps ----

    /** Registers a person created by another step class (WW-86 operator and admin people). */
    public void registerPerson(String person, String subject, String org) {
        people.put(person, subject);
        orgOf.put(person, org);
    }

    public String subjectOf(String person) {
        return subject(person);
    }

    public UUID organizationIdOf(String org) {
        return orgs.get(org).id();
    }

    public OrganizationFixtures fixtures() {
        return db;
    }

    private String subject(String person) {
        String subject = people.get(person);
        assertThat(subject).as("person %s", person).isNotNull();
        return subject;
    }

    private String orgOf(String person) {
        return orgOf.get(person);
    }

    private UUID department(String org, String name) {
        return verify.sql("SELECT id FROM department WHERE organization_id = ? AND name = ?")
                .params(orgs.get(org).id(), name)
                .query(UUID.class)
                .single();
    }

    private Optional<UUID> departmentNamed(String name) {
        // The signed-in person's organization first, then the only organization with that name.
        if (signedIn != null && orgOf.containsKey(signedIn)) {
            Optional<UUID> own =
                    verify.sql("SELECT id FROM department WHERE organization_id = ? AND name = ?")
                            .params(orgs.get(orgOf(signedIn)).id(), name)
                            .query(UUID.class)
                            .optional();
            if (own.isPresent()) {
                return own;
            }
        }
        List<UUID> ids = new ArrayList<>();
        for (Org org : orgs.values()) {
            verify.sql("SELECT id FROM department WHERE organization_id = ? AND name = ?")
                    .params(org.id(), name)
                    .query(UUID.class)
                    .optional()
                    .ifPresent(ids::add);
        }
        return ids.size() == 1 ? Optional.of(ids.get(0)) : Optional.empty();
    }

    /**
     * Placeholders in paths and bodies: {person}, {Org}, {Department}, {Department of Org}, {random
     * subject}.
     */
    private String resolve(String text) {
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value;
            if (key.equals("random subject")) {
                value = randomSubject();
            } else if (key.contains(" of ")) {
                String[] parts = key.split(" of ", 2);
                value = department(parts[1], parts[0]).toString();
            } else if (orgs.containsKey(key)) {
                value = orgs.get(key).id().toString();
            } else if (people.containsKey(key)) {
                value = people.get(key);
            } else {
                value =
                        departmentNamed(key)
                                .orElseThrow(() ->
                                        new IllegalArgumentException(
                                                "Unknown placeholder {" + key + "}"))
                                .toString();
            }
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String randomSubject() {
        return FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + "random-" + UUID.randomUUID();
    }

    private static String placement(UUID department, String roles) {
        String list =
                sorted(roles).stream()
                        .map(r -> "\"" + r + "\"")
                        .collect(Collectors.joining(",", "[", "]"));
        return "{\"departmentId\":\"" + department + "\",\"roles\":" + list + "}";
    }

    /** "{sp}" = one space; "{NxC}" = C repeated N times (Gherkin trims table cells). */
    private static String expandName(String name) {
        Matcher m = Pattern.compile("\\{(?:(sp)|(\\d+)x(.))}").matcher(name);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value =
                    m.group(1) != null ? " " : m.group(3).repeat(Integer.parseInt(m.group(2)));
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static List<String> quotedList(String quoted) {
        List<String> result = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]*)\"").matcher(quoted);
        while (m.find()) {
            result.add(m.group(1));
        }
        return result;
    }

    private static Role[] roles(String roles) {
        return sorted(roles).stream().map(Role::valueOf).toArray(Role[]::new);
    }

    private static List<String> sorted(String roles) {
        return Arrays.stream(roles.split(","))
                .map(String::strip)
                .filter(r -> !r.isEmpty())
                .sorted()
                .toList();
    }
}
