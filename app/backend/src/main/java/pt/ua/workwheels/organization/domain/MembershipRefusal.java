package pt.ua.workwheels.organization.domain;

/**
 * A refused department or membership operation, with its stable code (contracts/departments-api.md;
 * the shared role-operation codes are defined there once for WW-22 and WW-86). Nothing was changed.
 */
public final class MembershipRefusal extends RuntimeException {
    public enum Code {
        VALIDATION_FAILED,
        MEMBER_NOT_FOUND,
        DEPARTMENT_NOT_FOUND,
        TARGET_NOT_ALLOWED,
        ACCOUNT_DEACTIVATED,
        LAST_CLIENT_MANAGER,
        LAST_ROLE,
        ACTIVE_TRIP,
        DEPARTMENT_EXISTS
    }

    private final Code code;
    private final String field;

    public MembershipRefusal(Code code, String message) {
        this(code, message, null);
    }

    /** A validation failure naming the request field at fault (422 {@code fields}). */
    public MembershipRefusal(Code code, String message, String field) {
        super(message);
        this.code = code;
        this.field = field;
    }

    public Code code() {
        return code;
    }

    /** The request field at fault, or null. */
    public String field() {
        return field;
    }
}
