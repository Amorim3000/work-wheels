package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingRefusalCode;
import pt.ua.workwheels.booking.domain.BookingRequestPolicy;
import pt.ua.workwheels.booking.domain.QuotaPolicy;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

@Service
public class AvailabilityService {
    public record NextFreeStart(Instant start, Instant end, int vehicleCount) {}

    public record OtherHub(UUID hubId, String name, int distanceMeters, int vehicleCount) {}

    public record Alternatives(NextFreeStart nextFreeStart, List<OtherHub> otherHubs) {
        public static final Alternatives EMPTY = new Alternatives(null, List.of());
    }

    private static final int MAX_PROBES = 20;
    private static final int MAX_OTHER_HUBS_EXAMINED = 10;
    private static final int MAX_OTHER_HUBS_RETURNED = 3;
    private static final Duration ALTERNATIVES_BUDGET = Duration.ofMillis(150);
    private static final Duration HORIZON = Duration.ofDays(30);
    private static final Duration MIN_FUTURE_LEAD = BookingRequestPolicy.MIN_FUTURE_LEAD;

    private final BookingStore repository;
    private final HubVehicles hubVehicles;
    private final Hubs hubs;
    private final UseRulesApi useRules;
    private final DepartmentQuotaQuery quotaQuery;
    private final LatestTelemetryQuery telemetry;
    private final FreshnessPolicy freshnessPolicy;
    private final Clock clock;
    private final MeterRegistry meters;
    private final TransactionTemplate readOnlyTx;

    public AvailabilityService(
            BookingStore repository,
            HubVehicles hubVehicles,
            Hubs hubs,
            UseRulesApi useRules,
            DepartmentQuotaQuery quotaQuery,
            LatestTelemetryQuery telemetry,
            FreshnessPolicy freshnessPolicy,
            Clock clock,
            MeterRegistry meters,
            PlatformTransactionManager txManager) {
        this.repository = repository;
        this.hubVehicles = hubVehicles;
        this.hubs = hubs;
        this.useRules = useRules;
        this.quotaQuery = quotaQuery;
        this.telemetry = telemetry;
        this.freshnessPolicy = freshnessPolicy;
        this.clock = clock;
        this.meters = meters;
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
        this.readOnlyTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public List<Availability.VehicleFacts> toVehicleFacts(
            UUID organizationId,
            List<CandidateVehicle> candidates,
            BookingInterval blockedInterval,
            Instant start,
            boolean loadTelemetry) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = candidates.stream().map(CandidateVehicle::id).toList();
        Map<UUID, List<BookingInterval>> overlaps =
                repository.overlappingBlockedByVehicle(organizationId, ids, blockedInterval);
        Map<UUID, Availability.PreviousBookingFacts> previousBookings =
                repository.previousBookingByVehicle(organizationId, ids, start);
        Map<UUID, LatestTelemetry> telByVehicle =
                loadTelemetry ? telemetry.findByVehicleIds(ids) : Map.of();

        Instant now = clock.instant();
        List<Availability.VehicleFacts> facts = new ArrayList<>(candidates.size());
        for (CandidateVehicle c : candidates) {
            LatestTelemetry lt = telByVehicle.get(c.id());
            Availability.BatteryFacts bf = null;
            if (lt != null) {
                boolean fresh = !freshnessPolicy.assess(lt, now).stale();
                bf = new Availability.BatteryFacts(lt.batteryPercent(), fresh, lt.observedAt());
            }
            facts.add(
                    new Availability.VehicleFacts(
                            c.id(),
                            c.identifier(),
                            c.type(),
                            c.state(),
                            c.active(),
                            c.organizationId(),
                            c.currentHubId(),
                            c.relocating(),
                            bf,
                            overlaps.getOrDefault(c.id(), List.of()),
                            previousBookings.get(c.id())));
        }
        return facts;
    }

    public Alternatives computeAlternativesSafe(
            UUID organizationId,
            UUID departmentId,
            HubView requestedHub,
            String type,
            Instant start,
            Duration duration,
            BookingRefusalCode refusalCode,
            boolean startsNow) {
        Timer.Sample sample = Timer.start(meters);
        Budget budget = new Budget();
        String outcome = "ok";
        try {
            Alternatives found =
                    readOnlyTx.execute(status ->
                            computeAlternatives(
                                    organizationId,
                                    departmentId,
                                    requestedHub,
                                    type,
                                    start,
                                    duration,
                                    refusalCode,
                                    startsNow,
                                    budget));
            if (budget.spent) {
                outcome = "budget_spent";
            }
            return found;
        } catch (RuntimeException e) {
            outcome = "error";
            return Alternatives.EMPTY;
        } finally {
            sample.stop(
                    Timer.builder("workwheels.availability.alternatives")
                            .tag("outcome", outcome)
                            .register(meters));
        }
    }

