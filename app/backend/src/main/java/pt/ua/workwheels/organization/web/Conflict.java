package pt.ua.workwheels.organization.web;

/**
 * A request that is valid but clashes with existing state; rendered as HTTP 409 with a machine
 * code.
 */
public class Conflict extends RuntimeException {
    public Conflict(String code) {
        super(code);
    }
}
