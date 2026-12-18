package pt.ua.workwheels.reporting.adapter.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import pt.ua.workwheels.reporting.domain.CurrentDepartmentUsage;
import pt.ua.workwheels.reporting.domain.DepartmentUsageReport;
import pt.ua.workwheels.reporting.domain.HistoricalDepartmentUsage;
import pt.ua.workwheels.reporting.domain.QuotaState;
import pt.ua.workwheels.reporting.domain.UsagePeriod;

/** Contract department-usage-api: an unavailable section is {@code {"available": false}}. */
record DepartmentUsageResponse(Instant asOf, Current current, Historical historical) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Current(boolean available, List<Row> departments) {}

    record Row(
            UUID departmentId,
            String name,
            int usage,
            int effectiveQuota,
            int configuredQuota,
            BigDecimal percentage,
            QuotaState state) {
        static Row of(CurrentDepartmentUsage usage) {
            return new Row(
                    usage.departmentId(),
                    usage.departmentName(),
                    usage.usage(),
                    usage.effectiveQuota(),
                    usage.configuredQuota(),
                    usage.percentage(),
                    usage.state());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Historical(boolean available, Period period, List<HistoricalRow> departments) {}

    record Period(
            LocalDate from, LocalDate to, String zone, Instant fromInstant, Instant toInstant) {
        static Period of(UsagePeriod period) {
            return new Period(
                    period.from(),
                    period.to(),
                    UsagePeriod.ZONE.getId(),
                    period.fromInstant(),
                    period.toInstant());
        }
    }

    record HistoricalRow(UUID departmentId, String name, long vehicleSeconds, int completedTrips) {
        static HistoricalRow of(HistoricalDepartmentUsage usage) {
            return new HistoricalRow(
                    usage.departmentId(),
                    usage.departmentName(),
                    usage.vehicleSeconds(),
                    usage.completedTrips());
        }
    }

    static DepartmentUsageResponse of(DepartmentUsageReport report) {
        return new DepartmentUsageResponse(
                report.asOf(),
                report.current()
                        .map(rows -> new Current(true, rows.stream().map(Row::of).toList()))
                        .orElse(new Current(false, null)),
                report.historical()
                        .map(rows ->
                                new Historical(
                                        true,
                                        Period.of(report.period()),
                                        rows.stream().map(HistoricalRow::of).toList()))
                        .orElse(new Historical(false, null, null)));
    }
}