    private Alternatives computeAlternatives(
            UUID organizationId,
            UUID departmentId,
            HubView requestedHub,
            String type,
            Instant start,
            Duration duration,
            BookingRefusalCode refusalCode,
            boolean startsNow,
            Budget budget) {
        Optional<UseRules> rulesOpt = useRules.rulesFor(organizationId);
        if (rulesOpt.isEmpty()) {
            return Alternatives.EMPTY;
        }
        UseRules rules = rulesOpt.get();
        int effectiveQuota =
                quotaQuery.quotaOf(departmentId).map(d -> d.effectiveQuota()).orElse(0);
        Instant now = clock.instant();
        Instant earliestAlternativeStart = wholeMinuteFrom(now.plus(MIN_FUTURE_LEAD));
        Instant horizon = now.plus(HORIZON);

        NextFreeStart nextFree =
                findNextFreeStart(
                        organizationId,
                        departmentId,
                        requestedHub.id(),
                        type,
                        start,
                        duration,
                        rules,
                        effectiveQuota,
                        refusalCode,
                        earliestAlternativeStart,
                        horizon,
                        budget);

        List<OtherHub> otherHubs =
                refusalCode == BookingRefusalCode.QUOTA_EXCEEDED
                        ? List.of()
                        : findOtherHubs(
                                organizationId,
                                requestedHub,
                                type,
                                start,
                                duration,
                                rules,
                                startsNow,
                                budget);
        return new Alternatives(nextFree, otherHubs);
    }

    private NextFreeStart findNextFreeStart(
            UUID organizationId,
            UUID departmentId,
            UUID hubId,
            String type,
            Instant start,
            Duration duration,
            UseRules rules,
            int effectiveQuota,
            BookingRefusalCode refusalCode,
            Instant earliestStart,
            Instant horizon,
            Budget budget) {
        Candidates quotaEnds =
                new Candidates(after ->
                        repository.distinctQuotaEndCandidates(
                                organizationId, departmentId, after, horizon));
        Candidates vehicleEnds =
                new Candidates(after ->
                        repository.distinctBlockedUntilCandidates(
                                organizationId, hubId, type, after, horizon));
        List<CandidateVehicle> candidates = hubVehicles.candidates(hubId, type);
        Instant probeStart =
                refusalCode == BookingRefusalCode.QUOTA_EXCEEDED
                        ? quotaEnds.firstAfter(start)
                        : vehicleEnds.firstAfter(start);
        // What gets free before a future booking may start (5 minutes) is offered from then on.
        if (probeStart != null && probeStart.isBefore(earliestStart)) {
            probeStart = earliestStart;
        }
        // While the quota is full, nothing can start before the department's next booking ends;
        // while no vehicle is free, nothing can start before the next vehicle is ready. Going to
        // the next instant of whichever rule refused therefore never skips a possible start.
        for (int tested = 0;
                probeStart != null && tested < MAX_PROBES && !budget.isSpent();
                tested++) {
            Instant probeEnd = probeStart.plus(duration);
            BookingInterval usage = BookingInterval.of(probeStart, probeEnd);
            List<BookingInterval> deptIntervals =
                    repository.overlappingQuotaIntervals(organizationId, departmentId, usage);
            if (!QuotaPolicy.admits(deptIntervals, usage, effectiveQuota)) {
                probeStart = quotaEnds.firstAfter(probeStart);
                continue;
            }
            BookingInterval blocked =
                    BookingInterval.of(probeStart, probeEnd.plus(rules.turnaround()));
            List<Availability.VehicleFacts> facts =
                    toVehicleFacts(organizationId, candidates, blocked, probeStart, false);
            Availability.AssignRequest req =
                    new Availability.AssignRequest(
                            organizationId,
                            hubId,
                            type,
                            blocked,
                            probeStart,
                            false,
                            rules.minBatteryPercent(),
                            Availability.EligibilityMode.LIVE);
            Availability.AssignResult res = Availability.assign(req, facts);
            if (!res.ranked().isEmpty()) {
                return new NextFreeStart(
                        probeStart.truncatedTo(ChronoUnit.MICROS),
                        probeEnd.truncatedTo(ChronoUnit.MICROS),
                        res.ranked().size());
            }
            probeStart = vehicleEnds.firstAfter(probeStart);
        }
        return null;
    }

