package pt.ua.workwheels.reporting.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * WW-90: the four business KPIs of one organization over a period. Pure arithmetic over what the
 * application read; every KPI is either a value with the numerator and denominator that produced
 * it, or unavailable with a reason (AC5: never 0 for missing data).
 */
public record BusinessKpis(
        Kpi utilization, Availability availability, Kpi usesPerVehicleDay, Kpi meanTimeToRepair) {

    /** Why a KPI has no value. */
    public enum Reason {
        NO_ACTIVE_TIME,
        NO_RESOLVED_REPAIR,
        SOURCE_UNAVAILABLE,
        /** The period starts before trips were recorded, or that moment is not configured. */
        TRIPS_NOT_RECORDED
    }

    /**
     * @param value null when unavailable
     * @param numerator, denominator the inputs, in {@code inputUnit}; null when unavailable
     * @param tripsRecordedSince for {@link Reason#TRIPS_NOT_RECORDED}: the configured moment, or
     *     null
     */
    public record Kpi(
            boolean available,
            BigDecimal value,
            String unit,
            BigDecimal numerator,
            BigDecimal denominator,
            String inputUnit,
            Reason reason,
            Instant tripsRecordedSince) {

        static Kpi of(
                BigDecimal value,
                String unit,
                BigDecimal numerator,
                BigDecimal denominator,
                String inputUnit) {
            return new Kpi(true, value, unit, numerator, denominator, inputUnit, null, null);
        }

        static Kpi unavailable(String unit, Reason reason, Instant since) {
            return new Kpi(false, null, unit, null, null, null, reason, since);
        }
    }

    /** Availability and the contract target (Q-03: no target is stored yet, so it is null). */
    public record Availability(
            Kpi kpi, AvailabilityRule rule, BigDecimal target, Boolean targetMet) {}

    /**
     * @param vehicles per-vehicle time; empty when the history could not be read
     * @param repairs empty when the ticket source could not be read
     * @param tripsRecordedSince when trip recording started; null = not configured
     * @param target availability target as a fraction, or null when none is configured
     */
    public static BusinessKpis of(
            Optional<List<VehicleTime>> vehicles,
            Optional<List<RepairSpan>> repairs,
            Instant periodStart,
            Instant tripsRecordedSince,
            AvailabilityRule rule,
            BigDecimal target) {
        Kpi utilization;
        Kpi available;
        Kpi uses;
        if (vehicles.isEmpty()) {
            utilization = Kpi.unavailable("fraction", Reason.SOURCE_UNAVAILABLE, null);
            available = Kpi.unavailable("fraction", Reason.SOURCE_UNAVAILABLE, null);
            uses = Kpi.unavailable("uses per vehicle-day", Reason.SOURCE_UNAVAILABLE, null);
        } else {
            List<VehicleTime> time = vehicles.get();
            long active = time.stream().mapToLong(VehicleTime::activeSeconds).sum();
            long inUse = time.stream().mapToLong(VehicleTime::inUseSeconds).sum();
            long free = time.stream().mapToLong(VehicleTime::availableSeconds).sum();
            int starts = time.stream().mapToInt(VehicleTime::tripStarts).sum();
            boolean tripsKnown =
                    tripsRecordedSince != null && !periodStart.isBefore(tripsRecordedSince);
            if (active == 0) {
                utilization = Kpi.unavailable("fraction", Reason.NO_ACTIVE_TIME, null);
                available = Kpi.unavailable("fraction", Reason.NO_ACTIVE_TIME, null);
                uses = Kpi.unavailable("uses per vehicle-day", Reason.NO_ACTIVE_TIME, null);
            } else {
                BigDecimal activeHours = hours(active);
                available =
                        Kpi.of(
                                ratio(free, active, 4),
                                "fraction",
                                hours(free),
                                activeHours,
                                "hours");
                if (tripsKnown) {
                    utilization =
                            Kpi.of(
                                    ratio(inUse, active, 4),
                                    "fraction",
                                    hours(inUse),
                                    activeHours,
                                    "hours");
                    BigDecimal vehicleDays =
                            BigDecimal.valueOf(active)
                                    .divide(BigDecimal.valueOf(86_400), 4, RoundingMode.HALF_UP);
                    uses =
                            Kpi.of(
                                    BigDecimal.valueOf(starts)
                                            .multiply(BigDecimal.valueOf(86_400))
                                            .divide(
                                                    BigDecimal.valueOf(active),
                                                    2,
                                                    RoundingMode.HALF_UP),
                                    "uses per vehicle-day",
                                    BigDecimal.valueOf(starts),
                                    vehicleDays,
                                    "trip starts / active vehicle-days");
                } else {
                    utilization =
                            Kpi.unavailable(
                                    "fraction", Reason.TRIPS_NOT_RECORDED, tripsRecordedSince);
                    uses =
                            Kpi.unavailable(
                                    "uses per vehicle-day",
                                    Reason.TRIPS_NOT_RECORDED,
                                    tripsRecordedSince);
                }
            }
        }
        Kpi repair;
        if (repairs.isEmpty()) {
            repair = Kpi.unavailable("hours", Reason.SOURCE_UNAVAILABLE, null);
        } else if (repairs.get().isEmpty()) {
            repair = Kpi.unavailable("hours", Reason.NO_RESOLVED_REPAIR, null);
        } else {
            long total =
                    repairs.get().stream()
                            .mapToLong(
                                    r -> Duration.between(r.openedAt(), r.resolvedAt()).toSeconds())
                            .sum();
            int count = repairs.get().size();
            repair =
                    Kpi.of(
                            BigDecimal.valueOf(total)
                                    .divide(
                                            BigDecimal.valueOf(3_600L * count),
                                            1,
                                            RoundingMode.HALF_UP),
                            "hours",
                            hours(total),
                            BigDecimal.valueOf(count),
                            "repair hours / resolved fault tickets");
        }
        Boolean met =
                target == null || !available.available()
                        ? null
                        : available.value().compareTo(target) >= 0;
        return new BusinessKpis(
                utilization, new Availability(available, rule, target, met), uses, repair);
    }

    private static BigDecimal ratio(long part, long whole, int scale) {
        return BigDecimal.valueOf(part)
                .divide(BigDecimal.valueOf(whole), scale, RoundingMode.HALF_UP);
    }

    private static BigDecimal hours(long seconds) {
        return BigDecimal.valueOf(seconds)
                .divide(BigDecimal.valueOf(3_600), 2, RoundingMode.HALF_UP);
    }
}
