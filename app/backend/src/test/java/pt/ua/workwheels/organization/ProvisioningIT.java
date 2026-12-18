package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailSendException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.InvitationService.Command;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.web.Conflict;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Who may invite whom, tenant scoping and single-use binding, against real PostgreSQL. Authentik
 * and SMTP are doubles.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class ProvisioningIT {
    @Autowired private InvitationService invitations;
    @Autowired private MembershipService memberships;
    @Autowired private Organizations organizations;
    @Autowired private JdbcClient appJdbc;
    @Autowired private org.springframework.core.env.Environment environment;

    /**
     * Fixtures and checks on persisted rows go through a cross-organization verification
     * connection: the organization tables have row-level security (WW-22).
     */
    private JdbcClient jdbc;

    @Autowired private PlatformTransactionManager transactionManager;
    @MockitoBean private AuthentikClient authentik;
    @MockitoBean private InvitationMailer mailer;

    private UUID clientA;
    private UUID clientB;
    private UUID departmentA;
    private String admin;
    private String fleet;
    private String managerA;
    private String suffix;

    @BeforeEach
    void data() {
        jdbc = pt.ua.workwheels.support.SystemJdbc.client(environment);
        suffix = UUID.randomUUID().toString().substring(0, 8);
        given(authentik.userExists(anyString())).willReturn(false);
        given(authentik.createInvitation(anyString(), any(), any()))
                .willAnswer(i -> UUID.randomUUID());
        var a = system(() -> organizations.createClient("Client A " + suffix));
        var b = system(() -> organizations.createClient("Client B " + suffix));
        clientA = a.id();
        clientB = b.id();
        departmentA = a.defaultDepartmentId();
        admin = "admin-" + suffix;
        fleet = "fleet-" + suffix;
        managerA = "manager-a-" + suffix;
        account(admin);
        jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                .param(admin)
                .update();
        account(managerA);
        jdbc.sql(
                        "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, 'CLIENT_MANAGER', ?, ?)")
                .params(managerA, clientA, departmentA)
                .update();
    }

    /** WW-86 foundation: a membership needs its account (fk_membership_account). */
    private void account(String subject) {
        jdbc.sql("INSERT INTO account (subject) VALUES (?) ON CONFLICT DO NOTHING")
                .param(subject)
                .update();
    }

    private long accounts(String subject) {
        return jdbc.sql("SELECT count(*) FROM account WHERE subject = ? AND status = 'ACTIVE'")
                .param(subject)
                .query(Long.class)
                .single();
    }

    /**
     * The tenant scope production binds before the invitation transaction (TenantContextFilter and
     * ProvisioningController): ADMIN the system scope, FLEET_MANAGER every organization, a client
     * manager his own organization only.
     */
    /** A transaction in the explicit system scope, as a cross-organization caller would have. */
    private <T> T system(java.util.function.Supplier<T> work) {
        return TenantContext.system(() ->
                new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                        .execute(status -> work.get()));
    }

    private InvitationService.Created invite(String inviter, Set<Role> roles, Command command) {
        TenantContext.Scope scope;
        if (roles.contains(Role.FLEET_MANAGER) || roles.contains(Role.ADMIN)) {
            scope = TenantContext.Scope.ALL;
        } else {
            scope =
                    memberships
                            .findBySubjectAndRole(inviter, Role.CLIENT_MANAGER)
                            .map(m -> TenantContext.Scope.of(m.organizationId()))
                            .orElse(null);
        }
        if (scope == null) {
            return invitations.invite(inviter, roles, command);
        }
        return TenantContext.call(scope, () -> invitations.invite(inviter, roles, command));
    }

    private Command cmd(Role role, UUID org, UUID dept) {
        return new Command(
                "new-" + UUID.randomUUID() + "@example.test", "New Person", role, org, dept);
    }

    @Test
    void adminProvisionsFleetAndClientManagersButNoOtherRole() {
        assertThat(invite(admin, Set.of(Role.ADMIN), cmd(Role.FLEET_MANAGER, null, null)).role())
                .isEqualTo(Role.FLEET_MANAGER);
        assertThat(
                        invite(admin, Set.of(Role.ADMIN), cmd(Role.CLIENT_MANAGER, clientA, null))
                                .role())
                .isEqualTo(Role.CLIENT_MANAGER);
        for (Role role : new Role[] {Role.EMPLOYEE, Role.TECHNICIAN, Role.ADMIN}) {
            assertThatThrownBy(() -> invite(admin, Set.of(Role.ADMIN), cmd(role, clientA, null)))
                    .as("admin inviting %s", role)
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void fleetManagerInvitesClientManagersAndTechniciansOnly() {
        invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(Role.CLIENT_MANAGER, clientA, null));
        invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(Role.TECHNICIAN, null, null));
        for (Role role : new Role[] {Role.FLEET_MANAGER, Role.ADMIN, Role.EMPLOYEE}) {
            assertThatThrownBy(() ->
                            invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(role, clientA, null)))
                    .as("fleet manager inviting %s", role)
                    .isInstanceOf(AccessDeniedException.class);
        }
        assertThatThrownBy(() ->
                        invite(
                                fleet,
                                Set.of(Role.FLEET_MANAGER),
                                cmd(Role.CLIENT_MANAGER, UUID.randomUUID(), null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void clientManagerInvitesEmployeesOfTheirOwnOrganizationOnly() {
        invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(Role.EMPLOYEE, null, null));
        assertThatThrownBy(() ->
                        invite(
                                managerA,
                                Set.of(Role.CLIENT_MANAGER),
                                cmd(Role.EMPLOYEE, clientB, null)))
                .isInstanceOf(AccessDeniedException.class);
        UUID foreignDepartment =
                system(() -> organizations.find(clientB)).orElseThrow().defaultDepartmentId();
        assertThatThrownBy(() ->
                        invite(
                                managerA,
                                Set.of(Role.CLIENT_MANAGER),
                                cmd(Role.EMPLOYEE, null, foreignDepartment)))
                .isInstanceOf(AccessDeniedException.class);
        for (Role role :
                new Role[] {Role.CLIENT_MANAGER, Role.TECHNICIAN, Role.FLEET_MANAGER, Role.ADMIN}) {
            assertThatThrownBy(() ->
                            invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(role, clientA, null)))
                    .as("client manager inviting %s", role)
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void duplicateIdentityOrPendingInvitationIsAConflict() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        invite(managerA, Set.of(Role.CLIENT_MANAGER), command);
        assertThatThrownBy(() -> invite(managerA, Set.of(Role.CLIENT_MANAGER), command))
                .isInstanceOf(Conflict.class);
        given(authentik.userExists(anyString())).willReturn(true);
        assertThatThrownBy(() ->
                        invite(
                                managerA,
                                Set.of(Role.CLIENT_MANAGER),
                                cmd(Role.EMPLOYEE, null, null)))
                .isInstanceOf(Conflict.class);
    }

    @Test
    void invitationBindsOnceWithTheStoredRoleAndOrganization() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID id = invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        String sub = "sub-" + suffix;

        // A token claiming a different role or email cannot consume the invitation.
        assertThat(invitations.bind(sub, id.toString(), "CLIENT_MANAGER", command.email()))
                .isEmpty();
        assertThat(invitations.bind(sub, id.toString(), "EMPLOYEE", "other@example.test"))
                .isEmpty();
        assertThat(invitations.bind(sub, "not-a-uuid", "EMPLOYEE", command.email())).isEmpty();

        var membership =
                invitations.bind(sub, id.toString(), "EMPLOYEE", command.email()).orElseThrow();
        assertThat(membership.organizationId()).isEqualTo(clientA);
        assertThat(memberships.findBySubject(sub)).hasSize(1);
        // WW-86 foundation: binding creates the account in the same transaction.
        assertThat(accounts(sub)).isEqualTo(1);
        // Reuse by another identity fails.
        assertThat(invitations.bind("other-" + suffix, id.toString(), "EMPLOYEE", command.email()))
                .isEmpty();
        assertThat(memberships.findBySubject("other-" + suffix)).isEmpty();
        assertThat(accounts("other-" + suffix)).isZero();
        // The identity that consumed it (a concurrent first request) gets its membership back, and
        // no second one is created.
        assertThat(invitations.bind(sub, id.toString(), "EMPLOYEE", command.email()))
                .contains(membership);
        assertThat(memberships.findBySubject(sub)).hasSize(1);
        // ...but still not with a token claiming another role or email.
        assertThat(invitations.bind(sub, id.toString(), "CLIENT_MANAGER", command.email()))
                .isEmpty();
        assertThat(invitations.bind(sub, id.toString(), "EMPLOYEE", "other@example.test"))
                .isEmpty();
    }

    @Test
    void concurrentFirstRequestsOfTheSameIdentityBothGetTheMembership() throws Exception {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID id = invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        String sub = "racer-" + suffix;
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var results =
                    new java.util.ArrayList<
                            java.util.concurrent.Future<
                                    java.util.Optional<
                                            pt.ua.workwheels.organization.api.Membership>>>();
            for (int i = 0; i < 4; i++) {
                results.add(
                        pool.submit(() -> {
                            start.await();
                            return invitations.bind(
                                    sub, id.toString(), "EMPLOYEE", command.email());
                        }));
            }
            start.countDown();
            for (var result : results) {
                assertThat(result.get())
                        .as("every concurrent first request is provisioned")
                        .isPresent();
            }
        }
        assertThat(memberships.findBySubject(sub)).hasSize(1);
    }

    @Test
    void invitedUsersLandInTheOrganizationsDefaultDepartment() {
        UUID fleetOperations = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
        UUID fleetInvite =
                invite(admin, Set.of(Role.ADMIN), cmd(Role.FLEET_MANAGER, null, null)).id();
        UUID technicianInvite =
                invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(Role.TECHNICIAN, null, null)).id();
        UUID managerInvite =
                invite(admin, Set.of(Role.ADMIN), cmd(Role.CLIENT_MANAGER, clientA, null)).id();

        assertThat(departmentOf(fleetInvite)).as("fleet manager").isEqualTo(fleetOperations);
        assertThat(departmentOf(technicianInvite)).as("technician").isEqualTo(fleetOperations);
        assertThat(departmentOf(managerInvite)).as("client manager").isEqualTo(departmentA);
        assertThat(
                        jdbc.sql("SELECT name FROM department WHERE id = ?")
                                .param(departmentA)
                                .query(String.class)
                                .single())
                .isEqualTo("General");
    }

    @Test
    void theDefaultDepartmentDoesNotDependOnIdOrderWhenAnOrganizationHasSeveral() {
        // A department whose id sorts before 'General' (and before any random UUID) must not become
        // the default.
        UUID first =
                UUID.fromString(
                        "00000000-0000-0000-0000-" + UUID.randomUUID().toString().substring(24));
        jdbc.sql(
                        "INSERT INTO department (id, organization_id, name, quota) VALUES (?, ?, 'Aaa ' || ?, 0)")
                .params(first, clientB, suffix)
                .update();
        UUID general =
                system(() -> organizations.find(clientB)).orElseThrow().defaultDepartmentId();
        assertThat(general).isNotEqualTo(first);
        assertThat(
                        jdbc.sql("SELECT name FROM department WHERE id = ?")
                                .param(general)
                                .query(String.class)
                                .single())
                .isEqualTo("General");
    }

    private UUID departmentOf(UUID invitation) {
        return jdbc.sql("SELECT department_id FROM invitation WHERE id = ?")
                .param(invitation)
                .query(UUID.class)
                .single();
    }

    @Test
    void aMailFailureWithdrawsTheAuthentikInvitationAndLeavesNoLocalRow() {
        UUID token = UUID.randomUUID();
        given(authentik.createInvitation(anyString(), any(), any())).willReturn(token);
        willThrow(new MailSendException("smtp down"))
                .given(mailer)
                .send(anyString(), anyString(), any());
        Command command = cmd(Role.EMPLOYEE, null, null);

        assertThatThrownBy(() -> invite(managerA, Set.of(Role.CLIENT_MANAGER), command))
                .isInstanceOf(MailSendException.class);

        verify(authentik).deleteInvitation(token);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM invitation WHERE email = ?")
                                .param(command.email())
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void aLocalRollbackAfterTheMailWasSentStillWithdrawsTheAuthentikInvitation() {
        UUID token = UUID.randomUUID();
        given(authentik.createInvitation(anyString(), any(), any())).willReturn(token);
        Command command = cmd(Role.EMPLOYEE, null, null);

        // The invitation joins an outer transaction that does not commit (as when the commit itself
        // fails). The scope is the inviter's, bound before the outer transaction begins.
        TenantContext.call(
                TenantContext.Scope.of(clientA),
                () ->
                        new TransactionTemplate(transactionManager)
                                .execute(status -> {
                                    invitations.invite(
                                            managerA, Set.of(Role.CLIENT_MANAGER), command);
                                    status.setRollbackOnly();
                                    return null;
                                }));

        verify(mailer).send(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(token));
        verify(authentik).deleteInvitation(token);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM invitation WHERE email = ?")
                                .param(command.email())
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void
            aFailedCompensationDoesNotHideTheMailFailureAndLeavesNoLocalRowSoTheLeftoverLinkProvisionsNobody() {
        UUID token = UUID.randomUUID();
        given(authentik.createInvitation(anyString(), any(), any())).willReturn(token);
        willThrow(new MailSendException("smtp down"))
                .given(mailer)
                .send(anyString(), anyString(), any());
        willThrow(new IllegalStateException("Authentik unavailable"))
                .given(authentik)
                .deleteInvitation(token);
        Command command = cmd(Role.EMPLOYEE, null, null);

        assertThatThrownBy(() -> invite(managerA, Set.of(Role.CLIENT_MANAGER), command))
                .as("the caller still sees the original failure, so the admin knows to retry")
                .isInstanceOf(MailSendException.class);

        verify(authentik).deleteInvitation(token);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM invitation WHERE email = ?")
                                .param(command.email())
                                .query(Long.class)
                                .single())
                .isZero();
        // Fail-closed: the invitation id that the stranded Authentik invitation carries (ww_invite)
        // matches no local row.
        @SuppressWarnings("unchecked")
        var fixedData = org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
        verify(authentik).createInvitation(anyString(), any(), fixedData.capture());
        String strandedInviteId = (String) fixedData.getValue().get("attributes.ww_invite");
        assertThat(
                        invitations.bind(
                                "leftover-" + suffix,
                                strandedInviteId,
                                "EMPLOYEE",
                                command.email()))
                .isEmpty();
        assertThat(memberships.findBySubject("leftover-" + suffix)).isEmpty();
        // The admin's retry works: nothing local blocks it.
        org.mockito.Mockito.reset(mailer);
        assertThat(invite(managerA, Set.of(Role.CLIENT_MANAGER), command).email())
                .isEqualTo(command.email());
    }

    @Test
    void theDatabaseRefusesASecondDefaultDepartmentInAnOrganization() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, 'Second ' || ?, true, 0)")
                                .params(UUID.randomUUID(), clientA, suffix)
                                .update())
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void aLostResponseToTheAuthentikCreateCallStillWithdrawsTheInvitationByName() {
        given(authentik.createInvitation(anyString(), any(), any()))
                .willThrow(new IllegalStateException("response lost"));
        Command command = cmd(Role.EMPLOYEE, null, null);

        assertThatThrownBy(() -> invite(managerA, Set.of(Role.CLIENT_MANAGER), command))
                .isInstanceOf(IllegalStateException.class);

        var name = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(authentik).createInvitation(name.capture(), any(), any());
        verify(authentik).deleteInvitationNamed(name.getValue());
        verify(authentik, never()).deleteInvitation(any());
        assertThat(
                        jdbc.sql("SELECT count(*) FROM invitation WHERE email = ?")
                                .param(command.email())
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void aCommittedInvitationIsNeverWithdrawn() {
        UUID token = UUID.randomUUID();
        given(authentik.createInvitation(anyString(), any(), any())).willReturn(token);

        invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(Role.EMPLOYEE, null, null));

        verify(authentik, never()).deleteInvitation(token);
    }

    @Test
    void expiredInvitationsAreDeletedInAuthentikOnlyAfterTheRevocationCommits() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID old = invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        UUID oldToken =
                jdbc.sql("SELECT authentik_invitation FROM invitation WHERE id = ?")
                        .param(old)
                        .query(UUID.class)
                        .single();
        jdbc.sql("UPDATE invitation SET expires_at = ? WHERE id = ?")
                .params(java.sql.Timestamp.from(Instant.now().minusSeconds(5)), old)
                .update();
        willThrow(new MailSendException("smtp down"))
                .given(mailer)
                .send(anyString(), anyString(), any());

        assertThatThrownBy(() -> invite(managerA, Set.of(Role.CLIENT_MANAGER), command))
                .isInstanceOf(MailSendException.class);

        // The renewal rolled back, so the old row is still PENDING locally and its Authentik
        // invitation was not touched.
        verify(authentik, never()).deleteInvitation(oldToken);
        assertThat(
                        jdbc.sql("SELECT status FROM invitation WHERE id = ?")
                                .param(old)
                                .query(String.class)
                                .single())
                .isEqualTo("PENDING");
    }

    @Test
    void expiredInvitationCannotBeUsed() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID id = invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        jdbc.sql("UPDATE invitation SET expires_at = ? WHERE id = ?")
                .params(java.sql.Timestamp.from(Instant.now().minusSeconds(5)), id)
                .update();
        assertThat(invitations.bind("late-" + suffix, id.toString(), "EMPLOYEE", command.email()))
                .isEmpty();
    }

    /**
     * WW-86 US5 (T070): a duplicate address is refused before anything is sent. No Authentik
     * invitation, no e-mail and no new row.
     */
    @Test
    void aDuplicateAddressIsRefusedWithoutAnAuthentikInvitationOrAnEmail() {
        String existing = "taken-" + suffix + "@example.test";
        given(authentik.userExists(existing)).willReturn(true);
        assertThatThrownBy(() ->
                        invite(
                                managerA,
                                Set.of(Role.CLIENT_MANAGER),
                                new Command(existing, "Taken", Role.EMPLOYEE, null, null)))
                .isInstanceOfSatisfying(
                        Conflict.class,
                        e -> assertThat(e.getMessage()).isEqualTo("IDENTITY_EXISTS"));

        verify(authentik, never()).createInvitation(anyString(), any(), any());
        verify(mailer, never()).send(anyString(), anyString(), any());

        Command pending = cmd(Role.EMPLOYEE, null, null);
        invite(managerA, Set.of(Role.CLIENT_MANAGER), pending);
        org.mockito.Mockito.clearInvocations(authentik, mailer);
        assertThatThrownBy(() -> invite(managerA, Set.of(Role.CLIENT_MANAGER), pending))
                .isInstanceOfSatisfying(
                        Conflict.class,
                        e -> assertThat(e.getMessage()).isEqualTo("INVITATION_PENDING"));

        verify(authentik, never()).createInvitation(anyString(), any(), any());
        verify(mailer, never()).send(anyString(), anyString(), any());
        assertThat(
                        jdbc.sql("SELECT count(*) FROM invitation WHERE lower(email) IN (?, ?)")
                                .params(existing, pending.email().toLowerCase())
                                .query(Long.class)
                                .single())
                .isEqualTo(1L);
    }

    @Test
    void anExpiredInvitationOfAnotherOrganizationDoesNotBlockTheAddress() {
        // Regression found in review: with RLS the client manager's scope hid the operator's
        // expired
        // invitation, and the global unique index on pending e-mails then refused every new one.
        String email = "shared-" + suffix + "@example.test";
        UUID old =
                invite(
                                fleet,
                                Set.of(Role.FLEET_MANAGER),
                                new Command(email, "Shared", Role.TECHNICIAN, null, null))
                        .id();
        jdbc.sql("UPDATE invitation SET expires_at = ? WHERE id = ?")
                .params(java.sql.Timestamp.from(Instant.now().minusSeconds(5)), old)
                .update();

        UUID renewed =
                invite(
                                managerA,
                                Set.of(Role.CLIENT_MANAGER),
                                new Command(email, "Shared", Role.EMPLOYEE, null, null))
                        .id();

        assertThat(renewed).isNotEqualTo(old);
        assertThat(
                        jdbc.sql("SELECT status FROM invitation WHERE id = ?")
                                .param(old)
                                .query(String.class)
                                .single())
                .isEqualTo("REVOKED");
    }

    @Test
    void anExpiredPendingInvitationIsReplacedAndTheOldOneCanNeverBeUsed() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID old = invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        UUID oldToken =
                jdbc.sql("SELECT authentik_invitation FROM invitation WHERE id = ?")
                        .param(old)
                        .query(UUID.class)
                        .single();
        jdbc.sql("UPDATE invitation SET expires_at = ? WHERE id = ?")
                .params(java.sql.Timestamp.from(Instant.now().minusSeconds(5)), old)
                .update();

        UUID renewed = invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();

        assertThat(renewed).isNotEqualTo(old);
        verify(authentik).deleteInvitation(oldToken); // once the revocation committed
        assertThat(
                        jdbc.sql("SELECT status FROM invitation WHERE id = ?")
                                .param(old)
                                .query(String.class)
                                .single())
                .isEqualTo("REVOKED");
        assertThat(
                        invitations.bind(
                                "sub-old-" + suffix, old.toString(), "EMPLOYEE", command.email()))
                .isEmpty();
        assertThat(
                        invitations.bind(
                                "sub-new-" + suffix,
                                renewed.toString(),
                                "EMPLOYEE",
                                command.email()))
                .isPresent();
    }

    @Test
    void theOperatorOrganizationExistsWithoutAnySeed() {
        assertThat(system(() -> organizations.operatorOrganization())).isNotNull();
        assertThat(organizations.listClients()).allMatch(o -> "CLIENT".equals(o.kind()));
    }

    @Test
    void adminIsProvisionedOnceFromTheGroupWithoutAnOrganization() {
        String sub = "admin-" + suffix;
        var first = memberships.provisionAdmin(sub).orElseThrow();
        assertThat(first.role()).isEqualTo(Role.ADMIN);
        assertThat(first.organizationId()).isNull();
        assertThat(memberships.provisionAdmin(sub)).isPresent();
    }

    @Test
    void membershipsAreIsolatedPerOrganization() {
        assertThatThrownBy(() -> memberships.requireMembership(managerA, clientB))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(memberships.requireMembership(managerA, clientA).organizationName())
                .startsWith("Client A");
        assertThatThrownBy(() -> memberships.requireMembership(admin, clientA))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anIdentityHoldsSeveralExplicitlyAssignedRolesAndAdminDoesNotReplaceTheOthers() {
        String sub = "dual-" + suffix;
        UUID operator = system(() -> organizations.operatorOrganization());
        account(sub);
        jdbc.sql(
                        "INSERT INTO membership (subject, role, organization_id) VALUES (?, 'FLEET_MANAGER', ?)")
                .params(sub, operator)
                .update();
        assertThat(memberships.findBySubject(sub))
                .extracting(m -> m.role())
                .containsExactly(Role.FLEET_MANAGER);

        memberships.provisionAdmin(sub);

        assertThat(memberships.findBySubject(sub))
                .extracting(m -> m.role())
                .containsExactlyInAnyOrder(Role.FLEET_MANAGER, Role.ADMIN);
        assertThat(
                        memberships
                                .findBySubjectAndRole(sub, Role.FLEET_MANAGER)
                                .orElseThrow()
                                .organizationId())
                .isEqualTo(operator);
        assertThat(memberships.requireMembership(sub, operator).role())
                .isEqualTo(Role.FLEET_MANAGER);
        assertThatThrownBy(() ->
                        jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                                .param(sub)
                                .update())
                .as("the same role cannot be held twice")
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    // ---- WW-86 foundation: the account row --------------------------------------------------

    @Test
    void provisioningAnAdminCreatesItsActiveAccountOnce() {
        String sub = "new-admin-" + suffix;
        memberships.provisionAdmin(sub);
        memberships.provisionAdmin(sub);
        assertThat(accounts(sub)).isEqualTo(1);
    }

    @Test
    void aMembershipCannotExistWithoutItsAccount() {
        assertThatThrownBy(() ->
                        jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                                .param("orphan-" + suffix)
                                .update())
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("fk_membership_account");
    }

    @Test
    void operatorMembersByRoleLeaveOutDeactivatedTechnicians() {
        // A client organization can no longer hold a technician at all (WW-22, V17), so what the
        // assignment picker has to leave out is the deactivated account (WW-86).
        String active = "op-tech-" + suffix;
        String gone = "gone-tech-" + suffix;
        UUID operator =
                jdbc.sql("SELECT id FROM organization WHERE kind = 'OPERATOR'")
                        .query(UUID.class)
                        .single();
        for (String subject : List.of(active, gone)) {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(subject).update();
            jdbc.sql(
                            "INSERT INTO membership (subject, role, organization_id) VALUES (?, 'TECHNICIAN', ?)")
                    .params(subject, operator)
                    .update();
        }
        jdbc.sql(
                        "UPDATE account SET status = 'DEACTIVATED', deactivated_at = now(), idp_sync = 'DONE' WHERE subject = ?")
                .param(gone)
                .update();

        for (var found :
                pt.ua.workwheels.organization.api.TenantContext.system(() ->
                        List.of(
                                memberships.findOperatorMembersByRole(Role.TECHNICIAN),
                                memberships.findByRole(Role.TECHNICIAN)))) {
            assertThat(found).extracting(m -> m.subject()).contains(active).doesNotContain(gone);
        }
    }

    /**
     * The technician picker ({@code GET /api/v1/technicians}) and the assignment check call this
     * outside any transaction. Since V16 the membership table has row-level security, so a read
     * without a tenant scope sees no rows: every technician was refused with NOT_A_TECHNICIAN (e2e
     * run 50033845003 on #110).
     */
    @Test
    void operatorMembersByRoleAreFoundWhenCalledOutsideATransaction() {
        String operatorTech = "op-tech-notx-" + suffix;
        UUID operator =
                jdbc.sql("SELECT id FROM organization WHERE kind = 'OPERATOR'")
                        .query(UUID.class)
                        .single();
        account(operatorTech);
        jdbc.sql(
                        "INSERT INTO membership (subject, role, organization_id) VALUES (?, 'TECHNICIAN', ?)")
                .params(operatorTech, operator)
                .update();

        assertThat(memberships.findOperatorMembersByRole(Role.TECHNICIAN))
                .extracting(m -> m.subject())
                .contains(operatorTech);
        assertThat(memberships.findOperatorMembersByRole(Role.CLIENT_MANAGER))
                .extracting(m -> m.subject())
                .doesNotContain(managerA);
    }

    @Test
    void operatorMembersByRoleExcludeTheSameRoleInAClientOrganization() {
        String operatorTech = "op-tech-" + suffix;
        String clientTech = "client-tech-" + suffix;
        UUID operator =
                jdbc.sql("SELECT id FROM organization WHERE kind = 'OPERATOR'")
                        .query(UUID.class)
                        .single();
        account(operatorTech);
        jdbc.sql(
                        "INSERT INTO membership (subject, role, organization_id) VALUES (?, 'TECHNICIAN', ?)")
                .params(operatorTech, operator)
                .update();
        account(clientTech);
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "INSERT INTO membership (subject, role, organization_id) VALUES (?, 'TECHNICIAN', ?)")
                                .params(clientTech, clientA)
                                .update())
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);

        system(() -> {
            assertThat(memberships.findOperatorMembersByRole(Role.TECHNICIAN))
                    .extracting(m -> m.subject())
                    .contains(operatorTech);
            assertThat(memberships.findOperatorMembersByRole(Role.CLIENT_MANAGER))
                    .extracting(m -> m.subject())
                    .doesNotContain(managerA);
            assertThat(memberships.findByRole(Role.CLIENT_MANAGER))
                    .extracting(m -> m.subject())
                    .contains(managerA);
            return null;
        });
    }

    @Test
    void provisionAdminForClientMemberReturnsEmptyAndKeepsExistingMemberships() {
        assertThat(memberships.provisionAdmin(managerA)).isEmpty();
        assertThat(memberships.findBySubject(managerA))
                .extracting(m -> m.role())
                .containsExactly(Role.CLIENT_MANAGER);
    }
}
