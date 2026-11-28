package pt.ua.workwheels.organization.api;

/**
 * Application roles. ADMIN is technical platform administration and grants no business permissions
 * by itself.
 */
public enum Role {
    ADMIN,
    FLEET_MANAGER,
    CLIENT_MANAGER,
    EMPLOYEE,
    TECHNICIAN;

    public String authority() {
        return "ROLE_" + name();
    }
}
