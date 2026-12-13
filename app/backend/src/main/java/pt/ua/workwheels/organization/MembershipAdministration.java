package pt.ua.workwheels.organization;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.domain.MembershipPolicy;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;

/**
 * The shared role-change service (XD-15, built by WW-22, used by WW-22 placement and by WW-86 role
 * administration and deactivation) and the member list of one organization.
 *
 * <p>Order of refusals (contracts/departments-api.md): member not in the organization (404, the
 * same for an unknown and a foreign subject, whatever the roles asked), then the policy (403), the
 * account state (409 ACCOUNT_DEACTIVATED), the department (404), then LAST_CLIENT_MANAGER before
 * LAST_ROLE, then ACTIVE_TRIP. Locks follow XD-17: account FOR UPDATE, the subject's membership
 * rows, then the organization FOR UPDATE for the last-Client-Manager guard. Nothing changes on a
 * refusal: the transaction rolls back.
 */
@Service
public class MembershipAdministration {
    /** One member of an organization: all the roles held there and one department (DEC-11). */
    public record Member(
            String subject,
            String name,
            String email,
            UUID departmentId,
            String departmentName,
            List<Role> roles,
            String status) {}

    private final JdbcClient jdbc;
    private final Departments departments;
    private final ObjectProvider<PersonBookingsPort> bookings;

    MembershipAdministration(
            JdbcClient jdbc, Departments departments, ObjectProvider<PersonBookingsPort> bookings) {
        this.jdbc = jdbc;
        this.departments = departments;
        this.bookings = bookings;
    }

    /**
     * Declarative placement or role change of {@code subject} in {@code organizationId}. {@code
     * departmentId} null keeps the current department (WW-86 role administration never moves
     * people). {@code requestedRoles} is the target set within the actor's authority.
     */
    @Transactional
    public Member apply(
            String actor,
            Set<Role> actorRoles,
            UUID organizationId,
            String subject,
            UUID departmentId,
            Set<Role> requestedRoles) {
        // Never lock an account of another organization: a foreign or unknown subject is refused
        // before any lock (same 404 either way). The lock order stays account -> membership.
        if (!isMemberOf(organizationId, subject)) {
            throw new MembershipRefusal(Code.MEMBER_NOT_FOUND, "Member not found");
        }
        Optional<LockedAccount> account = lockAccount(subject);
        Map<Role, UUID> held = lockMemberships(organizationId, subject);
        if (account.isEmpty() || held.isEmpty()) {
            throw new MembershipRefusal(Code.MEMBER_NOT_FOUND, "Member not found");
        }
        Set<Role> requested =
                requestedRoles.isEmpty()
                        ? EnumSet.noneOf(Role.class)
                        : EnumSet.copyOf(requestedRoles);
        Set<Role> manageable = MembershipPolicy.manageableBy(actorRoles);
        Set<Role> changed = EnumSet.copyOf(requested);
        held.keySet().stream().filter(manageable::contains).forEach(changed::add);
        // ADMIN is a platform assignment (ADR 0014): an account holding it is never changed through
        // the product, whatever the role asked. holds_admin is read from the account, because the
        // ADMIN row has no organization and a client scope cannot see it (V17).
        if (account.get().holdsAdmin()
                || !manageable.containsAll(requested)
                || !MembershipPolicy.mayChange(actorRoles, actor, subject, changed)
                || !fitsOrganization(organizationId, requested)) {
            throw new MembershipRefusal(
                    Code.TARGET_NOT_ALLOWED, "This change is outside the caller's authority");
        }
        if ("DEACTIVATED".equals(account.get().status())) {
            throw new MembershipRefusal(Code.ACCOUNT_DEACTIVATED, "The account is deactivated");
        }
        UUID department =
                departmentId != null ? departmentId : currentDepartment(organizationId, held);
        if (departmentId != null && departments.findIn(organizationId, departmentId).isEmpty()) {
            throw new MembershipRefusal(Code.DEPARTMENT_NOT_FOUND, "Department not found");
        }
        Set<Role> result = MembershipPolicy.resultingRoles(actorRoles, held.keySet(), requested);
        Set<Role> removed = EnumSet.noneOf(Role.class);
        held.keySet().stream().filter(r -> !result.contains(r)).forEach(removed::add);
        if (removed.contains(Role.CLIENT_MANAGER)) {
            requireAnotherActiveClientManager(organizationId, subject);
        }
        if (result.isEmpty()) {
            // Q14 (Pending PO approval), provisional: losing the only role would remove the person
            // from the organization; deactivation (WW-86) is the way to do that.
            throw new MembershipRefusal(Code.LAST_ROLE, "The person would hold no role");
        }
        // Write membership rows BEFORE employeeRemoved(subject): INSERT/UPDATE membership takes an
        // implicit PostgreSQL FK FOR KEY SHARE on department(id), so running it after
        // employeeRemoved (which locks booking -> vehicle) would invert the global lock order
        // (department -> booking -> vehicle) and deadlock with concurrent bookings. If
        // employeeRemoved throws ACTIVE_TRIP, @Transactional rolls back all membership writes.
        for (Role role : removed) {
            jdbc.sql(
                            "DELETE FROM membership WHERE subject = ? AND role = ? AND organization_id = ?")
                    .params(subject, role.name(), organizationId)
                    .update();
        }
        for (Role role : result) {
            if (held.containsKey(role)) {
                continue;
            }
            // No ON CONFLICT: the account row is locked, so the only way this row can already
            // exist is in another organization, which the composite key of V17 refuses. A
            // conflict must fail the change, never report it as done (DEC-12, AC4).
            jdbc.sql(
                            "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, ?, ?, ?)")
                    .params(subject, role.name(), organizationId, department)
                    .update();
        }
        // DEC-11: every row of the person in the organization carries the same department. A move
        // writes membership rows only: bookings keep the department stored at acceptance (BR19).
        jdbc.sql(
                        "UPDATE membership SET department_id = ? WHERE subject = ? AND organization_id = ?")
                .params(department, subject, organizationId)
                .update();
        if (removed.contains(Role.EMPLOYEE)) {
            employeeRemoved(subject);
        }
        return find(organizationId, subject).orElseThrow();
    }

