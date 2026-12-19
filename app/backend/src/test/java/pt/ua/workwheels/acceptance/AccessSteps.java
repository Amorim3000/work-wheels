package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.AuthentikClient;
import pt.ua.workwheels.organization.MailerProbe;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.ContainerSessions;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HttpBrowser;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.support.TestTokens.Defect;

/**
 * WW-85 (features/iam/registration-sign-in-and-access.feature). Every scenario creates its own
 * organizations and people; their subjects carry the database prefix, so the real membership
 * service decides. A browser signs in through the real callback of the running application.
 */
public class AccessSteps {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    private record Person(String subject, List<Role> roles) {
        List<String> groups() {
            return roles.stream()
                    .map(role -> "work-wheels-" + role.name().toLowerCase().replace('_', '-'))
                    .toList();
        }
    }

    private final ApiClient api;
    private final JdbcClient jdbc;
    private final AuthentikClient authentik;
    private final WebServerApplicationContext server;
    private final OrganizationFixtures db;
    private final HubFixtures fleet;

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final Map<String, Org> orgs = new HashMap<>();
    private final Map<String, Person> people = new HashMap<>();
    private HttpBrowser browser;
    private String csrf;
    private String cookieBeforeSignIn;
    private HttpResponse<String> callback;
    private String newcomer;
    private String vehicleIdentifier;
    private UUID vehicle;
    private List<String> membershipsBefore = List.of();
    private HttpResponse<String> first;
    private HttpResponse<String> second;

    @Autowired
    public AccessSteps(
            ApiClient api,
            JdbcClient jdbc,
            TransactionTemplate tx,
            AuthentikClient authentik,
            WebServerApplicationContext server) {
        this.api = api;
        this.jdbc = jdbc;
        this.authentik = authentik;
        this.server = server;
        this.db = new OrganizationFixtures(jdbc, tx);
        this.fleet = new HubFixtures(jdbc, tx);
    }

    // ---- people ----

    @Given("client organizations {string} and {string} with their people")
    public void organizations(String a, String b) {
        orgs.put(a, db.client(a));
        orgs.put(b, db.client(b));
        person("carla.a", orgs.get(a), Role.CLIENT_MANAGER);
        person("ana.a", orgs.get(a), Role.EMPLOYEE);
        person("bruno.b", orgs.get(b), Role.CLIENT_MANAGER);
        Org operator = new Org(OPERATOR, OPERATIONS);
        person("felipe.fleet", operator, Role.FLEET_MANAGER);
        person("tiago.tech", operator, Role.TECHNICIAN);
        person("root.admin", null, Role.ADMIN);
        given(authentik.userExists(anyString())).willReturn(false);
        given(authentik.createInvitation(anyString(), any(), any()))
                .willAnswer(i -> UUID.randomUUID());
    }

    private void person(String name, Org org, Role role) {
        String subject = FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + name + "-" + run;
        if (org == null) {
            db.admin(subject);
        } else {
            db.member(subject, org.id(), org.defaultDepartment(), role);
        }
        people.put(name, new Person(subject, List.of(role)));
    }

    @Given("{string} also holds the role {string}")
    public void alsoHolds(String name, String role) {
        Person person = people.get(name);
        db.addRole(person.subject(), Role.valueOf(role));
        people.put(
                name,
                new Person(
                        person.subject(),
                        Stream.concat(person.roles().stream(), Stream.of(Role.valueOf(role)))
                                .toList()));
    }

    private String bearer(Person person) {
        return TestTokens.token(person.subject(), person.groups().toArray(String[]::new));
    }

    /** Addresses are unique per scenario, because a pending invitation is unique per address. */
    private String address(String email) {
        return run + "-" + email;
    }

    // ---- invitations (AC1) ----

    private HttpResponse<String> invite(String inviter, String email, String role, UUID org) {
        api.signInWithToken(bearer(people.get(inviter)));
        return api.send(
                "POST",
                "/api/v1/invitations",
                "{\"email\":\"%s\",\"name\":\"Synthetic Person\",\"role\":\"%s\",\"organizationId\":\"%s\"}"
                        .formatted(address(email), role, org));
    }

    @When("{string} invites {string} as {string} into {string}")
    public void invites(String inviter, String email, String role, String org) {
        invite(inviter, email, role, "WW-Operator".equals(org) ? OPERATOR : orgs.get(org).id());
    }

