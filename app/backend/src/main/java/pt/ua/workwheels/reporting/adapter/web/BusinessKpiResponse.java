package pt.ua.workwheels.reporting.adapter.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import pt.ua.workwheels.reporting.application.BusinessKpiQuery;
import pt.ua.workwheels.reporting.domain.BusinessKpis;

/** WW-90 FR-002: each KPI with its inputs, so a reader can check the formula. */
record BusinessKpiResponse(
        Instant asOf,
        Period period,
        Kpi utilization,
        Availability availability,
        Kpi usesPerVehicleDay,
        Kpi meanTimeToRepair) {

    record Period(LocalDate from, LocalDate to, Instant fromInstant, Instant toInstant) {}

    record Kpi(
            boolean available,
            BigDecimal value,
            String unit,
            BigDecimal numerator,
            BigDecimal denominator,
            String inputUnit,
            String reason,
            Instant tripsRecordedSince) {
        static Kpi of(BusinessKpis.Kpi k) {
            return new Kpi(
                    k.available(),
                    k.value(),
                    k.unit(),
                    k.numerator(),
                    k.denominator(),
                    k.inputUnit(),
                    k.reason() == null ? null : k.reason().name(),
                    k.tripsRecordedSince());
        }
    }

    /**
     * {@code target} null means "target unavailable" (Q-03); {@code targetMet} is then null too.
     */
    record Availability(
            boolean available,
            BigDecimal value,
            String unit,
            BigDecimal numerator,
            BigDecimal denominator,
            String inputUnit,
            String reason,
            String rule,
            BigDecimal target,
            String targetReason,
            Boolean targetMet) {}

    static BusinessKpiResponse of(BusinessKpiQuery.Report report) {
        BusinessKpis k = report.kpis();
        Kpi a = Kpi.of(k.availability().kpi());
        BigDecimal target = k.availability().target();
        return new BusinessKpiResponse(
                report.asOf(),
                new Period(
                        report.period().from(),
                        report.period().to(),
                        report.period().fromInstant(),
                        report.period().toInstant()),
                Kpi.of(k.utilization()),
                new Availability(
                        a.available(),
                        a.value(),
                        a.unit(),
                        a.numerator(),
                        a.denominator(),
                        a.inputUnit(),
                        a.reason(),
                        k.availability().rule().name(),
                        target,
                        target == null ? "TARGET_NOT_CONFIGURED" : null,
                        k.availability().targetMet()),
                Kpi.of(k.usesPerVehicleDay()),
                Kpi.of(k.meanTimeToRepair()));
    }
}