    /**
     * DEC-08 (Pending PO approval): an organization that has an active Client Manager never loses
     * its last one. Locks the organization row FOR UPDATE (after the account, XD-17), which
     * serializes two concurrent removals of the last two. Also called by WW-86 deactivation.
     */
    @Transactional
    public void requireAnotherActiveClientManager(UUID organizationId, String leaving) {
        boolean locked =
                jdbc.sql("SELECT id FROM organization WHERE id = ? FOR UPDATE")
                        .param(organizationId)
                        .query(UUID.class)
                        .optional()
                        .isPresent();
        if (!locked) {
            // Fail closed: without this lock two removals could each count the other.
            throw new IllegalStateException(
                    "The organization is not visible in the caller's scope");
        }
        long others =
                jdbc.sql(
                                """
                                SELECT count(*) FROM membership m JOIN account a ON a.subject = m.subject
                                WHERE m.organization_id = ? AND m.role = 'CLIENT_MANAGER' AND a.status = 'ACTIVE' AND m.subject <> ?\
                                """)
                        .params(organizationId, leaving)
                        .query(Long.class)
                        .single();
        if (others == 0) {
            throw new MembershipRefusal(
                    Code.LAST_CLIENT_MANAGER,
                    "The organization would have no active client manager");
        }
    }

    @Transactional(readOnly = true)
    public List<Member> list(UUID organizationId) {
        return members(organizationId, null);
    }

    @Transactional(readOnly = true)
    public Optional<Member> find(UUID organizationId, String subject) {
        return members(organizationId, subject).stream().findFirst();
    }

    /**
     * DEC-10 (Pending PO approval, XD-15c): a trip in progress refuses the removal; otherwise the
     * bookings not yet started are cancelled in this transaction. Without a booking module no
     * booking or trip can exist, and nothing is called (see {@link PersonBookingsPort}).
     */
    private void employeeRemoved(String subject) {
        PersonBookingsPort port = bookings.getIfAvailable();
        if (port == null) {
            return;
        }
        if (port.hasActiveTrip(subject)) {
            throw new MembershipRefusal(Code.ACTIVE_TRIP, "The person has a trip in progress");
        }
        port.cancelBookingsWithoutTrip(subject);
    }

