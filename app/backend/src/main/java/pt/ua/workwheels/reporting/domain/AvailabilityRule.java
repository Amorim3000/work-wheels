package pt.ua.workwheels.reporting.domain;

/**
 * Which active time counts as "available" (WW-90 Q-01, open with the Product Owner). LITERAL is ADR
 * 0013's wording and the spec's current text; SERVICEABLE counts every active state except
 * MAINTENANCE.
 */
public enum AvailabilityRule {
    LITERAL,
    SERVICEABLE;

    boolean counts(String state) {
        return switch (this) {
            case LITERAL -> "AVAILABLE".equals(state);
            case SERVICEABLE -> !"MAINTENANCE".equals(state) && !"RETIRED".equals(state);
        };
    }
}