    @When("{string} invites {string} into {string} with the extra field {string}")
    public void invitesWithExtraField(String inviter, String email, String org, String field) {
        String extra =
                switch (field) {
                    case "roles" -> "[\"ADMIN\"]";
                    case "status" -> "\"ACCEPTED\"";
                    case "inviter" -> "\"" + people.get("root.admin").subject() + "\"";
                    default -> throw new IllegalArgumentException(field);
                };
        api.signInWithToken(bearer(people.get(inviter)));
        api.send(
                "POST",
                "/api/v1/invitations",
                "{\"email\":\"%s\",\"name\":\"Synthetic Person\",\"role\":\"EMPLOYEE\",\"organizationId\":\"%s\",\"%s\":%s}"
                        .formatted(address(email), orgs.get(org).id(), field, extra));
    }

    @Then("no invitation, identity or e-mail exists for {string}")
    public void noTraceOf(String email) {
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT count(*) FROM invitation WHERE email = ?")
                                        .param(address(email))
                                        .query(Long.class)
                                        .single()))
                .isZero();
        verify(authentik, never())
                .createInvitation(
                        anyString(),
                        any(),
                        argThat(data -> data != null && data.containsValue(address(email))));
        MailerProbe.verifyNoMailTo(server, address(email));
    }

    @Given("{string} invited {string} as {string} into {string}")
    public void invited(String inviter, String email, String role, String org) {
        invites(inviter, email, role, org);
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(201);
    }

    private UUID invitationOf(String email) {
        return db.system(() ->
                jdbc.sql("SELECT id FROM invitation WHERE email = ?")
                        .param(address(email))
                        .query(UUID.class)
                        .single());
    }

    private HttpResponse<String> firstSignIn(String subject, Map<String, Object> claims) {
        newcomer = subject;
        browser = new HttpBrowser(port());
        callback =
                browser.signIn(CucumberSpringConfiguration.SIGN_IN, subject, Instant.now(), claims);
        return callback;
    }

    private static Map<String, Object> invitationClaims(UUID id, String role, String email) {
        return Map.of("ww_invite", id.toString(), "ww_role", role, "email", email);
    }

    @When("the person behind {string} signs in for the first time with that invitation")
    public void invitedSignIn(String email) {
        firstSignIn(
                FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + "new-" + run,
                invitationClaims(invitationOf(email), "EMPLOYEE", address(email)));
    }

    @When("^somebody signs in with (no invitation|an invitation that .*|the invitation .*)$")
    public void somebodySignsIn(String claim) {
        String email = address("ana.new@a.example");
        UUID id = invitationOf("ana.new@a.example");
        String subject = FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + "other-" + run;
        Map<String, Object> claims =
                switch (claim) {
                    case "no invitation" ->
                            Map.of(
                                    "groups",
                                    List.of("work-wheels-employee", "work-wheels-fleet-manager"));
                    case "an invitation that does not exist" ->
                            invitationClaims(UUID.randomUUID(), "EMPLOYEE", email);
                    case "the invitation but another e-mail address" ->
                            invitationClaims(id, "EMPLOYEE", "attacker@evil.example");
                    case "the invitation but the role CLIENT_MANAGER" ->
                            invitationClaims(id, "CLIENT_MANAGER", email);
                    case "the invitation after it expired" -> {
                        db.system(() ->
                                jdbc.sql(
                                                "UPDATE invitation SET expires_at = now() - interval '1 second' WHERE id = ?")
                                        .param(id)
                                        .update());
                        yield invitationClaims(id, "EMPLOYEE", email);
                    }
                    case "the invitation after somebody else accepted it" -> {
                        firstSignIn(
                                FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + "rightful-" + run,
                                invitationClaims(id, "EMPLOYEE", email));
                        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
                        yield invitationClaims(id, "EMPLOYEE", email);
                    }
                    default -> throw new IllegalArgumentException(claim);
                };
        firstSignIn(subject, claims);
    }

    @Then("the new person holds exactly the role {string} in {string}")
    public void newPersonHolds(String role, String org) {
        assertThat(db.rows(newcomer))
                .containsExactly(role + ":" + orgs.get(org).defaultDepartment());
        String me = browser.get("/api/v1/me").body();
        assertThat(JsonPath.<List<String>>read(me, "$.roles")).containsExactly("ROLE_" + role);
        assertThat(JsonPath.<String>read(me, "$.organization.id"))
                .isEqualTo(orgs.get(org).id().toString());
    }

    @Then("the invitation for {string} is {string}")
    public void invitationIs(String email, String status) {
        assertThat(invitations(email, status)).isEqualTo(1L);
    }

    @Then("the number of pending invitations for {string} is {long}")
    public void pendingInvitations(String email, long count) {
        assertThat(invitations(email, "PENDING")).isEqualTo(count);
    }

    private long invitations(String email, String status) {
        return db.system(() ->
                jdbc.sql("SELECT count(*) FROM invitation WHERE email = ? AND status = ?")
                        .params(address(email), status)
                        .query(Long.class)
                        .single());
    }

    @Then("that person is refused with {int} on {string}")
    public void newcomerRefused(int status, String request) {
        assertThat(browser.get(request.split(" ")[1]).statusCode()).isEqualTo(status);
    }

    @Then("no account exists for that person")
    public void noAccount() {
        assertThat(
                        jdbc.sql("SELECT count(*) FROM account WHERE subject = ?")
                                .param(newcomer)
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Then("the response does not name {string}")
    public void doesNotName(String org) {
        assertThat(api.last().body())
                .doesNotContain(org)
                .doesNotContain(orgs.get(org).id().toString());
    }

    // ---- browser sign-in (AC2, AC5) ----

    private int port() {
        return server.getWebServer().getPort();
    }

    private void signIn(String name, Instant when, Map<String, Object> claims) {
        String earlier = browser == null ? null : browser.session();
        browser = new HttpBrowser(port());
        if (earlier != null) {
            browser.withSession(earlier);
        }
        String query =
                CucumberSpringConfiguration.SIGN_IN.authenticate(
                        browser.startSignIn(), people.get(name).subject(), when, claims);
        cookieBeforeSignIn = browser.session();
        callback = browser.callback(query);
    }

    @When("{string} signs in through the browser")
    public void signsIn(String name) {
        signIn(name, Instant.now(), Map.of("groups", people.get(name).groups()));
    }

    @Given("{string} is signed in through the browser")
    public void signedIn(String name) {
        signsIn(name);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
        csrf = browser.csrfToken();
    }

    @Given("{string} signed in through the browser {int} minutes {int} seconds ago")
    public void signedInAgo(String name, int minutes, int seconds) {
        signIn(
                name,
                Instant.now().minusSeconds(minutes * 60L + seconds),
                Map.of("groups", people.get(name).groups()));
    }

    @When("{string} signs in through the browser with the ADMIN group")
    public void signsInClaimingAdmin(String name) {
        signIn(name, Instant.now(), Map.of("groups", List.of("work-wheels-admin")));
    }

    @When("{string} signs in through the browser with a pending invitation")
    public void signsInWithInvitation(String name) {
        signIn(
                name,
                Instant.now(),
                invitationClaims(
                        invitationOf("ana.new@a.example"),
                        "EMPLOYEE",
                        address("ana.new@a.example")));
    }

    /** The database is shared by the suite: a pending row would be retried by other tests. */
    @After
    public void leaveNothingToSynchronize() {
        for (var person : people.values()) {
            jdbc.sql(
                            "UPDATE account SET idp_sync = 'DONE' WHERE subject = ? AND idp_sync = 'PENDING'")
                    .param(person.subject())
                    .update();
        }
    }

    @Then("the browser is sent to {string}")
    public void sentTo(String path) {
        assertThat(callback.headers().firstValue("Location")).hasValue(path);
    }

    @Then("the browser is signed out of the identity provider and returns to {string}")
    public void signedOutOfTheIdentityProvider(String path) {
        assertThat(callback.headers().firstValue("Location"))
                .hasValueSatisfying(target ->
                        assertThat(target)
                                .startsWith(TestTokens.ISSUER + "end-session/?")
                                .contains("id_token_hint=")
                                .endsWith("post_logout_redirect_uri=http://localhost:3000" + path));
    }

    @Then("the session of {string} holds exactly the role {string}")
    public void sessionHolds(String name, String role) {
        String me = browser.get("/api/v1/me").body();
        assertThat(JsonPath.<String>read(me, "$.subject")).isEqualTo(people.get(name).subject());
        assertThat(JsonPath.<List<String>>read(me, "$.roles")).containsExactly("ROLE_" + role);
    }

    @Then("the browser holds one HttpOnly, Secure, SameSite=Lax cookie named {string} and no token")
    public void oneCookie(String name) {
        assertThat(callback.headers().allValues("Set-Cookie"))
                .singleElement()
                .satisfies(cookie ->
                        assertThat(cookie)
                                .startsWith(name + "=")
                                .contains("HttpOnly")
                                .contains("Secure")
                                .contains("SameSite=Lax"));
        assertThat(callback.body() + callback.headers().map() + browser.get("/api/v1/me").body())
                .doesNotContain("eyJ")
                .doesNotContain("opaque-access-token");
    }

    @Then("the cookie the browser held before the sign-in is anonymous")
    public void earlierCookieIsAnonymous() {
        assertThat(browser.session()).isNotEqualTo(cookieBeforeSignIn);
        assertThat(
                        new HttpBrowser(port())
                                .withSession(cookieBeforeSignIn)
                                .get("/api/v1/me")
                                .statusCode())
                .isEqualTo(401);
    }

    @Then("that browser holds no session")
    public void noSession() {
        assertThat(browser.session()).isNull();
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
        assertThat(
                        new HttpBrowser(port())
                                .withSession(cookieBeforeSignIn)
                                .get("/api/v1/me")
                                .statusCode())
                .isEqualTo(401);
    }

    // ---- deactivation (AC5) ----

    @Given("the person {string} is deactivated and the identity provider does not know it yet")
    public void deactivated(String name) {
        String subject = people.get(name).subject();
        membershipsBefore = db.rows(subject);
        db.deactivate(subject);
        jdbc.sql("UPDATE account SET idp_sync = 'PENDING' WHERE subject = ?")
                .param(subject)
                .update();
    }

    @Then("{string} is still deactivated with the same memberships")
    public void stillDeactivated(String name) {
        String subject = people.get(name).subject();
        assertThat(
                        jdbc.sql("SELECT status FROM account WHERE subject = ?")
                                .param(subject)
                                .query(String.class)
                                .single())
                .isEqualTo("DEACTIVATED");
        assertThat(db.rows(subject)).isEqualTo(membershipsBefore);
        assertThat(invitations("ana.new@a.example", "PENDING")).isEqualTo(1L);
    }

    // ---- machine clients (AC2b) ----

    private String vehicleBody() {
        vehicleIdentifier = "WW-TEST-" + run;
        return "{\"identifier\":\"%s\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"Synthetic\"}}"
                .formatted(vehicleIdentifier);
    }

    @When("a machine client of {string} posts a vehicle")
    public void machinePostsVehicle(String name) {
        api.signInWithToken(bearer(people.get(name)));
        api.send("POST", "/api/v1/vehicles", vehicleBody());
    }

    @When("^a machine client calls \"GET ([^\"]+)\" with (.+)$")
    public void machineCalls(String path, String token) {
        Person carla = people.get("carla.a");
        String value =
                switch (token) {
                    case "a token whose signature is invalid" ->
                            defective(carla, Defect.BAD_SIGNATURE);
                    case "an expired token" -> defective(carla, Defect.EXPIRED);
                    case "a token from another issuer" -> defective(carla, Defect.OTHER_ISSUER);
                    case "a token with another audience" -> defective(carla, Defect.OTHER_AUDIENCE);
                    case "an ID token" ->
                            TestTokens.idToken(carla.subject(), carla.groups().get(0));
                    case "a token with the signature algorithm none" ->
                            defective(carla, Defect.UNSIGNED);
                    case "an empty bearer value" -> "";
                    case "a malformed bearer value" -> "not-a-jwt";
                    default -> throw new IllegalArgumentException(token);
                };
        api.setLast(
                new HttpBrowser(port())
                        .send("GET", path, null, Map.of("Authorization", "Bearer " + value)));
    }

    private static String defective(Person person, Defect defect) {
        return TestTokens.defective(person.subject(), defect, person.groups().get(0));
    }

    @Then("the response sets no cookie")
    public void noCookie() {
        assertThat(api.last().headers().firstValue("Set-Cookie")).isEmpty();
    }

    @When("that browser also sends a malformed bearer value to {string}")
    public void cookieAndBearer(String request) {
        api.setLast(
                browser.send(
                        "GET",
                        request.split(" ")[1],
                        null,
                        Map.of("Authorization", "Bearer not-a-jwt")));
    }

    // ---- access control (AC3) ----

    private static String bodyFor(String method) {
        return method.equals("GET") ? null : "{}";
    }

    @When("nobody signed in sends {string}")
    public void anonymousSends(String request) {
        String[] parts = request.split(" ");
        api.setLast(new HttpBrowser(port()).send(parts[0], parts[1], bodyFor(parts[0]), Map.of()));
    }

    @When("{string} sends {string} with a session and with a token")
    public void sendsWithBoth(String name, String request) {
        String[] parts = request.split(" ");
        if (csrf == null) {
            signedIn(name);
        }
        first = browser.send(parts[0], parts[1], bodyFor(parts[0]), Map.of("X-XSRF-TOKEN", csrf));
        api.signInWithToken(bearer(people.get(name)));
        second = api.send(parts[0], parts[1], bodyFor(parts[0]));
    }

    @Then("both answers are {int} with code {string}")
    public void bothAnswers(int status, String code) {
        for (HttpResponse<String> answer : List.of(first, second)) {
            assertThat(answer.statusCode()).as(answer.body()).isEqualTo(status);
            assertThat(JsonPath.<String>read(answer.body(), "$.code")).isEqualTo(code);
        }
    }

    @Then("both answers are {int} with code {string} and the same body")
    public void bothAnswersEqual(int status, String code) {
        bothAnswers(status, code);
        assertThat(first.body()).isEqualTo(second.body());
    }

    @When(
            "^that browser posts a vehicle with (no CSRF token|a random CSRF token|the CSRF token of another person|its own CSRF token)$")
    public void browserPostsVehicle(String token) {
        Map<String, String> headers =
                switch (token) {
                    case "no CSRF token" -> Map.of();
                    case "a random CSRF token" ->
                            Map.of("X-XSRF-TOKEN", UUID.randomUUID().toString());
                    case "its own CSRF token" -> Map.of("X-XSRF-TOKEN", csrf);
                    default -> {
                        var other = new HttpBrowser(port());
                        Person carla = people.get("carla.a");
                        other.signIn(
                                CucumberSpringConfiguration.SIGN_IN,
                                carla.subject(),
                                Instant.now(),
                                Map.of("groups", List.of(carla.groups().get(0))));
                        yield Map.of("X-XSRF-TOKEN", other.csrfToken());
                    }
                };
        api.setLast(browser.send("POST", "/api/v1/vehicles", vehicleBody(), headers));
    }

    @Then("that vehicle does not exist")
    public void noVehicle() {
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT count(*) FROM vehicle WHERE identifier = ?")
                                        .param(vehicleIdentifier)
                                        .query(Long.class)
                                        .single()))
                .isZero();
    }

    // ---- isolation (AC4) ----

    @Given("a vehicle allocated to {string}")
    public void vehicleOf(String org) {
        vehicle = fleet.vehicle(orgs.get(org).id(), "AVAILABLE", true, null);
    }

    @When("{string} asks for that vehicle and for one that exists nowhere")
    public void asksForBoth(String name) {
        api.signInWithToken(bearer(people.get(name)));
        first = api.send("GET", "/api/v1/vehicles/" + vehicle, null);
        second = api.send("GET", "/api/v1/vehicles/" + UUID.randomUUID(), null);
    }

    @When("{string} invites into {string} and into an organization that exists nowhere")
    public void invitesIntoBoth(String name, String org) {
        first = invite(name, "z@a.example", "EMPLOYEE", orgs.get(org).id());
        second = invite(name, "z@a.example", "EMPLOYEE", UUID.randomUUID());
    }

    // ---- session end (AC6) ----

    @When("that browser makes no request for {int} minutes {int} seconds")
    public void idle(int minutes, int seconds) {
        new ContainerSessions(server)
                .idleFor(browser.session(), Duration.ofSeconds(minutes * 60L + seconds));
    }

    @When("that browser sends {string}")
    public void browserSends(String request) {
        String[] parts = request.split(" ");
        api.setLast(browser.send(parts[0], parts[1], bodyFor(parts[0]), Map.of()));
    }
}
