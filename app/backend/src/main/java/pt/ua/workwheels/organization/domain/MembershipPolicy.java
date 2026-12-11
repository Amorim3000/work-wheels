package pt.ua.workwheels.organization.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import pt.ua.workwheels.organization.api.Role;

/**
 * The one actor x role matrix shared by invitations, WW-22 placement and WW-86 role administration
 * (XD-15d, DEC-07, WW86-D02). Pure: no Spring, no database. ADMIN -> FLEET_MANAGER, CLIENT_MANAGER;
 * FLEET_MANAGER -> CLIENT_MANAGER, TECHNICIAN; CLIENT_MANAGER -> EMPLOYEE (in his own organization,
 * checked by the caller). Nobody assigns ADMIN through the product, nobody changes his own roles,
 * and no role implies another: several roles give the union of their rows.
 */
public final class MembershipPolicy {
    private static final Map<Role, Set<Role>> ROWS =
            Map.of(
                    Role.ADMIN, EnumSet.of(Role.FLEET_MANAGER, Role.CLIENT_MANAGER),
                    Role.FLEET_MANAGER, EnumSet.of(Role.CLIENT_MANAGER, Role.TECHNICIAN),
                    Role.CLIENT_MANAGER, EnumSet.of(Role.EMPLOYEE));

    private MembershipPolicy() {}

    /** The roles an actor holding these roles may set or remove on another person. */
    public static Set<Role> manageableBy(Set<Role> actorRoles) {
        Set<Role> result = EnumSet.noneOf(Role.class);
        actorRoles.forEach(r -> result.addAll(ROWS.getOrDefault(r, Set.of())));
        return result;
    }

    public static boolean mayManage(Set<Role> actorRoles, Role role) {
        return role != Role.ADMIN && manageableBy(actorRoles).contains(role);
    }

    /**
     * Whether the actor may change (set or remove) the given roles of the target. Never on his own
     * subject, whatever the roles.
     */
    public static boolean mayChange(
            Set<Role> actorRoles, String actorSubject, String targetSubject, Set<Role> changed) {
        if (Objects.equals(actorSubject, targetSubject)) {
            return false;
        }
        return changed.stream().allMatch(r -> mayManage(actorRoles, r));
    }

    /**
     * Declarative change (DEC-07): roles outside the actor's authority stay as held; within it the
     * result is exactly the requested set, which the caller checked with {@link #mayChange}.
     */
    public static Set<Role> resultingRoles(
            Set<Role> actorRoles, Set<Role> held, Set<Role> requestedWithinAuthority) {
        Set<Role> manageable = manageableBy(actorRoles);
        Set<Role> result = EnumSet.noneOf(Role.class);
        held.stream().filter(r -> !manageable.contains(r)).forEach(result::add);
        result.addAll(requestedWithinAuthority);
        return result;
    }
}
