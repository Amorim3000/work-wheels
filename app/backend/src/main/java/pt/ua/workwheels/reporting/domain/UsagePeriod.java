package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/**
 * Europe/Lisbon calendar dates, {@code to} exclusive, at most one year (WW-24 FR-010; zone and
 * default pending PO-24-3). DST days are 23 or 25 hours long.
 */
public record UsagePeriod(LocalDate from, LocalDate to) {
    public static final ZoneId ZONE = ZoneId.of("Europe/Lisbon");

    /** Both dates or neither; neither means the last full calendar month. */
    public static UsagePeriod of(String from, String to, Instant now) {
        return of(from, to, now, 0);
    }

    /**
     * As {@link #of(String, String, Instant)}, but at most {@code maxDays} days long when it is
     * positive (WW-90 Q-04: 366 days, whatever the year).
     */
    public static UsagePeriod of(String from, String to, Instant now, int maxDays) {
        LocalDate today = LocalDate.ofInstant(now, ZONE);
        boolean noFrom = from == null || from.isBlank();
        boolean noTo = to == null || to.isBlank();
        if (noFrom && noTo) {
            LocalDate thisMonth = today.withDayOfMonth(1);
            return new UsagePeriod(thisMonth.minusMonths(1), thisMonth);
        }
        LocalDate start = date("from", from);
        LocalDate end = date("to", to);
        if (!start.isBefore(end)) {
            throw new DashboardValidationException("to", "must be after from");
        }
        if (maxDays > 0 && end.isAfter(start.plusDays(maxDays))) {
            throw new DashboardValidationException(
                    "to", "must be at most " + maxDays + " days after from");
        }
        if (maxDays <= 0 && end.isAfter(start.plusYears(1))) {
            throw new DashboardValidationException("to", "must be at most one year after from");
        }
        if (start.isAfter(today)) {
            throw new DashboardValidationException("from", "must not be in the future");
        }
        return new UsagePeriod(start, end);
    }

    public Instant fromInstant() {
        return from.atStartOfDay(ZONE).toInstant();
    }

    public Instant toInstant() {
        return to.atStartOfDay(ZONE).toInstant();
    }

    private static LocalDate date(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new DashboardValidationException(field, "is required with the other date");
        }
        try {
            LocalDate date = LocalDate.parse(value.strip());
            // Keeps the arithmetic and the database away from absurd years.
            if (date.getYear() < 2000 || date.getYear() > 2999) {
                throw new DashboardValidationException(field, "must be a date as YYYY-MM-DD");
            }
            return date;
        } catch (DateTimeParseException e) {
            throw new DashboardValidationException(field, "must be a date as YYYY-MM-DD");
        }
    }
}
