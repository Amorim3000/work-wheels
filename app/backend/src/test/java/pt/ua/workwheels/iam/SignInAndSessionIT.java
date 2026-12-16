package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.willThrow;

import com.jayway.jsonpath.JsonPath;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import pt.ua.workwheels.organization.JdbcMembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.ContainerSessions;
import pt.ua.workwheels.support.HttpBrowser;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.StubIdentityProvider;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-85 AC2, AC5 and AC6 on the running server: the real sign-in callback, the real Tomcat session
 * and PostgreSQL. Only the identity provider is a stub ({@link StubIdentityProvider}).
 *
 * <p>Idle time is not waited for and the cookie is never removed: the test moves the last-access
 * time of the container's own session into the past, and the container decides with the configured
 * timeout whether that session is still valid.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class SignInAndSessionIT {
    private static final StubIdentityProvider IDP = new StubIdentityProvider();
    private static final String SIGNED_IN = "/app";
    private static final String REFUSED = "/login?error";

    @DynamicPropertySource
    static void identityProvider(DynamicPropertyRegistry registry) {
        IDP.register(registry);
        PostgresTestConfiguration.register(registry);
    }

    @LocalServerPort private int port;
    @Autowired private WebServerApplicationContext server;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @MockitoSpyBean private JdbcMembershipService memberships;

    private OrganizationFixtures db;
    private Org org;
    private String carla;

    @BeforeEach
    void people() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Sign-in A");
        carla =
                db.member(
                        "carla-" + UUID.randomUUID(),
                        org.id(),
                        org.defaultDepartment(),
                        Role.CLIENT_MANAGER);
    }

    private static final Map<String, Object> CLIENT_MANAGER =
            Map.of("groups", List.of("work-wheels-client-manager"), "name", "Carla Synthetic");

    private HttpBrowser signedIn(String subject) {
        return signedInAt(subject, Instant.now());
    }

    private HttpBrowser signedInAt(String subject, Instant when) {
        HttpBrowser browser = new HttpBrowser(port);
        assertThat(location(browser.signIn(IDP, subject, when, CLIENT_MANAGER)))
                .isEqualTo(SIGNED_IN);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
        return browser;
    }

    /**
     * The identity provider accepted this person, so its own session has to end as well: otherwise
     * the next "Sign in" would silently bring the same refused person back.
     */
    private static void assertSentToSignOutOfTheIdentityProvider(HttpResponse<String> answer) {
        var target = UriComponentsBuilder.fromUriString(location(answer)).build(true);
        assertThat(location(answer)).startsWith(TestTokens.ISSUER + "end-session/?");
        assertThat(target.getQueryParams().getFirst("id_token_hint")).isNotBlank();
        assertThat(
                        URLDecoder.decode(
                                target.getQueryParams().getFirst("post_logout_redirect_uri"),
                                StandardCharsets.UTF_8))
                .isEqualTo("http://localhost:3000" + REFUSED);
    }

    private static String location(HttpResponse<String> response) {
        return response.headers().firstValue("Location").orElse(null);
    }

    private static void assertAnonymous(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(t -> assertThat(t).startsWith("application/problem+json"));
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("UNAUTHENTICATED");
    }

    private String status(String subject) {
        return jdbc.sql("SELECT status || ':' || idp_sync FROM account WHERE subject = ?")
                .param(subject)
                .query(String.class)
                .single();
    }

    /** The database is shared by the suite: a pending row would be retried by other tests. */
    @AfterEach
    void leaveNothingToSynchronize() {
        jdbc.sql("UPDATE account SET idp_sync = 'DONE' WHERE subject = ? AND idp_sync = 'PENDING'")
                .param(carla)
                .update();
    }

    // ---- AC5: a deactivated account cannot sign in ----

    /**
     * The browser must hold nothing that works, neither the new cookie nor the one it came with.
     */
    private void assertRefused(HttpBrowser browser, String earlier, HttpResponse<String> answer) {
        assertSentToSignOutOfTheIdentityProvider(answer);
        assertThat(browser.session()).as("session cookie after a refused sign-in").isNull();
        for (String header : answer.headers().allValues("Set-Cookie")) {
            String value = java.net.HttpCookie.parse(header).get(0).getValue();
            if (!value.isEmpty()) {
                assertAnonymous(new HttpBrowser(port).withSession(value).get("/api/v1/me"));
            }
        }
        assertAnonymous(new HttpBrowser(port).withSession(earlier).get("/api/v1/me"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "DONE", "NONE"})
    void aDeactivatedAccountIsRefusedAtTheCallbackWhateverTheSynchronizationState(String sync) {
        db.deactivate(carla);
        jdbc.sql("UPDATE account SET idp_sync = ? WHERE subject = ?").params(sync, carla).update();
        HttpBrowser browser = new HttpBrowser(port);
        String query =
                IDP.authenticate(browser.startSignIn(), carla, Instant.now(), CLIENT_MANAGER);
        String earlier = browser.session();

        HttpResponse<String> answer = browser.callback(query);

        assertRefused(browser, earlier, answer);
        assertThat(status(carla)).isEqualTo("DEACTIVATED:" + sync);
        assertThat(
                        jdbc.sql(
                                        "SELECT count(*) FROM account WHERE subject = ? AND display_name IS NULL")
                                .param(carla)
                                .query(Long.class)
                                .single())
                .as("a refused sign-in records no profile")
                .isEqualTo(1L);
    }

    @Test
    void anUnreadableAccountStatusRefusesTheSignIn() {
        willThrow(new DataAccessResourceFailureException("synthetic outage"))
                .given(memberships)
                .isDeactivated(carla);
        HttpBrowser browser = new HttpBrowser(port);
        String query =
                IDP.authenticate(browser.startSignIn(), carla, Instant.now(), CLIENT_MANAGER);
        String earlier = browser.session();

        HttpResponse<String> answer = browser.callback(query);

        assertRefused(browser, earlier, answer);
        assertThat(answer.body()).doesNotContain("synthetic outage");
    }

    @Test
    void staleInvitationAndAdminClaimsDoNotBringADeactivatedAccountBack() {
        String email = "carla-" + UUID.randomUUID() + "@example.test";
        UUID invitation = invitation(email);
        db.deactivate(carla);
        List<String> before = db.rows(carla);
        HttpBrowser browser = new HttpBrowser(port);

        HttpResponse<String> answer =
                browser.signIn(
                        IDP,
                        carla,
                        Instant.now(),
                        Map.of(
                                "groups",
                                List.of("work-wheels-admin"),
                                "ww_invite",
                                invitation.toString(),
                                "ww_role",
                                "EMPLOYEE",
                                "email",
                                email,
                                "email_verified",
                                true));

        assertSentToSignOutOfTheIdentityProvider(answer);
        assertThat(db.rows(carla)).isEqualTo(before);
        assertThat(status(carla)).startsWith("DEACTIVATED");
        assertThat(invitationStatus(invitation)).isEqualTo("PENDING");
    }

    private UUID invitation(String email) {
        UUID id = UUID.randomUUID();
        db.system(() ->
                jdbc.sql(
                                "INSERT INTO invitation (id, authentik_invitation, email, role, organization_id, department_id, invited_by, status, expires_at)"
                                        + " VALUES (?, gen_random_uuid(), ?, 'EMPLOYEE', ?, ?, 'synthetic', 'PENDING', now() + interval '1 hour')")
                        .params(id, email, org.id(), org.defaultDepartment())
                        .update());
        return id;
    }

    private String invitationStatus(UUID id) {
        return db.system(() ->
                jdbc.sql("SELECT status FROM invitation WHERE id = ?")
                        .param(id)
                        .query(String.class)
                        .single());
    }

    @Test
    void reactivationLetsThePersonSignInAgainWithTheSameRole() {
        db.deactivate(carla);
        assertSentToSignOutOfTheIdentityProvider(
                new HttpBrowser(port).signIn(IDP, carla, Instant.now(), CLIENT_MANAGER));
        jdbc.sql("UPDATE account SET status = 'ACTIVE', deactivated_at = NULL WHERE subject = ?")
                .param(carla)
                .update();

        String me = signedIn(carla).get("/api/v1/me").body();

        assertThat(JsonPath.<List<String>>read(me, "$.roles"))
                .containsExactly("ROLE_CLIENT_MANAGER");
        assertThat(JsonPath.<String>read(me, "$.organization.id")).isEqualTo(org.id().toString());
    }

    /** C5: whichever commits first, nobody is left with a session that has authority. */
    @Test
    void aSignInThatRacesTheDeactivationNeverLeavesAuthority() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 10; round++) {
                String person =
                        db.member(
                                "race-" + UUID.randomUUID(),
                                org.id(),
                                org.defaultDepartment(),
                                Role.CLIENT_MANAGER);
                HttpBrowser browser = new HttpBrowser(port);
                String query =
                        IDP.authenticate(
                                browser.startSignIn(), person, Instant.now(), CLIENT_MANAGER);
                var start = new CyclicBarrier(2);
                var signIn =
                        pool.submit(() -> {
                            start.await();
                            return browser.callback(query);
                        });
                var deactivation =
                        pool.submit(() -> {
                            start.await();
                            db.deactivate(person);
                            return null;
                        });
                HttpResponse<String> outcome = signIn.get();
                if (!SIGNED_IN.equals(location(outcome))) {
                    assertSentToSignOutOfTheIdentityProvider(outcome);
                }
                deactivation.get();

                assertThat(browser.get("/api/v1/me").statusCode()).isIn(401, 403);
                assertThat(browser.get("/api/v1/vehicles").statusCode()).isIn(401, 403);
            }
        }
    }

    @Test
    void anOpenSessionAndAnEarlierBearerTokenLoseEveryAuthorityOnDeactivation() {
        HttpBrowser browser = signedIn(carla);
        String bearer = "Bearer " + TestTokens.token(carla, "work-wheels-client-manager");
        HttpBrowser machine = new HttpBrowser(port);
        assertThat(
                        machine.send("GET", "/api/v1/me", null, Map.of("Authorization", bearer))
                                .statusCode())
                .isEqualTo(200);

        db.deactivate(carla);

        for (String path : List.of("/api/v1/me", "/api/v1/vehicles", "/api/v1/demo/client")) {
            assertThat(browser.get(path).statusCode()).as("session %s", path).isEqualTo(403);
            assertThat(
                            machine.send("GET", path, null, Map.of("Authorization", bearer))
                                    .statusCode())
                    .as("bearer %s", path)
                    .isEqualTo(403);
        }
    }

    // ---- AC2: sign-in and server-side tokens ----

    @Test
    void signInChangesTheSessionIdAndTheOldOneStaysAnonymous() {
        HttpBrowser browser = new HttpBrowser(port);
        String query =
                IDP.authenticate(browser.startSignIn(), carla, Instant.now(), CLIENT_MANAGER);
        String before = browser.session();

        HttpResponse<String> answer = browser.callback(query);

        assertThat(location(answer)).isEqualTo(SIGNED_IN);
        assertThat(browser.session()).isNotNull().isNotEqualTo(before);
        assertAnonymous(new HttpBrowser(port).withSession(before).get("/api/v1/me"));
        assertThat(answer.headers().allValues("Set-Cookie"))
                .singleElement()
                .satisfies(cookie ->
                        assertThat(cookie)
                                .startsWith("ww_session=")
                                .containsIgnoringCase("HttpOnly")
                                .containsIgnoringCase("Secure")
                                .containsIgnoringCase("SameSite=Lax"));
    }

    @Test
    void noAnswerOfTheSignedInBrowserCarriesAToken() {
        HttpBrowser browser = new HttpBrowser(port);
        HttpResponse<String> callback = browser.signIn(IDP, carla, Instant.now(), CLIENT_MANAGER);
        for (HttpResponse<String> answer :
                List.of(callback, browser.get("/api/v1/me"), browser.get("/api/v1/csrf"))) {
            assertThat(answer.body() + answer.headers().map())
                    .doesNotContain("opaque-access-token")
                    .doesNotContain("eyJ");
        }
    }

    @Test
    void anUnknownStateOrAReplayedCodeSignsNobodyIn() {
        HttpBrowser browser = new HttpBrowser(port);
        browser.startSignIn();
        assertThat(location(browser.callback("code=any&state=unknown"))).isEqualTo(REFUSED);
        assertAnonymous(browser.get("/api/v1/me"));

        HttpBrowser first = new HttpBrowser(port);
        String query = IDP.authenticate(first.startSignIn(), carla, Instant.now(), CLIENT_MANAGER);
        assertThat(location(first.callback(query))).isEqualTo(SIGNED_IN);
        HttpBrowser second = new HttpBrowser(port);
        String state =
                IDP.authenticate(second.startSignIn(), carla, Instant.now(), CLIENT_MANAGER)
                        .replaceFirst("^code=[^&]*", "");
        String usedCode = query.substring(0, query.indexOf('&'));

        assertThat(location(second.callback(usedCode + state))).isEqualTo(REFUSED);
        assertAnonymous(second.get("/api/v1/me"));
    }

    @Test
    void anIdentityWithoutMembershipSignsInButIsRefusedEverywhere() {
        HttpBrowser browser = new HttpBrowser(port);
        String nobody = "nobody-" + UUID.randomUUID();
        browser.signIn(IDP, nobody, Instant.now(), CLIENT_MANAGER);

        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(403);
        assertThat(browser.get("/api/v1/vehicles").statusCode()).isEqualTo(403);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM account WHERE subject = ?")
                                .param(nobody)
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void aValidCookieNeverRescuesAnInvalidBearerToken() {
        HttpBrowser browser = signedIn(carla);
        for (String bearer : List.of("Bearer not-a-jwt", "Bearer ")) {
            assertAnonymous(
                    browser.send("GET", "/api/v1/me", null, Map.of("Authorization", bearer)));
        }
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
    }

    /** F8: an unreadable membership never becomes authority, whichever way the caller signed in. */
    @Test
    void anUnreadableMembershipNeverAuthorizes() {
        HttpBrowser browser = signedIn(carla);
        willThrow(new DataAccessResourceFailureException("synthetic outage"))
                .given(memberships)
                .findBySubject(carla);
        String bearer = "Bearer " + TestTokens.token(carla, "work-wheels-client-manager");

        HttpResponse<String> session = browser.get("/api/v1/vehicles");
        HttpResponse<String> token =
                new HttpBrowser(port)
                        .send("GET", "/api/v1/vehicles", null, Map.of("Authorization", bearer));

        assertThat(session.statusCode()).isEqualTo(403);
        assertThat(token.statusCode()).isEqualTo(401);
        assertThat(session.body() + token.body()).doesNotContain("synthetic outage");
    }

    // ---- AC1: one first sign-in, one person (C4) ----

    @Test
    void eightConcurrentFirstRequestsCreateOneAccountAndOneMembership() throws Exception {
        String email = "first-" + UUID.randomUUID() + "@example.test";
        UUID invitation = invitation(email);
        String person = "first-" + UUID.randomUUID();
        String bearer =
                "Bearer "
                        + TestTokens.tokenWithClaims(
                                person,
                                Map.of(
                                        "ww_invite",
                                        invitation.toString(),
                                        "ww_role",
                                        "EMPLOYEE",
                                        "email",
                                        email));
        var start = new CyclicBarrier(8);
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            var calls =
                    java.util.stream.IntStream.range(0, 8)
                            .mapToObj(i ->
                                    pool.submit(() -> {
                                        start.await();
                                        return new HttpBrowser(port)
                                                .send(
                                                        "GET",
                                                        "/api/v1/me",
                                                        null,
                                                        Map.of("Authorization", bearer))
                                                .statusCode();
                                    }))
                            .toList();
            for (var call : calls) {
                statuses.add(call.get());
            }
        }
        assertThat(statuses).hasSize(8).containsOnly(200);
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + org.defaultDepartment());
        assertThat(invitationStatus(invitation)).isEqualTo("ACCEPTED");
    }

    // ---- AC6: the session really ends ----

    private void idleFor(HttpBrowser browser, Duration idle) {
        var sessions = new ContainerSessions(server);
        assertThat(sessions.idleLimit(browser.session())).isEqualTo(Duration.ofMinutes(30));
        sessions.idleFor(browser.session(), idle);
    }

    @ParameterizedTest
    @CsvSource({"PT29M55S, 200", "PT30M1S, 401", "PT5H, 401"})
    void anIdleSessionEndsAfterThirtyMinutes(Duration idle, int expected) {
        HttpBrowser browser = signedIn(carla);
        idleFor(browser, idle);

        assertThat(browser.get("/api/v1/vehicles").statusCode()).isEqualTo(expected);
    }

    @Test
    void activityKeepsAnIdleSessionAlive() {
        HttpBrowser browser = signedIn(carla);
        for (int i = 0; i < 4; i++) {
            idleFor(browser, Duration.ofMinutes(20));
            assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
            assertThat(new ContainerSessions(server).idle(browser.session()))
                    .as("the request restarts the idle time")
                    .isLessThan(Duration.ofMinutes(1));
        }
    }

    @Test
    void afterExpiryEveryCallIsAnonymousEvenWithTheOldCsrfToken() {
        HttpBrowser browser = signedIn(carla);
        String csrf = browser.csrfToken();
        String expired = browser.session();
        idleFor(browser, Duration.ofMinutes(31));
        Map<String, String> token = Map.of("X-XSRF-TOKEN", csrf);
        String invitation =
                "{\"email\":\"late@example.test\",\"name\":\"Late\",\"role\":\"EMPLOYEE\"}";

        assertAnonymous(browser.send("POST", "/api/v1/invitations", invitation, token));
        assertAnonymous(browser.send("POST", "/api/v1/vehicles", "{}", Map.of()));
        assertAnonymous(browser.send("PUT", "/api/v1/vehicles/" + UUID.randomUUID(), "{}", token));
        assertAnonymous(browser.get("/api/v1/vehicles"));

        HttpBrowser again = signedIn(carla);
        assertThat(again.session()).isNotEqualTo(expired);
        assertAnonymous(new HttpBrowser(port).withSession(expired).get("/api/v1/me"));
    }

    @ParameterizedTest
    @CsvSource({"PT7H59M, 200", "PT8H1M, 401"})
    void aSessionHasAnAbsoluteAgeLimit(Duration age, int expected) {
        HttpBrowser browser = new HttpBrowser(port);
        browser.signIn(IDP, carla, Instant.now().minus(age), CLIENT_MANAGER);

        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(expected);
    }

    /** In real time: the session is used twice a second and still ends at its eight hours. */
    @Test
    void aBusySessionEndsAtItsAbsoluteAge() throws Exception {
        Instant signedInAt = Instant.now().minus(Duration.ofHours(8)).plusSeconds(5);
        HttpBrowser browser = signedInAt(carla, signedInAt);
        String csrf = browser.csrfToken();
        String cookie = browser.session();
        Instant limit = Instant.now().plusSeconds(20);
        int status = 200;
        while (status == 200 && Instant.now().isBefore(limit)) {
            Thread.sleep(500);
            status = browser.get("/api/v1/me").statusCode();
        }

        assertThat(status).isEqualTo(401);
        // The ID token carries whole seconds, so the limit may come up to one second early.
        assertThat(Duration.between(signedInAt, Instant.now()))
                .isGreaterThan(Duration.ofHours(8).minusSeconds(1));
        assertAnonymous(
                new HttpBrowser(port)
                        .withSession(cookie)
                        .send("POST", "/api/v1/vehicles", "{}", Map.of("X-XSRF-TOKEN", csrf)));
    }

    @Test
    void signingOutEndsTheServerSessionAndNeedsTheCsrfToken() {
        HttpBrowser browser = signedIn(carla);
        String cookie = browser.session();
        assertThat(browser.send("POST", "/logout", null, Map.of()).statusCode()).isEqualTo(403);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);

        browser.send("POST", "/logout", null, Map.of("X-XSRF-TOKEN", browser.csrfToken()));

        assertThat(browser.session()).isNull();
        assertAnonymous(new HttpBrowser(port).withSession(cookie).get("/api/v1/me"));
    }
}
