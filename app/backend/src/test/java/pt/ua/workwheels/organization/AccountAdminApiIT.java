package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;
import pt.ua.workwheels.organization.AuthentikClient.DisableResult;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-86 through the real security chain, the real membership service, row-level security and
 * PostgreSQL (contracts/admin-accounts.md). Authentik is a double at its HTTP boundary (its real
 * behaviour is checked against an isolated Authentik in the WW-86 handoff). The default role
 * authority (claims and memberships) is in force here; WW86-D01 is covered by {@code
 * LocalRoleAuthorityIT}.
 */
@SpringBootTest(
        properties = {
            // Retries are driven by the test, without waiting for real backoff.
            "work-wheels.identity-sync.lease=PT0S",
            "work-wheels.identity-sync.backoff-base=PT0S"
        })
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class AccountAdminApiIT {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private MembershipService memberships;
    @Autowired private AccountIdentitySync sync;
    @MockitoBean private AuthentikClient authentik;
    @MockitoBean private InvitationMailer mailer;

    private OrganizationFixtures db;
    private Org a;
    private String admin;
    private String fleetManager;
    private String technician;
    private String managerA;
    private String otherManagerA;
    private String employeeA;

    @BeforeEach
    void people() {
        db = new OrganizationFixtures(jdbc, tx);
        a = db.client("Accounts A");
        admin = adminAccount();
        fleetManager =
                db.member("fm-" + UUID.randomUUID(), OPERATOR, OPERATIONS, Role.FLEET_MANAGER);
        technician = db.member("tech-" + UUID.randomUUID(), OPERATOR, OPERATIONS, Role.TECHNICIAN);
        managerA =
                db.member(
                        "cm-" + UUID.randomUUID(),
                        a.id(),
                        a.defaultDepartment(),
                        Role.CLIENT_MANAGER);
        otherManagerA =
                db.member(
                        "cm2-" + UUID.randomUUID(),
                        a.id(),
                        a.defaultDepartment(),
                        Role.CLIENT_MANAGER);
        employeeA =
                db.member("emp-" + UUID.randomUUID(), a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        given(authentik.disableUser(anyString())).willReturn(DisableResult.DISABLED);
    }

    private String adminAccount() {
        String subject = "adm-" + UUID.randomUUID();
        db.system(() -> {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(subject).update();
            jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                    .param(subject)
                    .update();
            return null;
        });
        return subject;
    }

    private static String adminToken(String subject) {
        return TestTokens.token(subject, "work-wheels-admin");
    }

    private static String token(String subject, Role role) {
        return TestTokens.token(
                subject, "work-wheels-" + role.name().toLowerCase().replace('_', '-'));
    }

    private MockHttpServletResponse send(
            MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse deactivate(String token, String subject) throws Exception {
        return send(post("/api/v1/admin/accounts/" + subject + "/deactivation"), token, null);
    }

    private MockHttpServletResponse roles(String token, String subject, String roles)
            throws Exception {
        return send(
                put("/api/v1/admin/accounts/" + subject + "/roles"),
                token,
                "{\"roles\":" + roles + "}");
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$.code");
    }

    private String status(String subject) {
        return jdbc.sql("SELECT status || ':' || idp_sync FROM account WHERE subject = ?")
                .param(subject)
                .query(String.class)
                .single();
    }

    // ---- US4: authorization matrix (Jira AC4) ----

    @Test
    void everyAdminRouteIsRefusedWithoutCredentialsAndToEveryNonAdminRole() throws Exception {
        String target = employeeA;
        List<MockHttpServletRequestBuilder> adminOnly =
                List.of(
                        get("/api/v1/admin/accounts"),
                        post("/api/v1/admin/accounts/" + target + "/deactivation"));
        for (var route : adminOnly) {
            assertThat(send(route, null, null).getStatus()).isEqualTo(401);
        }
        for (String caller : List.of(fleetManager, technician, managerA, employeeA)) {
            Role role =
                    caller.equals(fleetManager)
                            ? Role.FLEET_MANAGER
                            : caller.equals(technician)
                                    ? Role.TECHNICIAN
                                    : caller.equals(managerA) ? Role.CLIENT_MANAGER : Role.EMPLOYEE;
            assertThat(send(get("/api/v1/admin/accounts"), token(caller, role), null).getStatus())
                    .as("list as %s", role)
                    .isEqualTo(403);
            assertThat(deactivate(token(caller, role), otherManagerA).getStatus())
                    .as("deactivate as %s", role)
                    .isEqualTo(403);
            if (role != Role.FLEET_MANAGER) {
                assertThat(
                                roles(token(caller, role), employeeA, "[\"CLIENT_MANAGER\"]")
                                        .getStatus())
                        .as("roles as %s", role)
                        .isEqualTo(403);
            }
        }
        assertThat(
                        send(
                                        put("/api/v1/admin/accounts/" + target + "/roles"),
                                        null,
                                        "{\"roles\":[]}")
                                .getStatus())
                .isEqualTo(401);
        assertThat(status(otherManagerA)).isEqualTo("ACTIVE:NONE");
    }

    @Test
    void anAdminOnlyIdentityGetsNoFleetOrBusinessPermission() throws Exception {
        String token = adminToken(admin);
        for (String path :
                List.of(
                        "/api/v1/vehicles",
                        "/api/v1/hubs",
                        "/api/v1/departments",
                        "/api/v1/memberships",
                        "/api/v1/rules-of-use",
                        "/api/v1/demo/fleet",
                        "/api/v1/demo/client",
                        "/api/v1/demo/employee")) {
            assertThat(send(get(path), token, null).getStatus()).as(path).isEqualTo(403);
        }
        assertThat(send(get("/api/v1/admin/accounts"), token, null).getStatus()).isEqualTo(200);
    }

    // ---- US1: list (Jira AC1) ----

    @Test
    void theListShowsPendingAndExpiredInvitationsAndAccountsWithTheirStatusWithoutCallingAuthentik()
            throws Exception {
        String marker = UUID.randomUUID().toString().substring(0, 8);
        UUID pending =
                invitation("pending-" + marker + "@example.test", Instant.now().plusSeconds(3600));
        UUID expired =
                invitation("expired-" + marker + "@example.test", Instant.now().minusSeconds(1));
        db.system(() ->
                jdbc.sql("UPDATE account SET email = ?, display_name = ? WHERE subject = ?")
                        .params("person-" + marker + "@example.test", "Person " + marker, employeeA)
                        .update());

        var list = send(get("/api/v1/admin/accounts?query=" + marker), adminToken(admin), null);

        assertThat(list.getStatus()).isEqualTo(200);
        String body = list.getContentAsString();
        assertThat((Integer) JsonPath.read(body, "$.total")).isEqualTo(3);
        assertThat(
                        JsonPath.<List<String>>read(
                                body, "$.items[?(@.id == '" + pending + "')].status"))
                .containsExactly("PENDING");
        assertThat(
                        JsonPath.<List<String>>read(
                                body, "$.items[?(@.id == '" + expired + "')].status"))
                .containsExactly("EXPIRED");
        assertThat(
                        JsonPath.<List<String>>read(
                                body, "$.items[?(@.subject == '" + employeeA + "')].status"))
                .containsExactly("ACTIVE");
        assertThat(JsonPath.<List<String>>read(body, "$.items[?(@.id == '" + pending + "')].kind"))
                .as("a pending invitation is never shown as an account")
                .containsExactly("INVITATION");
        assertThat(
                        JsonPath.<List<List<String>>>read(
                                body, "$.items[?(@.subject == '" + employeeA + "')].roles"))
                .containsExactly(List.of("EMPLOYEE"));
        assertThat(body).doesNotContain("booking").doesNotContain("trip");
        // contracts/admin-accounts.md: an account is identified by its subject, an invitation by
        // id.
        assertThat(JsonPath.<List<Object>>read(body, "$.items[?(@.kind == 'ACCOUNT' && @.id)]"))
                .isEmpty();
        assertThat(
                        JsonPath.<List<Object>>read(
                                body, "$.items[?(@.kind == 'INVITATION' && @.subject)]"))
                .isEmpty();

        var onlyExpired =
                send(
                        get("/api/v1/admin/accounts?status=EXPIRED&query=" + marker),
                        adminToken(admin),
                        null);
        assertThat(JsonPath.<List<String>>read(onlyExpired.getContentAsString(), "$.items[*].id"))
                .containsExactly(expired.toString());
        verify(authentik, never()).userExists(anyString());
        verify(authentik, never()).disableUser(anyString());
    }

    @Test
    void anUnknownStatusFilterOrPageSizeIsAValidationFailure() throws Exception {
        var badStatus = send(get("/api/v1/admin/accounts?status=GONE"), adminToken(admin), null);
        assertThat(badStatus.getStatus()).isEqualTo(422);
        assertThat(code(badStatus)).isEqualTo("VALIDATION_FAILED");
        assertThat(
                        send(get("/api/v1/admin/accounts?size=1000"), adminToken(admin), null)
                                .getStatus())
                .isEqualTo(422);
    }

    private UUID invitation(String email, Instant expires) {
        UUID id = UUID.randomUUID();
        db.system(() ->
                jdbc.sql(
                                """
                                INSERT INTO invitation (id, authentik_invitation, email, role, organization_id, department_id, invited_by, status, expires_at)
                                VALUES (?, ?, ?, 'EMPLOYEE', ?, ?, ?, 'PENDING', ?)\
                                """)
                        .params(
                                id,
                                UUID.randomUUID(),
                                email,
                                a.id(),
                                a.defaultDepartment(),
                                managerA,
                                java.sql.Timestamp.from(expires))
                        .update());
        return id;
    }

    // ---- US2: deactivation (Jira AC2) ----

    @Test
    void deactivationTakesAllAuthorityFromTheNextRequestAndIsIdempotent() throws Exception {
        String oldToken = token(employeeA, Role.EMPLOYEE);
        assertThat(send(get("/api/v1/me"), oldToken, null).getStatus()).isEqualTo(200);

        var first = deactivate(adminToken(admin), employeeA);

        assertThat(first.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(first.getContentAsString(), "$.status"))
                .isEqualTo("DEACTIVATED");
        assertThat((Integer) JsonPath.read(first.getContentAsString(), "$.cancelledBookings"))
                .isZero();
        assertThat(status(employeeA)).isEqualTo("DEACTIVATED:DONE");
        assertThat(send(get("/api/v1/me"), oldToken, null).getStatus()).isEqualTo(403);
        assertThat(send(get("/api/v1/demo/employee"), oldToken, null).getStatus()).isEqualTo(403);
        assertThat(db.rows(employeeA)).as("memberships are kept").hasSize(1);
        verify(authentik, times(1)).disableUser(employeeA);

        var again = deactivate(adminToken(admin), employeeA);
        assertThat(again.getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(again.getContentAsString(), "$.cancelledBookings"))
                .isZero();
        verify(authentik, times(1)).disableUser(employeeA);
    }

    @Test
    void aBrowserSessionOpenedBeforeTheDeactivationGetsNothingOnItsNextRequest() throws Exception {
        var session = new org.springframework.mock.web.MockHttpSession();
        var signedIn = sessionOf(managerA, "work-wheels-client-manager");
        assertThat(
                        mvc.perform(get("/api/v1/departments").with(signedIn).session(session))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);

        assertThat(deactivate(adminToken(admin), managerA).getStatus()).isEqualTo(200);

        assertThat(
                        mvc.perform(get("/api/v1/departments").with(signedIn).session(session))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
    }

    @Test
    void staleInvitationAndAdminClaimsNeverProvisionADeactivatedAccount() throws Exception {
        String email = "late-" + UUID.randomUUID() + "@example.test";
        UUID invite = invitation(email, Instant.now().plusSeconds(3600));
        assertThat(deactivate(adminToken(admin), employeeA).getStatus()).isEqualTo(200);
        db.system(() ->
                jdbc.sql("DELETE FROM membership WHERE subject = ?").param(employeeA).update());

        String stale =
                TestTokens.tokenWithClaims(
                        employeeA,
                        Map.of(
                                "ww_invite",
                                invite.toString(),
                                "ww_role",
                                "EMPLOYEE",
                                "email",
                                email),
                        "work-wheels-employee",
                        "work-wheels-admin");

        assertThat(send(get("/api/v1/me"), stale, null).getStatus()).isEqualTo(403);
        assertThat(send(get("/api/v1/admin/accounts"), stale, null).getStatus()).isEqualTo(403);
        assertThat(db.rows(employeeA)).isEmpty();
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT status FROM invitation WHERE id = ?")
                                        .param(invite)
                                        .query(String.class)
                                        .single()))
                .isEqualTo("PENDING");
    }

    @Test
    void underTheRuleInForceTheAdminGroupNeverAddsAdminToAClientAccount() throws Exception {
        // ADR 0014 as approved re-adds ADMIN for a token that claims the group, but never to a
        // client account (WW-22 invariant) or a deactivated one (FR-011). Q12 is in
        // LocalRoleAuthorityIT.
        String claimsAdmin =
                TestTokens.token(employeeA, "work-wheels-employee", "work-wheels-admin");
        assertThat(send(get("/api/v1/admin/accounts"), claimsAdmin, null).getStatus())
                .isEqualTo(403);
        assertThat(send(get("/api/v1/demo/employee"), claimsAdmin, null).getStatus())
                .isEqualTo(200);
        assertThat(db.rows(employeeA)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
    }

    @Test
    void adminAccountsTheCallerAndUnknownSubjectsAreRefusedWithNothingChanged() throws Exception {
        String fleetAndAdmin =
                db.member("fma-" + UUID.randomUUID(), OPERATOR, OPERATIONS, Role.FLEET_MANAGER);
        db.system(() ->
                jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                        .param(fleetAndAdmin)
                        .update());

        var adminTarget = deactivate(adminToken(admin), fleetAndAdmin);
        var self = deactivate(adminToken(admin), admin);
        var unknown = deactivate(adminToken(admin), "nobody-" + UUID.randomUUID());

        assertThat(adminTarget.getStatus()).isEqualTo(403);
        assertThat(code(adminTarget)).isEqualTo("TARGET_NOT_ALLOWED");
        assertThat(self.getStatus()).isEqualTo(403);
        assertThat(code(self)).isEqualTo("TARGET_NOT_ALLOWED");
        assertThat(unknown.getStatus()).isEqualTo(404);
        assertThat(code(unknown)).isEqualTo("MEMBER_NOT_FOUND");
        assertThat(status(fleetAndAdmin)).isEqualTo("ACTIVE:NONE");
        assertThat(status(admin)).isEqualTo("ACTIVE:NONE");
        verify(authentik, never()).disableUser(anyString());
    }

    @Test
    void aFormerAdminCanBeDeactivatedAndAStaleGroupClaimCannotRegrantAdmin()
            throws Exception {
        String formerAdmin = adminAccount();

        // A current ADMIN is protected before any revocation.
        assertThat(deactivate(adminToken(admin), formerAdmin).getStatus()).isEqualTo(403);

        // Revocation removes the current membership and clears V17's current-admin flag.
        // The separate V18 grant-history flag must remain set across this deletion.
        db.system(() ->
                jdbc.sql("DELETE FROM membership WHERE subject = ? AND role = 'ADMIN'")
                        .param(formerAdmin)
                        .update());
        assertThat(
                        jdbc.sql("SELECT holds_admin FROM account WHERE subject = ?")
                                .param(formerAdmin)
                                .query(Boolean.class)
                                .single())
                .isFalse();
        assertThat(
                        jdbc.sql("SELECT admin_ever_granted FROM account WHERE subject = ?")
                                .param(formerAdmin)
                                .query(Boolean.class)
                                .single())
                .isTrue();

        // A token issued before the Authentik group was revoked must not silently restore ADMIN.
        assertThat(send(get("/api/v1/admin/accounts"), adminToken(formerAdmin), null).getStatus())
                .isEqualTo(403);
        assertThat(db.rows(formerAdmin)).doesNotContain("ADMIN:-");

        // Once the live ADMIN membership is removed, a different ADMIN can deactivate the account.
        assertThat(deactivate(adminToken(admin), formerAdmin).getStatus()).isEqualTo(200);
        assertThat(status(formerAdmin)).isEqualTo("DEACTIVATED:DONE");
        verify(authentik).disableUser(formerAdmin);
    }

    @Test
    void theLastActiveClientManagerIsNotDeactivated() throws Exception {
        assertThat(deactivate(adminToken(admin), otherManagerA).getStatus()).isEqualTo(200);

        var last = deactivate(adminToken(admin), managerA);

        assertThat(last.getStatus()).isEqualTo(409);
        assertThat(code(last)).isEqualTo("LAST_CLIENT_MANAGER");
        assertThat(status(managerA)).isEqualTo("ACTIVE:NONE");
    }

    @Test
    void anAuthentikFailureLeavesTheAccountDeactivatedPendingAndTheRetryFinishesIt()
            throws Exception {
        reset(authentik);
        given(authentik.disableUser(employeeA))
                .willThrow(new ResourceAccessException("connection refused"));

        var response = deactivate(adminToken(admin), employeeA);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.getContentAsString(), "$.status"))
                .isEqualTo("DEACTIVATED_SYNC_PENDING");
        assertThat(status(employeeA)).isEqualTo("DEACTIVATED:PENDING");
        assertThat(
                        jdbc.sql("SELECT idp_last_error FROM account WHERE subject = ?")
                                .param(employeeA)
                                .query(String.class)
                                .single())
                .isEqualTo("UNREACHABLE");
        assertThat(send(get("/api/v1/me"), token(employeeA, Role.EMPLOYEE), null).getStatus())
                .as("locally blocked while Authentik is down")
                .isEqualTo(403);
        var list =
                send(
                        get("/api/v1/admin/accounts?status=DEACTIVATED_SYNC_PENDING"),
                        adminToken(admin),
                        null);
        assertThat(JsonPath.<List<String>>read(list.getContentAsString(), "$.items[*].subject"))
                .contains(employeeA);

        // Still down: the retry keeps it pending and counts the attempt.
        sync.retryDueNow();
        assertThat(status(employeeA)).isEqualTo("DEACTIVATED:PENDING");

        // Authentik recovers; a fresh component (as after a backend restart) finishes from the row.
        reset(authentik);
        given(authentik.disableUser(employeeA)).willReturn(DisableResult.DISABLED);
        var restarted =
                new AccountIdentitySync(
                        jdbc,
                        tx,
                        authentik,
                        java.time.Clock.systemUTC(),
                        java.time.Duration.ZERO,
                        java.time.Duration.ZERO,
                        java.time.Duration.ofMinutes(30));
        restarted.retryDueNow();

        assertThat(status(employeeA)).isEqualTo("DEACTIVATED:DONE");
        assertThat(
                        jdbc.sql("SELECT idp_attempts FROM account WHERE subject = ?")
                                .param(employeeA)
                                .query(Integer.class)
                                .single())
                .isEqualTo(3);
        verify(authentik, times(1)).disableUser(employeeA);
    }

    @Test
    void aRepeatedRequestWhileStillPendingTriesAgainAndNeverReactivates() throws Exception {
        reset(authentik);
        given(authentik.disableUser(employeeA))
                .willThrow(new ResourceAccessException("timeout"))
                .willReturn(DisableResult.DISABLED);

        assertThat(
                        (String)
                                JsonPath.read(
                                        deactivate(adminToken(admin), employeeA)
                                                .getContentAsString(),
                                        "$.status"))
                .isEqualTo("DEACTIVATED_SYNC_PENDING");
        assertThat(status(employeeA)).isEqualTo("DEACTIVATED:PENDING");
        // The idempotent repeat tries Authentik again right away and finishes it.
        var repeat = deactivate(adminToken(admin), employeeA);
        assertThat((String) JsonPath.read(repeat.getContentAsString(), "$.status"))
                .isEqualTo("DEACTIVATED");
        assertThat(status(employeeA)).isEqualTo("DEACTIVATED:DONE");
        assertThat(sync.retryDueNow()).as("nothing left to retry").isZero();
        assertThat(memberships.findBySubject(employeeA)).isEmpty();
    }

    // ---- US3: role change (Jira AC3) ----

    @Test
    void anAdminAndAFleetManagerChangeOnlyTheirOwnRowsAndOtherRolesStay() throws Exception {
        var byAdmin = roles(adminToken(admin), employeeA, "[\"CLIENT_MANAGER\"]");
        assertThat(byAdmin.getStatus()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(byAdmin.getContentAsString(), "$.roles"))
                .containsExactly("CLIENT_MANAGER", "EMPLOYEE");

        var byFleet = roles(token(fleetManager, Role.FLEET_MANAGER), technician, "[]");
        assertThat(byFleet.getStatus()).as("only role removed").isEqualTo(409);
        assertThat(code(byFleet)).isEqualTo("LAST_ROLE");

        var fleetRemovesClientManager =
                roles(token(fleetManager, Role.FLEET_MANAGER), employeeA, "[]");
        assertThat(fleetRemovesClientManager.getStatus()).isEqualTo(200);
        assertThat(
                        JsonPath.<List<String>>read(
                                fleetRemovesClientManager.getContentAsString(), "$.roles"))
                .containsExactly("EMPLOYEE");
    }

    @Test
    void anAdminGrantsAndRemovesFleetManagerOnAnOperatorAccount() throws Exception {
        var granted = roles(adminToken(admin), technician, "[\"FLEET_MANAGER\"]");
        assertThat(granted.getStatus()).as(granted.getContentAsString()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(granted.getContentAsString(), "$.roles"))
                .containsExactly("FLEET_MANAGER", "TECHNICIAN");

        var removed = roles(adminToken(admin), technician, "[]");
        assertThat(removed.getStatus()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(removed.getContentAsString(), "$.roles"))
                .containsExactly("TECHNICIAN");
    }

    @Test
    void refusalsOfTheSharedServicePassThroughWithTheirCodes() throws Exception {
        String fleet = token(fleetManager, Role.FLEET_MANAGER);
        assertRefused(roles(fleet, employeeA, "[\"FLEET_MANAGER\"]"), 403, "TARGET_NOT_ALLOWED");
        assertRefused(
                roles(adminToken(admin), employeeA, "[\"ADMIN\"]"), 403, "TARGET_NOT_ALLOWED");
        assertRefused(
                roles(adminToken(admin), employeeA, "[\"FLEET_MANAGER\"]"),
                403,
                "TARGET_NOT_ALLOWED");
        assertRefused(roles(fleet, fleetManager, "[\"TECHNICIAN\"]"), 403, "TARGET_NOT_ALLOWED");
        assertRefused(roles(adminToken(admin), admin, "[]"), 403, "TARGET_NOT_ALLOWED");
        assertRefused(
                roles(adminToken(admin), "nobody-" + UUID.randomUUID(), "[]"),
                404,
                "MEMBER_NOT_FOUND");
        assertRefused(
                roles(adminToken(admin), employeeA, "[\"CLIENT_MANAGER\",\"CLIENT_MANAGER\"]"),
                422,
                "VALIDATION_FAILED");
        assertRefused(roles(adminToken(admin), employeeA, "[\"OWNER\"]"), 422, "VALIDATION_FAILED");
        assertRefused(
                send(
                        put("/api/v1/admin/accounts/" + employeeA + "/roles"),
                        adminToken(admin),
                        "{}"),
                422,
                "VALIDATION_FAILED");
        assertRefused(roles(adminToken(admin), managerA, "[]"), 409, "LAST_ROLE");
        db.deactivate(otherManagerA);
        assertRefused(
                roles(adminToken(admin), otherManagerA, "[\"CLIENT_MANAGER\"]"),
                409,
                "ACCOUNT_DEACTIVATED");
        assertThat(db.rows(employeeA)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
    }

    private static void assertRefused(MockHttpServletResponse response, int status, String code)
            throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        assertThat(code(response)).isEqualTo(code);
    }

    @Test
    void aRemovedRoleStopsWorkingOnTheNextRequestOnBothPaths() throws Exception {
        String both =
                db.member(
                        "cmemp-" + UUID.randomUUID(),
                        a.id(),
                        a.defaultDepartment(),
                        Role.CLIENT_MANAGER,
                        Role.EMPLOYEE);
        String bearer =
                TestTokens.token(both, "work-wheels-client-manager", "work-wheels-employee");
        var session = new org.springframework.mock.web.MockHttpSession();
        var signedIn = sessionOf(both, "work-wheels-client-manager", "work-wheels-employee");
        assertThat(send(get("/api/v1/departments"), bearer, null).getStatus()).isEqualTo(200);

        assertThat(roles(adminToken(admin), both, "[]").getStatus()).isEqualTo(200);

        assertThat(send(get("/api/v1/departments"), bearer, null).getStatus()).isEqualTo(403);
        assertThat(
                        mvc.perform(get("/api/v1/departments").with(signedIn).session(session))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
        assertThat(send(get("/api/v1/demo/employee"), bearer, null).getStatus()).isEqualTo(200);
    }

    @Test
    void underTheRuleInForceAnAddedRoleWaitsForAClaim() throws Exception {
        // Documents the dependency on the ADR 0014 amendment (WW86-D01): with claims and
        // memberships, the role exists locally but a token that does not claim it gets nothing.
        String bearer = token(employeeA, Role.EMPLOYEE);
        assertThat(roles(adminToken(admin), employeeA, "[\"CLIENT_MANAGER\"]").getStatus())
                .isEqualTo(200);
        assertThat(send(get("/api/v1/departments"), bearer, null).getStatus()).isEqualTo(403);
    }

    @Autowired
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
            registrations;

    /** What the BFF session holds after a real sign-in (as in BrowserSessionTest). */
    private org.springframework.test.web.servlet.request.RequestPostProcessor sessionOf(
            String subject, String... groups) {
        return sessionSignedInAt(Instant.now(), subject, groups);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor sessionSignedInAt(
            Instant signedIn, String subject, String... groups) {
        return org.springframework.security.test.web.servlet.request
                .SecurityMockMvcRequestPostProcessors.oidcLogin()
                .clientRegistration(registrations.findByRegistrationId("authentik"))
                .oidcUser(
                        new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
                                List.of(
                                        new org.springframework.security.core.authority
                                                .SimpleGrantedAuthority("OIDC_USER")),
                                new org.springframework.security.oauth2.core.oidc.OidcIdToken(
                                        "id-token",
                                        signedIn,
                                        signedIn.plusSeconds(60),
                                        Map.of("sub", subject, "groups", List.of(groups)))));
    }

    /**
     * Group claims are those of the sign-in. Removing someone from the admin group in Authentik
     * reaches Work Wheels only when they sign in again, so a session cannot live indefinitely.
     */
    @Test
    void aBrowserSessionOlderThanItsMaximumAgeMustSignInAgain() throws Exception {
        String subject = adminAccount();
        Instant now = Instant.now();

        mvc.perform(
                        get("/api/v1/admin/accounts")
                                .with(
                                        sessionSignedInAt(
                                                now.minus(Duration.ofHours(7)),
                                                subject,
                                                "work-wheels-admin")))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                                .isOk());
        mvc.perform(
                        get("/api/v1/admin/accounts")
                                .with(
                                        sessionSignedInAt(
                                                now.minus(Duration.ofHours(9)),
                                                subject,
                                                "work-wheels-admin")))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                                .isUnauthorized());
    }

    // ---- role targets: the Fleet Manager's way to choose an account (WW-86) ----

    private MockHttpServletResponse targets(String token, String query) throws Exception {
        return send(get("/api/v1/role-targets?query=" + query), token, null);
    }

    private void name(String subject, String name) {
        db.system(() ->
                jdbc.sql("UPDATE account SET display_name = ? WHERE subject = ?")
                        .params(name, subject)
                        .update());
    }

    @Test
    void aFleetManagerFindsOnlyAccountsWhoseRolesTheyMayChange() throws Exception {
        String marker = "t" + UUID.randomUUID().toString().substring(0, 8);
        String orgless = "none-" + UUID.randomUUID();
        db.system(
                () -> jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(orgless).update());
        for (String subject :
                List.of(fleetManager, technician, employeeA, managerA, admin, orgless)) {
            name(subject, marker + " " + subject);
        }
        invitation("invited-" + marker + "@example.test", Instant.now().plusSeconds(3600));
        deactivate(adminToken(admin), managerA);

        var found = targets(token(fleetManager, Role.FLEET_MANAGER), marker);

        assertThat(found.getStatus()).as(found.getContentAsString()).isEqualTo(200);
        String body = found.getContentAsString();
        assertThat((List<String>) JsonPath.read(body, "$.items[*].subject"))
                .containsExactlyInAnyOrder(technician, employeeA);
        assertThat((List<String>) JsonPath.read(body, "$.items[*].organizationKind"))
                .containsExactlyInAnyOrder("OPERATOR", "CLIENT");
    }

    @Test
    void theRoleTargetSearchIsNotABrowsableListAndOnlyForFleetManagers() throws Exception {
        String fm = token(fleetManager, Role.FLEET_MANAGER);
        for (String query : List.of("", "ab", "  a ")) {
            var refused = send(get("/api/v1/role-targets").param("query", query), fm, null);
            assertThat(refused.getStatus()).as(query).isEqualTo(422);
            assertThat(code(refused)).isEqualTo("VALIDATION_FAILED");
        }
        assertThat(send(get("/api/v1/role-targets"), fm, null).getStatus()).isEqualTo(422);
        for (String other :
                List.of(
                        adminToken(admin),
                        token(managerA, Role.CLIENT_MANAGER),
                        token(employeeA, Role.EMPLOYEE),
                        token(technician, Role.TECHNICIAN))) {
            assertThat(targets(other, "anything").getStatus()).isEqualTo(403);
        }
        assertThat(targets(null, "anything").getStatus()).isEqualTo(401);
        // The administrator's list stays the administrator's.
        assertThat(send(get("/api/v1/admin/accounts"), fm, null).getStatus()).isEqualTo(403);
    }

    @Test
    void theRoleTargetSearchCannotListPeopleByTheirEmailDomain() throws Exception {
        String marker = "d" + UUID.randomUUID().toString().substring(0, 8);
        db.system(() ->
                jdbc.sql("UPDATE account SET email = ?, display_name = ? WHERE subject = ?")
                        .params(marker + ".person@shared-domain.test", "Someone", technician)
                        .update());
        String fm = token(fleetManager, Role.FLEET_MANAGER);

        for (String domain : List.of("@shared", "shared-domain", ".test")) {
            var found = targets(fm, domain);
            assertThat(
                            (List<String>)
                                    JsonPath.read(found.getContentAsString(), "$.items[*].subject"))
                    .as(domain)
                    .doesNotContain(technician);
        }
        for (String known : List.of(marker, marker + ".person@shared-domain.test")) {
            var found = targets(fm, known);
            assertThat(
                            (List<String>)
                                    JsonPath.read(found.getContentAsString(), "$.items[*].subject"))
                    .as(known)
                    .containsExactly(technician);
        }
    }
}
