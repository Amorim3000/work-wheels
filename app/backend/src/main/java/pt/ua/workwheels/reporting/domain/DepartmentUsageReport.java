package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The two sections of the view. An empty section means its sources could not be read: it has no
 * numbers, which is not the same as zeros (WW-24 FR-014).
 */
public record DepartmentUsageReport(
        Instant asOf,
        UsagePeriod period,
        Optional<List<CurrentDepartmentUsage>> current,
        Optional<List<HistoricalDepartmentUsage>> historical) {}
