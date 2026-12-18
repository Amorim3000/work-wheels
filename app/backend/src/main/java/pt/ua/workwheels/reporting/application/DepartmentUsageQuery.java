package pt.ua.workwheels.reporting.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;
import pt.ua.workwheels.organization.api.DepartmentQuery;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.DepartmentRef;
import pt.ua.workwheels.reporting.domain.CompletedTrip;
import pt.ua.workwheels.reporting.domain.CompletedTripSource;
import pt.ua.workwheels.reporting.domain.CurrentDepartmentUsage;
import pt.ua.workwheels.reporting.domain.DepartmentUsageReport;
import pt.ua.workwheels.reporting.domain.HistoricalDepartmentUsage;
import pt.ua.workwheels.reporting.domain.QuotaUsageSource;
import pt.ua.workwheels.reporting.domain.UsagePeriod;

/**
 * WW-24: department usage against quota, read-only and without locks or caches. The caller passes
 * the one organization the authenticated identity manages; nothing here widens it. Each section has
 * its own read-only REPEATABLE READ transaction and fails alone.
 */
public class DepartmentUsageQuery {
    private static final Logger log = LoggerFactory.getLogger(DepartmentUsageQuery.class);
    private final DepartmentQuery departments;
    private final DepartmentQuotaQuery quotas;
    private final Optional<QuotaUsageSource> usage;
    private final Optional<CompletedTripSource> trips;
    private final Clock clock;
    private final TransactionOperations snapshot;

    public DepartmentUsageQuery(
            DepartmentQuery departments,
            DepartmentQuotaQuery quotas,
            Optional<QuotaUsageSource> usage,
            Optional<CompletedTripSource> trips,
            Clock clock,
            TransactionOperations snapshot) {
        this.departments = departments;
        this.quotas = quotas;
        this.usage = usage;
        this.trips = trips;
        this.clock = clock;
        this.snapshot = snapshot;
    }

    public DepartmentUsageReport report(UUID organizationId, String from, String to) {
        Instant asOf = clock.instant();
        UsagePeriod period = UsagePeriod.of(from, to, asOf);
        return new DepartmentUsageReport(
                asOf,
                period,
                usage.flatMap(
                        source -> section("current", () -> current(source, organizationId, asOf))),
                trips.flatMap(source ->
                        section("historical", () -> historical(source, organizationId, period))));
    }

    /** The catch is outside the transaction: a failed statement aborts the whole of it. */
    private <T> Optional<T> section(String name, Supplier<T> read) {
        try {
            return Optional.of(snapshot.execute(status -> read.get()));
        } catch (RuntimeException e) {
            log.warn("Department usage: the {} section is unavailable", name, e);
            return Optional.empty();
        }
    }

    private List<CurrentDepartmentUsage> current(
            QuotaUsageSource source, UUID organizationId, Instant asOf) {
        Map<UUID, Integer> counted = source.usageAt(organizationId, asOf);
        List<DepartmentRef> listed = departments.departmentsOf(organizationId);
        requireKnown(listed, counted.keySet());
        if (counted.values().stream().anyMatch(count -> count < 0)) {
            throw new IllegalStateException("The usage source answered a negative count");
        }
        Map<UUID, DepartmentQuota> byDepartment =
                quotas.quotasOf(organizationId).stream()
                        .collect(Collectors.toMap(DepartmentQuota::departmentId, q -> q));
        return listed.stream()
                .map(department -> {
                    DepartmentQuota quota = byDepartment.get(department.id());
                    if (quota == null) {
                        throw new IllegalStateException("A department has no quota");
                    }
                    return new CurrentDepartmentUsage(
                            department.id(),
                            department.name(),
                            counted.getOrDefault(department.id(), 0),
                            quota.effectiveQuota(),
                            quota.configuredQuota());
                })
                .toList();
    }

    private List<HistoricalDepartmentUsage> historical(
            CompletedTripSource source, UUID organizationId, UsagePeriod period) {
        List<CompletedTrip> completed =
                source.completedBetween(organizationId, period.fromInstant(), period.toInstant());
        List<DepartmentRef> listed = departments.departmentsOf(organizationId);
        if (completed.stream().anyMatch(t -> t.actualEnd().isBefore(t.actualStart()))) {
            throw new IllegalStateException(
                    "The trip source answered a trip ending before it began");
        }
        Map<UUID, List<CompletedTrip>> byDepartment =
                completed.stream().collect(Collectors.groupingBy(CompletedTrip::departmentId));
        requireKnown(listed, byDepartment.keySet());
        return listed.stream()
                .map(department ->
                        HistoricalDepartmentUsage.of(
                                department.id(),
                                department.name(),
                                byDepartment.getOrDefault(department.id(), List.of()),
                                period.fromInstant(),
                                period.toInstant()))
                .toList();
    }

    /**
     * Departments are never deleted, so an unknown one means the source answered something else.
     */
    private static void requireKnown(List<DepartmentRef> listed, Set<UUID> answered) {
        Set<UUID> known = listed.stream().map(DepartmentRef::id).collect(Collectors.toSet());
        if (!known.containsAll(answered)) {
            throw new IllegalStateException("The source answered an unknown department");
        }
    }
}
