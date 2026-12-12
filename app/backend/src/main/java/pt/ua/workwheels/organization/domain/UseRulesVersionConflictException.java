package pt.ua.workwheels.organization.domain;

/** FR-009: a rules change based on a stale version (409 {@code USE_RULES_VERSION_CONFLICT}). */
public class UseRulesVersionConflictException extends RuntimeException {
    public UseRulesVersionConflictException() {
        super("The rules were changed by someone else; reload and try again");
    }
}
