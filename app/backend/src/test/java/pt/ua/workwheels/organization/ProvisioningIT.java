package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pt.ua.workwheels.organization.InvitationService.Command;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.web.Conflict;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** Who may invite whom, tenant scoping and single-use binding, against real PostgreSQL. Authentik and SMTP are doubles. */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class ProvisioningIT {
    @Autowired private InvitationService invitations;
    @Autowired private MembershipService memberships;
    @Autowired private Organizations organizations;
    @Autowired private JdbcClient jdbc;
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
        suffix = UUID.randomUUID().toString().substring(0, 8);
        given(authentik.userExists(anyString())).willReturn(false);
        given(authentik.createInvitation(anyString(), any(), any())).willAnswer(i -> UUID.randomUUID());
        var a = organizations.createClient("Client A " + suffix);
        var b = organizations.createClient("Client B " + suffix);
        clientA = a.id();
        clientB = b.id();
        departmentA = a.defaultDepartmentId();
        admin = "admin-" + suffix;
        fleet = "fleet-" + suffix;
        managerA = "manager-a-" + suffix;
        jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')").param(admin).update();
        jdbc.sql("INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, 'CLIENT_MANAGER', ?, ?)")
                .params(managerA, clientA, departmentA).update();
    }

    private Command cmd(Role role, UUID org, UUID dept) {
        return new Command("new-" + UUID.randomUUID() + "@example.test", "New Person", role, org, dept);
    }

    @Test
    void adminProvisionsFleetAndClientManagersButNoOtherRole() {
        assertThat(invitations.invite(admin, Set.of(Role.ADMIN), cmd(Role.FLEET_MANAGER, null, null)).role()).isEqualTo(Role.FLEET_MANAGER);
        assertThat(invitations.invite(admin, Set.of(Role.ADMIN), cmd(Role.CLIENT_MANAGER, clientA, null)).role()).isEqualTo(Role.CLIENT_MANAGER);
        for (Role role : new Role[] {Role.EMPLOYEE, Role.TECHNICIAN, Role.ADMIN}) {
            assertThatThrownBy(() -> invitations.invite(admin, Set.of(Role.ADMIN), cmd(role, clientA, null)))
                    .as("admin inviting %s", role).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void fleetManagerInvitesClientManagersAndTechniciansOnly() {
        invitations.invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(Role.CLIENT_MANAGER, clientA, null));
        invitations.invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(Role.TECHNICIAN, null, null));
        for (Role role : new Role[] {Role.FLEET_MANAGER, Role.ADMIN, Role.EMPLOYEE}) {
            assertThatThrownBy(() -> invitations.invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(role, clientA, null)))
                    .as("fleet manager inviting %s", role).isInstanceOf(AccessDeniedException.class);
        }
        assertThatThrownBy(() -> invitations.invite(fleet, Set.of(Role.FLEET_MANAGER), cmd(Role.CLIENT_MANAGER, UUID.randomUUID(), null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void clientManagerInvitesEmployeesOfTheirOwnOrganizationOnly() {
        invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(Role.EMPLOYEE, null, null));
        assertThatThrownBy(() -> invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(Role.EMPLOYEE, clientB, null)))
                .isInstanceOf(AccessDeniedException.class);
        UUID foreignDepartment = organizations.find(clientB).orElseThrow().defaultDepartmentId();
        assertThatThrownBy(() -> invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(Role.EMPLOYEE, null, foreignDepartment)))
                .isInstanceOf(AccessDeniedException.class);
        for (Role role : new Role[] {Role.CLIENT_MANAGER, Role.TECHNICIAN, Role.FLEET_MANAGER, Role.ADMIN}) {
            assertThatThrownBy(() -> invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(role, clientA, null)))
                    .as("client manager inviting %s", role).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void duplicateIdentityOrPendingInvitationIsAConflict() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), command);
        assertThatThrownBy(() -> invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), command)).isInstanceOf(Conflict.class);
        given(authentik.userExists(anyString())).willReturn(true);
        assertThatThrownBy(() -> invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), cmd(Role.EMPLOYEE, null, null)))
                .isInstanceOf(Conflict.class);
    }

    @Test
    void invitationBindsOnceWithTheStoredRoleAndOrganization() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID id = invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        String sub = "sub-" + suffix;

        // A token claiming a different role or email cannot consume the invitation.
        assertThat(invitations.bind(sub, id.toString(), "CLIENT_MANAGER", command.email())).isEmpty();
        assertThat(invitations.bind(sub, id.toString(), "EMPLOYEE", "other@example.test")).isEmpty();
        assertThat(invitations.bind(sub, "not-a-uuid", "EMPLOYEE", command.email())).isEmpty();

        var membership = invitations.bind(sub, id.toString(), "EMPLOYEE", command.email()).orElseThrow();
        assertThat(membership.organizationId()).isEqualTo(clientA);
        assertThat(memberships.findBySubject(sub)).hasSize(1);
        // Reuse by the same or another identity fails.
        assertThat(invitations.bind("other-" + suffix, id.toString(), "EMPLOYEE", command.email())).isEmpty();
        assertThat(memberships.findBySubject("other-" + suffix)).isEmpty();
    }

    @Test
    void expiredInvitationCannotBeUsed() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID id = invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        jdbc.sql("UPDATE invitation SET expires_at = ? WHERE id = ?").params(java.sql.Timestamp.from(Instant.now().minusSeconds(5)), id).update();
        assertThat(invitations.bind("late-" + suffix, id.toString(), "EMPLOYEE", command.email())).isEmpty();
    }

    @Test
    void anExpiredPendingInvitationIsReplacedAndTheOldOneCanNeverBeUsed() {
        Command command = cmd(Role.EMPLOYEE, null, null);
        UUID old = invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();
        jdbc.sql("UPDATE invitation SET expires_at = ? WHERE id = ?").params(java.sql.Timestamp.from(Instant.now().minusSeconds(5)), old).update();

        UUID renewed = invitations.invite(managerA, Set.of(Role.CLIENT_MANAGER), command).id();

        assertThat(renewed).isNotEqualTo(old);
        assertThat(jdbc.sql("SELECT status FROM invitation WHERE id = ?").param(old).query(String.class).single()).isEqualTo("REVOKED");
        assertThat(invitations.bind("sub-old-" + suffix, old.toString(), "EMPLOYEE", command.email())).isEmpty();
        assertThat(invitations.bind("sub-new-" + suffix, renewed.toString(), "EMPLOYEE", command.email())).isPresent();
    }

    @Test
    void theOperatorOrganizationExistsWithoutAnySeed() {
        assertThat(organizations.operatorOrganization()).isNotNull();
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
        assertThatThrownBy(() -> memberships.requireMembership(managerA, clientB)).isInstanceOf(AccessDeniedException.class);
        assertThat(memberships.requireMembership(managerA, clientA).organizationName()).startsWith("Client A");
        assertThatThrownBy(() -> memberships.requireMembership(admin, clientA)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anIdentityHoldsSeveralExplicitlyAssignedRolesAndAdminDoesNotReplaceTheOthers() {
        String sub = "dual-" + suffix;
        UUID operator = organizations.operatorOrganization();
        jdbc.sql("INSERT INTO membership (subject, role, organization_id) VALUES (?, 'FLEET_MANAGER', ?)").params(sub, operator).update();
        assertThat(memberships.findBySubject(sub)).extracting(m -> m.role()).containsExactly(Role.FLEET_MANAGER);

        memberships.provisionAdmin(sub);

        assertThat(memberships.findBySubject(sub)).extracting(m -> m.role()).containsExactlyInAnyOrder(Role.FLEET_MANAGER, Role.ADMIN);
        assertThat(memberships.findBySubjectAndRole(sub, Role.FLEET_MANAGER).orElseThrow().organizationId()).isEqualTo(operator);
        assertThat(memberships.requireMembership(sub, operator).role()).isEqualTo(Role.FLEET_MANAGER);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')").param(sub).update())
                .as("the same role cannot be held twice").isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }
}
