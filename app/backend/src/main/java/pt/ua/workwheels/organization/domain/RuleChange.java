package pt.ua.workwheels.organization.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A change of the four client-editable rules (Jira AC2), all or nothing (FR-009). Only the
 * technical domain of FR-007 is enforced (Engineering recommendation): whole minutes, maximum
 * duration ≥ 1, turnaround ≥ 0, no-show ≥ 1, minimum battery 0..100. The product limits a client
 * may choose are pending with the PO (XD-21, RQ-01..RQ-04) and are not invented here.
 */
public final class RuleChange {
    private RuleChange() {}

    public record Values(
            int maxDurationMinutes,
            int minBatteryPercent,
            int turnaroundMinutes,
            int noShowMinutes) {}

    public static Values of(
            BigDecimal maxDurationMinutes,
            BigDecimal minBatteryPercent,
            BigDecimal turnaroundMinutes,
            BigDecimal noShowMinutes) {
        List<FieldError> errors = new ArrayList<>();
        Integer max =
                check(
                        errors,
                        "maxDurationMinutes",
                        maxDurationMinutes,
                        1,
                        Integer.MAX_VALUE,
                        "must be a whole number of minutes, at least 1");
        Integer battery =
                check(
                        errors,
                        "minBatteryPercent",
                        minBatteryPercent,
                        0,
                        100,
                        "must be a whole percentage from 0 to 100");
        Integer turnaround =
                check(
                        errors,
                        "turnaroundMinutes",
                        turnaroundMinutes,
                        0,
                        Integer.MAX_VALUE,
                        "must be a whole number of minutes, at least 0");
        Integer noShow =
                check(
                        errors,
                        "noShowMinutes",
                        noShowMinutes,
                        1,
                        Integer.MAX_VALUE,
                        "must be a whole number of minutes, at least 1");
        if (!errors.isEmpty()) {
            throw new UseRulesValidationException(errors);
        }
        return new Values(max, battery, turnaround, noShow);
    }

    private static Integer check(
            List<FieldError> errors,
            String field,
            BigDecimal value,
            int min,
            int max,
            String message) {
        Optional<Integer> whole = WholeNumbers.of(value).filter(v -> v >= min && v <= max);
        if (whole.isEmpty()) {
            errors.add(new FieldError(field, message));
            return null;
        }
        return whole.get();
    }
}
