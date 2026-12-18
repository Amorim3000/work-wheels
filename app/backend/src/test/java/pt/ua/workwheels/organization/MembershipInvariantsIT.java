package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Invariants of the shared role-change service and of the membership table that WW-86 relies on
 * (ADR 0016 amendment: one organization per account; ADR 0014: ADMIN is never changed through the
 * product; roles belong to the right kind of organization). Each one is checked twice: by the
 * service, with its refusal code, and by the database, so that no other writer can break it.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class MembershipInvariantsIT {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
    private static final Set<Role> ADMIN = EnumSet.of(Role.ADMIN);
    private static final Set<Role> FLEET_MANAGER_AND_ADMIN =
            EnumSet.of(Role.FLEET_MANAGER, Role.ADMIN);

    @Autowired private MembershipAdministration administration;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org client;

    @BeforeEach
    void organizations() {
        db = new OrganizationFixtures(jdbc, tx);
        client = db.client("Invariants");
    }

    private MembershipAdministration.Member apply(
            Scope scope, Set<Role> actorRoles, UUID organization, String subject, Role... roles) {
        Set<Role> requested = EnumSet.noneOf(Role.class);
        requested.addAll(java.util.List.of(roles));
        return TenantContext.call(
                scope,
                () ->
                        administration.apply(
                                "actor-" + UUID.randomUUID(),
                                actorRoles,
                                organization,
                                subject,
                                null,
                                requested));
    }

    private void grantAdmin(String subject) {
        db.system(() ->
                jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                        .param(subject)
                        .update());
    }

    private static void refusedWith(Code code, Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(
                        MembershipRefusal.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void aTargetHoldingAdminIsRefusedEvenForARoleTheActorManages() {
        String fleetManagerAndAdmin = db.member(OPERATOR, OPERATIONS, Role.FLEET_MANAGER);
        grantAdmin(fleetManagerAndAdmin);

        refusedWith(
                Code.TARGET_NOT_ALLOWED,
                () -> apply(Scope.ALL, ADMIN, OPERATOR, fleetManagerAndAdmin));
        refusedWith(
                Code.TARGET_NOT_ALLOWED,
                () ->
                        apply(
                                Scope.ALL,
                                EnumSet.of(Role.FLEET_MANAGER),
                                OPERATOR,
                                fleetManagerAndAdmin,
                                Role.FLEET_MANAGER,
                                Role.TECHNICIAN));
        assertThat(db.rows(fleetManagerAndAdmin))
                .containsExactly("ADMIN:-", "FLEET_MANAGER:" + OPERATIONS);
    }

    @Test
    void aMultiRoleActorGetsTheUnionOfItsRowsAndNothingMore() {
        String employee = db.member(client.id(), client.defaultDepartment(), Role.EMPLOYEE);

        var result =
                apply(
                        Scope.of(client.id()),
                        FLEET_MANAGER_AND_ADMIN,
                        client.id(),
                        employee,
                        Role.CLIENT_MANAGER);

        assertThat(result.roles()).containsExactly(Role.CLIENT_MANAGER, Role.EMPLOYEE);
        refusedWith(
                Code.TARGET_NOT_ALLOWED,
                () ->
                        apply(
                                Scope.of(client.id()),
                                FLEET_MANAGER_AND_ADMIN,
                                client.id(),
                                employee,
                                Role.CLIENT_MANAGER,
                                Role.EMPLOYEE));
    }

    @Test
    void anOperatorRoleIsNeverPlacedInAClientOrganizationAndTheReverse() {
        String employee = db.member(client.id(), client.defaultDepartment(), Role.EMPLOYEE);
        String technician = db.member(OPERATOR, OPERATIONS, Role.TECHNICIAN);

        refusedWith(
                Code.TARGET_NOT_ALLOWED,
                () ->
                        apply(
                                Scope.of(client.id()),
                                ADMIN,
                                client.id(),
                                employee,
                                Role.FLEET_MANAGER));
        refusedWith(
                Code.TARGET_NOT_ALLOWED,
                () -> apply(Scope.ALL, ADMIN, OPERATOR, technician, Role.CLIENT_MANAGER));
        assertThat(db.rows(employee)).containsExactly("EMPLOYEE:" + client.defaultDepartment());
        assertThat(db.rows(technician)).containsExactly("TECHNICIAN:" + OPERATIONS);
    }

    @Test
    void theDatabaseKeepsOneOrganizationPerAccount() {
        String employee = db.member(client.id(), client.defaultDepartment(), Role.EMPLOYEE);
        Org other = db.client("Other");

        assertThatThrownBy(() ->
                        db.system(() ->
                                jdbc.sql(
                                                "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, 'CLIENT_MANAGER', ?, ?)")
                                        .params(employee, other.id(), other.defaultDepartment())
                                        .update()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(db.rows(employee)).containsExactly("EMPLOYEE:" + client.defaultDepartment());
    }

    @Test
    void theDatabaseRefusesAdminOnAClientAccountAndRolesInTheWrongKindOfOrganization() {
        String employee = db.member(client.id(), client.defaultDepartment(), Role.EMPLOYEE);

        assertThatThrownBy(() -> grantAdmin(employee))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () -> db.member(client.id(), client.defaultDepartment(), Role.TECHNICIAN))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.member(OPERATOR, OPERATIONS, Role.EMPLOYEE))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(db.rows(employee)).containsExactly("EMPLOYEE:" + client.defaultDepartment());
    }

    @Test
    void anAdminAccountNeverJoinsAClientOrganization() {
        String admin = "sub-" + UUID.randomUUID();
        db.system(() -> jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(admin).update());
        grantAdmin(admin);

        assertThatThrownBy(() ->
                        db.system(() ->
                                jdbc.sql(
                                                "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, 'EMPLOYEE', ?, ?)")
                                        .params(admin, client.id(), client.defaultDepartment())
                                        .update()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(db.rows(admin)).containsExactly("ADMIN:-");
    }
}