    /** Rounded up, so that the suggestion is readable and usually still valid when it is chosen. */
    private static Instant wholeMinuteFrom(Instant instant) {
        Instant minute = instant.truncatedTo(ChronoUnit.MINUTES);
        return minute.equals(instant) ? minute : minute.plus(1, ChronoUnit.MINUTES);
    }

    /** Ascending instants read one bounded page at a time, for an instant that only increases. */
    private static final class Candidates {
        private final Function<Instant, List<Instant>> pageAfter;
        private Deque<Instant> page;

        private Candidates(Function<Instant, List<Instant>> pageAfter) {
            this.pageAfter = pageAfter;
        }

        private Instant firstAfter(Instant instant) {
            if (page == null) {
                page = new ArrayDeque<>(pageAfter.apply(instant));
            }
            Instant last = page.peekLast();
            if (last != null && !last.isAfter(instant)) {
                page = new ArrayDeque<>(pageAfter.apply(instant));
            }
            while (!page.isEmpty() && !page.peekFirst().isAfter(instant)) {
                page.removeFirst();
            }
            return page.peekFirst();
        }
    }

    /** Time allowed for the alternatives, on the registry's monotonic clock (never wall time). */
    private final class Budget {
        private final long startedAt = meters.config().clock().monotonicTime();
        private boolean spent;

        private boolean isSpent() {
            spent |=
                    meters.config().clock().monotonicTime() - startedAt
                            > ALTERNATIVES_BUDGET.toNanos();
            return spent;
        }
    }

    private List<OtherHub> findOtherHubs(
            UUID organizationId,
            HubView requestedHub,
            String type,
            Instant start,
            Duration duration,
            UseRules rules,
            boolean startsNow,
            Budget budget) {
        List<HubView> orgHubs =
                hubs.list(organizationId).stream()
                        .filter(h -> !h.id().equals(requestedHub.id()))
                        .sorted(
                                Comparator.comparingInt(
                                                (HubView h) -> distanceMeters(requestedHub, h))
                                        // As text: UUID.compareTo is signed.
                                        .thenComparing(h -> h.id().toString()))
                        .limit(MAX_OTHER_HUBS_EXAMINED)
                        .toList();

        BookingInterval blocked =
                BookingInterval.of(start, start.plus(duration).plus(rules.turnaround()));
        List<OtherHub> result = new ArrayList<>();
        for (HubView hub : orgHubs) {
            if (result.size() >= MAX_OTHER_HUBS_RETURNED || budget.isSpent()) {
                break;
            }
            List<CandidateVehicle> candidates = hubVehicles.candidates(hub.id(), type);
            if (candidates.isEmpty()) {
                continue;
            }
            List<Availability.VehicleFacts> facts =
                    toVehicleFacts(organizationId, candidates, blocked, start, startsNow);
            Availability.AssignRequest req =
                    new Availability.AssignRequest(
                            organizationId,
                            hub.id(),
                            type,
                            blocked,
                            start,
                            startsNow,
                            rules.minBatteryPercent(),
                            Availability.EligibilityMode.LIVE);
            Availability.AssignResult res = Availability.assign(req, facts);
            if (!res.ranked().isEmpty()) {
                result.add(
                        new OtherHub(
                                hub.id(),
                                hub.name(),
                                distanceMeters(requestedHub, hub),
                                res.ranked().size()));
            }
        }
        return result;
    }

    private static int distanceMeters(HubView a, HubView b) {
        if (a.latitude() == null
                || a.longitude() == null
                || b.latitude() == null
                || b.longitude() == null) {
            return Integer.MAX_VALUE;
        }
        double lat1 = Math.toRadians(a.latitude().doubleValue());
        double lon1 = Math.toRadians(a.longitude().doubleValue());
        double lat2 = Math.toRadians(b.latitude().doubleValue());
        double lon2 = Math.toRadians(b.longitude().doubleValue());
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double h =
                Math.sin(dLat / 2) * Math.sin(dLat / 2)
                        + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return (int) Math.round(6_371_000.0 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h)));
    }
}
