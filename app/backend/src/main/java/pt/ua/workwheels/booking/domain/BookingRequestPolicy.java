package pt.ua.workwheels.booking.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Pure booking request parsing and temporal policy (BR3 and BR26). */
public final class BookingRequestPolicy {
    private static final Duration MAX_HORIZON = Duration.ofDays(30);
    private static final Duration MIN_FUTURE_LEAD = Duration.ofMinutes(5);

    public record FieldError(String field, String message) {}

    public record Request(boolean startsNow, Instant explicitStart, Duration duration) {
        public Instant effectiveStart(Instant now) {
            return startsNow ? now : explicitStart;
        }

        public boolean startsImmediatelyAt(Instant now) {
            return startsNow || explicitStart.equals(now);
        }
    }

    public static final class ValidationException extends RuntimeException {
        private final String code;
        private final List<FieldError> fields;

        private ValidationException(String code, String message, List<FieldError> fields) {
            super(message);
            this.code = code;
            this.fields = List.copyOf(fields);
        }

        public String code() {
            return code;
        }

        public List<FieldError> fields() {
            return fields;
        }
    }

    /** A change: each part is null when the request does not name it. */
    public record Change(Instant start, Duration duration) {}

    private BookingRequestPolicy() {}

    /**
     * Syntax of a change (WW-31), every field error together. {@code "now"} is not a change, a new
     * start lies strictly in the future and inside the horizon. The five-minute lead is applied by
     * the caller only when the start actually moves.
     */
    public static Change parseChange(String startRaw, BigDecimal durationMinutes, Instant now) {
        if (startRaw == null && durationMinutes == null) {
            throw new ValidationException(
                    "VALIDATION_FAILED",
                    "Validation failed",
                    List.of(
                            new FieldError("start", "start or durationMinutes is required"),
                            new FieldError(
                                    "durationMinutes", "start or durationMinutes is required")));
        }
        List<FieldError> errors = new ArrayList<>();
        Duration duration = null;
        if (durationMinutes != null) {
            if (durationMinutes.signum() <= 0
                    || durationMinutes.stripTrailingZeros().scale() > 0
                    || durationMinutes.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
                errors.add(
                        new FieldError("durationMinutes", "must be a whole number of at least 1"));
            } else {
                duration = Duration.ofMinutes(durationMinutes.intValueExact());
            }
        }
        Instant start = null;
        if (startRaw != null) {
            try {
                start = OffsetDateTime.parse(startRaw).toInstant().truncatedTo(ChronoUnit.MICROS);
                if (!start.isAfter(now)) {
                    errors.add(new FieldError("start", "must be in the future"));
                } else if (start.isAfter(now.plus(MAX_HORIZON))) {
                    errors.add(
                            new FieldError("start", "must not be more than 30 days in the future"));
                }
            } catch (DateTimeParseException e) {
                errors.add(new FieldError("start", "must be an ISO-8601 instant with offset"));
            }
        }
        if (!errors.isEmpty()) {
            throw new ValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        return new Change(start, duration);
    }

    /** Parses one request without applying mutable organization rules. */
    public static Request parse(String startRaw, Integer durationMinutes) {
        List<FieldError> errors = new ArrayList<>();
        if (durationMinutes == null || durationMinutes < 1) {
            errors.add(new FieldError("durationMinutes", "must be at least 1"));
        }

        boolean startsNow = false;
        Instant explicitStart = null;
        if (startRaw == null || startRaw.isBlank()) {
            errors.add(new FieldError("start", "must not be blank"));
        } else if ("now".equals(startRaw)) {
            startsNow = true;
        } else {
            try {
                explicitStart =
                        OffsetDateTime.parse(startRaw).toInstant().truncatedTo(ChronoUnit.MICROS);
            } catch (DateTimeParseException e) {
                errors.add(
                        new FieldError("start", "must be 'now' or ISO-8601 instant with offset"));
            }
        }
        if (!errors.isEmpty()) {
            throw new ValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        return new Request(startsNow, explicitStart, Duration.ofMinutes(durationMinutes));
    }

    /** Applies rules read under the department quota lock. */
    public static void validate(Request request, Duration maxDuration, Instant now) {
        if (request.duration().compareTo(maxDuration) > 0) {
            throw new ValidationException(
                    "MAX_DURATION",
                    "Duration exceeds organization maximum",
                    List.of(
                            new FieldError(
                                    "durationMinutes",
                                    "Exceeds maximum of " + maxDuration.toMinutes())));
        }

        validateStartNotPast(request, now);
        validateFutureLead(request, now);
    }

    /** Past starts without an idempotency key are rejected during request validation. */
    public static void validateStartNotPast(Request request, Instant now) {
        if (!request.startsNow() && request.explicitStart().isBefore(now)) {
            throw invalidStart("must not be in the past");
        }
    }

    /** A future reservation must start at least five minutes after the request reference time. */
    public static void validateFutureLead(Request request, Instant now) {
        if (!request.startsNow()
                && request.explicitStart().isAfter(now)
                && request.explicitStart().isBefore(now.plus(MIN_FUTURE_LEAD))) {
            throw invalidStart("must be at least 5 minutes in the future");
        }
    }

    /** Horizon is immutable syntax policy, checked before idempotency replay lookup. */
    public static void validateHorizon(Request request, Instant now) {
        if (!request.startsNow() && request.explicitStart().isAfter(now.plus(MAX_HORIZON))) {
            throw invalidStart("must not be more than 30 days in the future");
        }
    }

    private static ValidationException invalidStart(String message) {
        return new ValidationException(
                "VALIDATION_FAILED",
                "Validation failed",
                List.of(new FieldError("start", message)));
    }
}
