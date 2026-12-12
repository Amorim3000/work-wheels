package pt.ua.workwheels.organization.api;

/**
 * The department does not exist or is outside the caller's tenant scope; the two are
 * indistinguishable on purpose (BR17, XD-14). Carries no data about the department.
 */
public class DepartmentNotFoundException extends RuntimeException {
    public DepartmentNotFoundException() {
        super("Department not found");
    }
}
