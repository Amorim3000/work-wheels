package pt.ua.workwheels.organization.domain;

/**
 * The organization has no rules visible to the caller: unknown, not a client organization, or
 * outside the caller's tenant (indistinguishable on purpose, BR17, XD-14).
 */
public class UseRulesNotFoundException extends RuntimeException {
    public UseRulesNotFoundException() {
        super("Organization not found");
    }
}