    private boolean isMemberOf(UUID organizationId, String subject) {
        return jdbc.sql("SELECT count(*) FROM membership WHERE subject = ? AND organization_id = ?")
                        .params(subject, organizationId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    private record LockedAccount(String status, boolean holdsAdmin) {}

    private Optional<LockedAccount> lockAccount(String subject) {
        return jdbc.sql("SELECT status, holds_admin FROM account WHERE subject = ? FOR UPDATE")
                .param(subject)
                .query((rs, n) -> new LockedAccount(rs.getString(1), rs.getBoolean(2)))
                .optional();
    }

    /**
     * Operator roles belong to the operator organization, client roles to a client organization
     * (V17 enforces the same in the database). A role change never moves an account (FR-022).
     */
    private boolean fitsOrganization(UUID organizationId, Set<Role> roles) {
        boolean operator =
                jdbc.sql("SELECT kind = 'OPERATOR' FROM organization WHERE id = ?")
                        .param(organizationId)
                        .query(Boolean.class)
                        .optional()
                        .orElseThrow(() ->
                                new MembershipRefusal(Code.MEMBER_NOT_FOUND, "Member not found"));
        return roles.stream()
                .allMatch(r ->
                        r != Role.ADMIN
                                && (r == Role.FLEET_MANAGER || r == Role.TECHNICIAN) == operator);
    }

    private Map<Role, UUID> lockMemberships(UUID organizationId, String subject) {
        Map<Role, UUID> held = new LinkedHashMap<>();
        jdbc.sql(
                        "SELECT role, department_id FROM membership WHERE subject = ? AND organization_id = ? ORDER BY role FOR UPDATE")
                .params(subject, organizationId)
                .query((rs, n) -> {
                    held.put(Role.valueOf(rs.getString(1)), rs.getObject(2, UUID.class));
                    return null;
                })
                .list();
        return held;
    }

    /** The EMPLOYEE row's department first, then any other, then the organization's default. */
    private UUID currentDepartment(UUID organizationId, Map<Role, UUID> held) {
        UUID employee = held.get(Role.EMPLOYEE);
        if (employee != null) {
            return employee;
        }
        return held.values().stream()
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElseGet(() ->
                        jdbc.sql(
                                        "SELECT id FROM department WHERE organization_id = ? AND is_default")
                                .param(organizationId)
                                .query(UUID.class)
                                .optional()
                                .orElse(null));
    }

    private List<Member> members(UUID organizationId, String onlySubject) {
        List<Member> result = new ArrayList<>();
        jdbc.sql(
                        """
                        SELECT p.*, d.name AS department_name FROM (
                        SELECT m.subject, a.display_name, a.email, a.status,
                               (array_agg(m.department_id ORDER BY (m.role = 'EMPLOYEE') DESC, m.role))[1] AS department_id,
                               array_agg(m.role ORDER BY m.role) AS roles
                        FROM membership m JOIN account a ON a.subject = m.subject
                        WHERE m.organization_id = :org AND (CAST(:only AS varchar) IS NULL OR m.subject = :only)
                        GROUP BY m.subject, a.display_name, a.email, a.status
                        ) p LEFT JOIN department d ON d.id = p.department_id AND d.organization_id = :org
                        ORDER BY lower(coalesce(p.display_name, p.email, p.subject)), p.subject\
                        """)
                .param("org", organizationId)
                .param("only", onlySubject, java.sql.Types.VARCHAR)
                .query((rs, n) -> {
                    UUID department = rs.getObject("department_id", UUID.class);
                    List<Role> roles = new ArrayList<>();
                    for (Object r : (Object[]) rs.getArray("roles").getArray()) {
                        roles.add(Role.valueOf(r.toString()));
                    }
                    result.add(
                            new Member(
                                    rs.getString("subject"),
                                    rs.getString("display_name"),
                                    rs.getString("email"),
                                    department,
                                    rs.getString("department_name"),
                                    List.copyOf(roles),
                                    rs.getString("status")));
                    return null;
                })
                .list();
        return result;
    }
}
