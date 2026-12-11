package pt.ua.workwheels.organization.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A physical place of one client organization (WW-105). Pure domain. Occupancy is never stored: it
 * is the number of vehicles whose current hub is this one (D-05). The rule capacity is set by the
 * client manager in WW-23; WW-105 has no write path for it beyond the shared capacity check.
 */
public record Hub(
        UUID id,
        UUID organizationId,
        String name,
        String location,
        BigDecimal latitude,
        BigDecimal longitude,
        int physicalCapacity,
        Integer ruleCapacity,
        long version) {
    static final int MAX_NAME = 120;
    static final int MAX_LOCATION = 200;
    static final int MAX_DECIMALS = 6;
    private static final BigDecimal MAX_INT = BigDecimal.valueOf(Integer.MAX_VALUE);

    public int effectiveCapacity() {
        return CapacityRule.effective(physicalCapacity, ruleCapacity);
    }

    /**
     * Validates every field and reports all invalid ones together.
     *
     * @param organizationProblem why the organization is not acceptable (missing, unknown, not a
     *     client), or null; checking it needs the database, so the caller does it
     */
    public static Hub register(
            UUID organizationId,
            String organizationProblem,
            String rawName,
            String rawLocation,
            BigDecimal latitude,
            BigDecimal longitude,
            BigDecimal physicalCapacity) {
        List<FieldError> errors = new ArrayList<>();
        if (organizationProblem != null) {
            errors.add(new FieldError("organizationId", organizationProblem));
        }
        String name = text(rawName, "name", MAX_NAME, errors);
        String location = text(rawLocation, "location", MAX_LOCATION, errors);
        coordinate(latitude, "latitude", 90, errors);
        coordinate(longitude, "longitude", 180, errors);
        Integer capacity = capacity(physicalCapacity, errors);
        if (!errors.isEmpty()) {
            throw new HubValidationException(errors);
        }
        return new Hub(
                UUID.randomUUID(),
                organizationId,
                name,
                location,
                latitude,
                longitude,
                capacity,
                null,
                0L);
    }

    /** Validates a physical capacity change request; returns the new capacity. */
    public static int validCapacityChange(BigDecimal physicalCapacity, Long version) {
        List<FieldError> errors = new ArrayList<>();
        Integer capacity = capacity(physicalCapacity, errors);
        if (version == null) {
            errors.add(new FieldError("version", "is required"));
        }
        if (!errors.isEmpty()) {
            throw new HubValidationException(errors);
        }
        return capacity;
    }

    private static String text(String raw, String field, int max, List<FieldError> errors) {
        String value = raw == null ? "" : raw.strip();
        if (value.isEmpty()) {
            errors.add(new FieldError(field, "is required"));
        } else if (value.length() > max) {
            errors.add(new FieldError(field, "must be at most " + max + " characters"));
        }
        return value;
    }

    private static void coordinate(
            BigDecimal value, String field, int bound, List<FieldError> errors) {
        if (value == null) {
            errors.add(new FieldError(field, "is required"));
        } else if (value.abs().compareTo(BigDecimal.valueOf(bound)) > 0) {
            errors.add(new FieldError(field, "must be between -" + bound + " and " + bound));
        } else if (value.stripTrailingZeros().scale() > MAX_DECIMALS) {
            // Never rounded: numeric(…,6) would do it silently (test-design finding F-06).
            errors.add(
                    new FieldError(field, "must have at most " + MAX_DECIMALS + " decimal places"));
        }
    }

    private static Integer capacity(BigDecimal value, List<FieldError> errors) {
        if (value == null) {
            errors.add(new FieldError("physicalCapacity", "is required"));
            return null;
        }
        if (value.stripTrailingZeros().scale() > 0) {
            errors.add(new FieldError("physicalCapacity", "must be a whole number"));
            return null;
        }
        if (value.compareTo(BigDecimal.ONE) < 0 || value.compareTo(MAX_INT) > 0) {
            errors.add(
                    new FieldError(
                            "physicalCapacity", "must be between 1 and " + Integer.MAX_VALUE));
            return null;
        }
        return value.intValueExact();
    }
}
