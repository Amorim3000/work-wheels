package pt.ua.workwheels.organization.api;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

/**
 * The single source of the Table 3.1 Organisation-scope defaults (FR-008, SC-003). Consumers
 * (WW-29, WW-30, WW-87, WW-118) read these instead of their own constants; {@code RuleDefaultsTest}
 * ties every value to the product baseline. Only the four AC2 rules are editable per organization
 * (through {@link UseRulesApi#rulesFor}); the others are not editable in WW-23 (Reviewer decision,
 * listed for PO confirmation, RQ-05/RQ-09). The hub margin in use is WW-105's per-organization
 * {@code organization.hub_margin}; this class only holds its default.
 */
public final class RuleDefaults {
    /** BR3. */
    public static final Duration MAX_DURATION = Duration.ofMinutes(120);

    /** BR4. */
    public static final int MIN_BATTERY_PERCENT = 20;

    /** BR22. */
    public static final Duration TURNAROUND = Duration.ofMinutes(10);

    /** BR21. */
    public static final Duration NO_SHOW = Duration.ofMinutes(15);

    /** BR12, simulated, held at trip start. */
    public static final long DEPOSIT_CENTS = 1000;

    public static final String DEPOSIT_CURRENCY = "EUR";

    /** BR26: maximum advance start. */
    public static final Duration BOOKING_HORIZON = Duration.ofDays(30);

    /** BR13. */
    public static final Duration OVERTIME_GRACE = Duration.ofMinutes(10);

    /** BR13: per started 15-minute block. */
    public static final long OVERTIME_RATE_CENTS_PER_15_MIN = 200;

    /** BR25: overdue when the delay reaches (F − 1) × the booked duration. */
    public static final int OVERDUE_FACTOR = 2;

    /** BR23 margin A, default only (the value in use is {@code organization.hub_margin}). */
    public static final BigDecimal HUB_MARGIN_DEFAULT = new BigDecimal("0.75");

    private RuleDefaults() {}

    /** The rules a client organization starts with (version 0). */
    public static UseRules rulesFor(UUID organizationId) {
        return new UseRules(
                organizationId,
                0,
                MAX_DURATION,
                MIN_BATTERY_PERCENT,
                TURNAROUND,
                NO_SHOW,
                DEPOSIT_CENTS,
                DEPOSIT_CURRENCY);
    }
}
