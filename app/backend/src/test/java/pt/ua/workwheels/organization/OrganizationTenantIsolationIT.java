package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.DepartmentQuery;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-22 FR-014: row-level security on organization, department, membership and invitation, through
 * the application's own pool and role (no BYPASSRLS). Negative tests: without a scope nothing is
 * visible; a client scope sees and writes its own organization only, even when the query names
 * another one.
 */
@SpringBootTest
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class OrganizationTenantIsolationIT {
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private DepartmentQuery departments;
    @Autowired private MembershipService memberships;
    @Autowired private Organizations organizations;
    @Autowired private org.springframework.test.web.servlet.MockMvc mvc;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private AuthentikClient authentik;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private InvitationMailer mailer;

    private OrganizationFixtures db;
    private Org a;
    private Org b;
    private String personB;

    @BeforeEach
    void twoOrganizations() {
        db = new OrganizationFixtures(jdbc, tx);
        a = db.client("Isolation A");
        b = db.client("Isolation B");
        db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        personB = db.member(b.id(), b.defaultDepartment(), Role.EMPLOYEE);
        db.system(() ->
                jdbc.sql(
                                "INSERT INTO invitation (id, authentik_invitation, organization_id, department_id, email, role, status, invited_by, expires_at)"
                                        + " VALUES (?, ?, ?, ?, ?, 'EMPLOYEE', 'PENDING', 'it', now() + interval '1 day')")
                        .params(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                b.id(),
                                b.defaultDepartment(),
                                "iso-" + UUID.randomUUID() + "@example.test")
                        .update());
    }

    private <T> T in(Scope scope, Supplier<T> work) {
        return TenantContext.call(scope, () -> tx.execute(status -> work.get()));
    }

    private long countB(String table, String column) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + column + " = ?")
                .param(b.id())
                .query(Long.class)
                .single();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "organization:id",
                "department:organization_id",
                "membership:organization_id",
                "invitation:organization_id"
            })
    void aClientScopeNeverSeesAnotherOrganizationsRowsEvenWhenItAsksByName(String tableColumn) {
        String[] tc = tableColumn.split(":");
        assertThat(in(Scope.of(a.id()), () -> countB(tc[0], tc[1]))).isZero();
        assertThat(in(Scope.of(b.id()), () -> countB(tc[0], tc[1]))).isPositive();
        assertThat(in(Scope.ALL, () -> countB(tc[0], tc[1]))).isPositive();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "organization:id",
                "department:organization_id",
                "membership:organization_id",
                "invitation:organization_id"
            })
    void withoutAScopeNothingIsVisible(String tableColumn) {
        String[] tc = tableColumn.split(":");
        Long visible = tx.execute(status -> countB(tc[0], tc[1]));
        assertThat(visible).isZero();
    }

    @Test
    void aClientScopeCannotWriteIntoAnotherOrganization() {
        assertThatThrownBy(() ->
                        in(
                                Scope.of(a.id()),
                                () ->
                                        jdbc.sql(
                                                        "INSERT INTO department (id, organization_id, name, quota) VALUES (?, ?, 'Smuggled', 0)")
                                                .params(UUID.randomUUID(), b.id())
                                                .update()))
                .rootCause()
                .hasMessageContaining("violates row-level security policy");
        assertThatThrownBy(() ->
                        in(
                                Scope.of(a.id()),
                                () ->
                                        jdbc.sql(
                                                        "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, 'EMPLOYEE', ?, ?)")
                                                .params(personB, b.id(), b.defaultDepartment())
                                                .update()))
                .rootCause()
                .hasMessageContaining("violates row-level security policy");
        // An update or delete across the boundary touches nothing.
        assertThat(
                        in(
                                Scope.of(a.id()),
                                () ->
                                        jdbc.sql(
                                                        "UPDATE membership SET department_id = ? WHERE subject = ?")
                                                .params(a.defaultDepartment(), personB)
                                                .update()))
                .isZero();
        assertThat(
                        in(
                                Scope.of(a.id()),
                                () ->
                                        jdbc.sql("DELETE FROM department WHERE organization_id = ?")
                                                .param(b.id())
                                                .update()))
                .isZero();
        assertThat(db.rows(personB)).containsExactly("EMPLOYEE:" + b.defaultDepartment());
    }

    @Test
    void theDepartmentQueryAnswersOnlyInsideTheCallersScope() {
        assertThat(in(Scope.of(a.id()), () -> departments.find(b.defaultDepartment()))).isEmpty();
        assertThat(in(Scope.of(a.id()), () -> departments.departmentsOf(b.id()))).isEmpty();
        assertThat(in(Scope.of(b.id()), () -> departments.departmentsOf(b.id())))
                .extracting(d -> d.name())
                .containsExactly("General");
    }

    @Test
    void theIdentityLookupStillResolvesASignedInUserBeforeAnyScopeExists() {
        // Bounded system read no. 1 (research R6): sign-in and the tenant filter run without a
        // scope.
        assertThat(TenantContext.current()).isNull();
        assertThat(memberships.findBySubject(personB))
                .extracting(m -> m.organizationId())
                .containsExactly(b.id());
        // Inside another organization's transaction the same lookup sees nothing of B.
        assertThat(in(Scope.of(a.id()), () -> memberships.findBySubject(personB))).isEmpty();
    }

    @Test
    void bookingDepartmentIsTheEmployeeRowsDepartmentAndEmptyWithoutThatRole() {
        UUID cardiology = db.department(a.id(), "Cardiology");
        String employee = db.member(a.id(), cardiology, Role.EMPLOYEE);
        String manager = db.member(a.id(), a.defaultDepartment(), Role.CLIENT_MANAGER);
        assertThat(memberships.bookingDepartmentOf(employee)).contains(cardiology);
        assertThat(memberships.bookingDepartmentOf(manager)).isEmpty();
    }

    @Test
    void theAdminsClientListSeesEveryClientOrganizationWithoutAScope() {
        // Bounded system read no. 3 (research R6): ADMIN has no tenant scope.
        assertThat(TenantContext.current()).isNull();
        assertThat(organizations.listClients()).extracting(o -> o.id()).contains(a.id(), b.id());
    }

    @Test
    void anAdminInvitesAClientManagerIntoAnyClientOrganizationThroughHttp() throws Exception {
        org.mockito.BDDMockito.given(authentik.userExists(org.mockito.ArgumentMatchers.anyString()))
                .willReturn(false);
        org.mockito.BDDMockito.given(
                        authentik.createInvitation(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.any()))
                .willReturn(UUID.randomUUID());
        String email = "cm-" + UUID.randomUUID() + "@example.test";
        var response =
                mvc.perform(
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                        .post("/api/v1/invitations")
                                        .header(
                                                "Authorization",
                                                "Bearer "
                                                        + pt.ua.workwheels.support.TestTokens
                                                                .admin())
                                        .contentType("application/json")
                                        .content(
                                                "{\"email\":\""
                                                        + email
                                                        + "\",\"name\":\"New CM\",\"role\":\"CLIENT_MANAGER\",\"organizationId\":\""
                                                        + b.id()
                                                        + "\"}"))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT organization_id FROM invitation WHERE email = ?")
                                        .param(email)
                                        .query(UUID.class)
                                        .single()))
                .isEqualTo(b.id());
    }

    @Test
    void theOrganizationListAnswersEachCallerThroughHttp() throws Exception {
        // Regression found in review: the list ran without a transaction, so with forced RLS it saw
        // no row for any scope (the fleet area then had no organization to pick).
        UUID operator =
                db.system(() ->
                        jdbc.sql(
                                        "SELECT id FROM organization WHERE kind = 'OPERATOR' ORDER BY name LIMIT 1")
                                .query(UUID.class)
                                .single());
        String fleet = db.member("fm-" + UUID.randomUUID(), operator, null, Role.FLEET_MANAGER);
        String manager =
                db.member(
                        "cm-" + UUID.randomUUID(),
                        b.id(),
                        b.defaultDepartment(),
                        Role.CLIENT_MANAGER);

        String all =
                get(
                        "/api/v1/organizations",
                        pt.ua.workwheels.support.TestTokens.token(
                                fleet, "work-wheels-fleet-manager"));
        assertThat(all).contains(a.id().toString(), b.id().toString());

        String own =
                get(
                        "/api/v1/organizations",
                        pt.ua.workwheels.support.TestTokens.token(
                                manager, "work-wheels-client-manager"));
        assertThat(own).contains(b.id().toString()).doesNotContain(a.id().toString());
    }

    private String get(String path, String token) throws Exception {
        var response =
                mvc.perform(
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                        .get(path)
                                        .header("Authorization", "Bearer " + token))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }
}
