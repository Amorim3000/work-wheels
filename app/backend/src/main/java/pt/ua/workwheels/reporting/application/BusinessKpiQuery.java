package pt.ua.workwheels.reporting.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.maintenance.api.RepairTimes;
import pt.ua.workwheels.organization.api.AvailabilityTargets;
import pt.ua.workwheels.reporting.domain.AvailabilityRule;
import pt.ua.workwheels.reporting.domain.BusinessKpis;
import pt.ua.workwheels.reporting.domain.RepairSpan;
import pt.ua.workwheels.reporting.domain.StateChange;
import pt.ua.workwheels.reporting.domain.UsagePeriod;
import pt.ua.workwheels.reporting.domain.VehicleTime;

/**
 * WW-90: business KPIs of the organization the caller manages, read-only. Both sources are read in
 * the caller's tenant scope (row-level security), which the transaction manager binds; each source
 * has its own snapshot and fails alone, making only its KPIs unavailable (AC5).
 */
public class BusinessKpiQuery {
    private static final Logger log = LoggerFactory.getLogger(BusinessKpiQuery.class);
    private final VehicleLifecycleHistory history;
    private final RepairTimes repairs;
    private final AvailabilityTargets targets;

    /** PO decision Q-04 (19 Dec): the longest period is 366 days. */
    public static final int MAX_PERIOD_DAYS = 366;

    private final Clock clock;
    private final TransactionOperations snapshot;
    private final AvailabilityRule rule;
    private final java.util.function.Supplier<Instant> tripsRecordedSince;

    public BusinessKpiQuery(
            VehicleLifecycleHistory history,
            RepairTimes repairs,
            AvailabilityTargets targets,
            Clock clock,
            TransactionOperations snapshot,
            AvailabilityRule rule,
            Instant tripsRecordedSince) {
        this(history, repairs, targets, clock, snapshot, rule, () -> tripsRecordedSince);
    }

    /** {@code tripsRecordedSince} is read when a report is asked, not at start-up. */
    public BusinessKpiQuery(
            VehicleLifecycleHistory history,
            RepairTimes repairs,
            AvailabilityTargets targets,
            Clock clock,
            TransactionOperations snapshot,
            AvailabilityRule rule,
            java.util.function.Supplier<Instant> tripsRecordedSince) {
        this.history = history;
        this.repairs = repairs;
        this.targets = targets;
        this.clock = clock;
        this.snapshot = snapshot;
        this.rule = Objects.requireNonNull(rule);
        this.tripsRecordedSince = tripsRecordedSince;
    }

    public record Report(Instant asOf, UsagePeriod period, BusinessKpis kpis) {}

    /** {@code organizationId} is the managed organization iam resolved; nothing here widens it. */
    public Report report(UUID organizationId, String from, String to) {
        Instant asOf = clock.instant();
        UsagePeriod period = UsagePeriod.of(from, to, asOf, MAX_PERIOD_DAYS);
        Instant start = period.fromInstant();
        // Review of 20 Dec (#179): a period that ends in the future is measured up to now only,
        // so future time never enters a denominator.
        Instant end = period.toInstant().isAfter(asOf) ? asOf : period.toInstant();
        Optional<List<VehicleTime>> time =
                section("history", () -> vehicleTime(organizationId, start, end));
        Optional<List<RepairSpan>> spans =
                section(
                        "repairs",
                        () ->
                                repairs.resolvedBetween(start, end).stream()
                                        .map(r -> new RepairSpan(r.openedAt(), r.resolvedAt()))
                                        .toList());
        // A target that cannot be read is shown as "target unavailable", like a missing one.
        BigDecimal target =
                section("target", () -> targets.targetPercentOf(organizationId))
                        .flatMap(t -> t)
                        .map(percent ->
                                percent.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP))
                        .orElse(null);
        return new Report(
                asOf,
                period,
                BusinessKpis.of(time, spans, start, tripsRecordedSince.get(), rule, target));
    }

    private List<VehicleTime> vehicleTime(UUID organizationId, Instant from, Instant to) {
        Map<UUID, VehicleLifecycleChange> before =
                history.latestBefore(from).stream()
                        .filter(c -> organizationId.equals(c.organizationId()))
                        .collect(
                                Collectors.toMap(
                                        VehicleLifecycleChange::vehicleId, Function.identity()));
        Map<UUID, List<VehicleLifecycleChange>> inside =
                history.changesBetween(from, to).stream()
                        .filter(c -> organizationId.equals(c.organizationId()))
                        .collect(Collectors.groupingBy(VehicleLifecycleChange::vehicleId));
        return java.util.stream.Stream.concat(before.keySet().stream(), inside.keySet().stream())
                .distinct()
                .map(vehicle ->
                        VehicleTime.of(
                                state(before.get(vehicle), organizationId),
                                inside.getOrDefault(vehicle, List.of()).stream()
                                        .map(c -> state(c, organizationId))
                                        .toList(),
                                from,
                                to,
                                rule))
                .toList();
    }

    private static StateChange state(VehicleLifecycleChange c, UUID organizationId) {
        if (c == null) return null;
        return new StateChange(
                c.vehicleId(),
                c.vehicleVersion(),
                c.changedAt(),
                c.fromState(),
                c.toState(),
                c.toActive(),
                organizationId.equals(c.allocatedOrganizationId()));
    }

    /** The catch is outside the transaction: a failed statement aborts the whole of it. */
    private <T> Optional<T> section(String name, Supplier<T> read) {
        try {
            return Optional.of(snapshot.execute(status -> read.get()));
        } catch (RuntimeException e) {
            log.warn("Business KPIs: the {} source is unavailable", name, e);
            return Optional.empty();
        }
    }
}
