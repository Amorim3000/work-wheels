package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingRefusalCode;
import pt.ua.workwheels.booking.domain.QuotaPolicy;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.api.DepartmentQuota;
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

    /** Why an empty search listed nothing; {@code null} when vehicles were listed. */
    public enum Reason {
        QUOTA_EXCEEDED,
        NO_VEHICLE_AVAILABLE
    }

    public record BatteryView(Integer percent, boolean unknown, Instant observedAt) {}

    /** Internal view; the HTTP adapter never exposes {@code vehicleId} (BR20, FR-012). */
    public record AvailableVehicle(
            UUID vehicleId, String identifier, String type, BatteryView battery) {}

    public record SearchRequest(
            UUID organizationId,
            UUID departmentId,
            UUID hubId,
            String type,
            Instant start,
            Duration duration,
            boolean startsNow,
            Instant now) {}

    public record SearchResult(
            Instant evaluatedAt,
            Instant start,
            Instant end,
            List<AvailableVehicle> vehicles,
            Reason reason,
            Alternatives alternatives) {}

    private static final int MAX_PROBES = 20;
    private static final int MAX_OTHER_HUBS_EXAMINED = 10;
    private static final int MAX_OTHER_HUBS_RETURNED = 3;
    private static final Duration ALTERNATIVES_BUDGET = Duration.ofMillis(150);
    private static final Duration HORIZON = Duration.ofDays(30);

    private final BookingStore repository;
    private final HubVehicles hubVehicles;
    private final Hubs hubs;
    private final UseRulesApi useRules;
    private final DepartmentQuotaQuery quotaQuery;
    private final LatestTelemetryQuery telemetry;
    private final FreshnessPolicy freshnessPolicy;
    private final Clock clock;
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
            PlatformTransactionManager txManager) {
        this.repository = repository;
        this.hubVehicles = hubVehicles;
        this.hubs = hubs;
        this.useRules = useRules;
        this.quotaQuery = quotaQuery;
        this.telemetry = telemetry;
        this.freshnessPolicy = freshnessPolicy;
        this.clock = clock;
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
        this.readOnlyTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * WW-29 search: the same rules as {@code CreateBooking}, read-only and without any lock. It
     * reserves nothing; the booking re-checks under its own transaction (FR-016, FR-017).
     */
    public SearchResult search(SearchRequest request) {
        return Objects.requireNonNull(readOnlyTx.execute(status -> searchInTransaction(request)));
    }

    private SearchResult searchInTransaction(SearchRequest request) {
        HubView hub =
                hubs.find(request.hubId())
                        .orElseThrow(() ->
                                new BookingNotFoundException("HUB_NOT_FOUND", "Hub not found"));
        UseRules rules =
                useRules.rulesFor(request.organizationId())
                        .orElseThrow(() ->
                                new IllegalStateException("Missing use rules for organization"));
        Set<String> eligibleTypes;
        try {
            eligibleTypes = useRules.eligibleTypes(request.departmentId());
        } catch (DepartmentNotFoundException e) {
            throw new AccessDeniedException("Caller has no active EMPLOYEE department");
        }
        int effectiveQuota =
                quotaQuery
                        .quotaOf(request.departmentId())
                        .map(DepartmentQuota::effectiveQuota)
                        .orElse(0);
        boolean typeEligible = eligibleTypes.contains(request.type());

        Instant evaluatedAt = clock.instant();
        Instant end = request.start().plus(request.duration()).truncatedTo(ChronoUnit.MICROS);
        BookingInterval usage = BookingInterval.of(request.start(), end);
        BookingInterval blocked = BookingInterval.of(request.start(), end.plus(rules.turnaround()));

        boolean quotaAdmits =
                QuotaPolicy.admits(
                        repository.overlappingQuotaIntervals(
                                request.organizationId(), request.departmentId(), usage),
                        usage,
                        effectiveQuota);

        List<CandidateVehicle> candidates = hubVehicles.candidates(request.hubId(), request.type());
        Map<UUID, LatestTelemetry> telemetryByVehicle = loadTelemetry(candidates);
        List<Availability.VehicleFacts> facts =
                toVehicleFacts(
                        request.organizationId(),
                        candidates,
                        blocked,
                        request.start(),
                        telemetryByVehicle);
        Availability.AssignRequest assignRequest =
                new Availability.AssignRequest(
                        request.organizationId(),
                        request.hubId(),
                        request.type(),
                        blocked,
                        request.start(),
                        request.startsNow(),
                        rules.minBatteryPercent(),
                        eligibleTypes,
                        Availability.EligibilityMode.LIVE);
        Availability.AssignResult assigned = Availability.assign(assignRequest, facts);

        List<AvailableVehicle> vehicles = new ArrayList<>();
        if (quotaAdmits) {
            for (var candidate : assigned.ranked()) {
                LatestTelemetry latest = telemetryByVehicle.get(candidate.id());
                vehicles.add(
                        new AvailableVehicle(
                                candidate.id(),
                                candidate.identifier(),
                                request.type(),
                                new BatteryView(
                                        candidate.batteryPercent(),
                                        candidate.batteryUnknown(),
                                        latest == null ? null : latest.observedAt())));
            }
        }
        Reason reason =
                !quotaAdmits
                        ? Reason.QUOTA_EXCEEDED
                        : vehicles.isEmpty() ? Reason.NO_VEHICLE_AVAILABLE : null;
        Alternatives alternatives = null;
        if (reason != null && typeEligible) {
            alternatives =
                    computeAlternatives(
                            request.organizationId(),
                            request.departmentId(),
                            hub,
                            request.type(),
                            request.start(),
                            request.duration(),
                            reason == Reason.QUOTA_EXCEEDED
                                    ? BookingRefusalCode.QUOTA_EXCEEDED
                                    : BookingRefusalCode.VEHICLE_UNAVAILABLE,
                            request.startsNow());
        }
        return new SearchResult(evaluatedAt, request.start(), end, vehicles, reason, alternatives);
    }

    public List<Availability.VehicleFacts> toVehicleFacts(
            UUID organizationId,
            List<CandidateVehicle> candidates,
            BookingInterval blockedInterval,
            Instant start,
            boolean loadTelemetry) {
        return toVehicleFacts(
                organizationId,
                candidates,
                blockedInterval,
                start,
                loadTelemetry ? loadTelemetry(candidates) : Map.of());
    }

    private Map<UUID, LatestTelemetry> loadTelemetry(List<CandidateVehicle> candidates) {
        if (candidates.isEmpty()) {
            return Map.of();
        }
        return telemetry.findByVehicleIds(candidates.stream().map(CandidateVehicle::id).toList());
    }

    public List<Availability.VehicleFacts> toVehicleFacts(
            UUID organizationId,
            List<CandidateVehicle> candidates,
            BookingInterval blockedInterval,
            Instant start,
            Map<UUID, LatestTelemetry> telemetryByVehicle) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = candidates.stream().map(CandidateVehicle::id).toList();
        Map<UUID, List<BookingInterval>> overlaps =
                repository.overlappingBlockedByVehicle(organizationId, ids, blockedInterval);
        Map<UUID, Availability.PreviousBookingFacts> previousBookings =
                repository.previousBookingByVehicle(organizationId, ids, start);

        Instant now = clock.instant();
        List<Availability.VehicleFacts> facts = new ArrayList<>(candidates.size());
        for (CandidateVehicle c : candidates) {
            LatestTelemetry lt = telemetryByVehicle.get(c.id());
            Availability.BatteryFacts bf = null;
            if (lt != null) {
                boolean fresh = !freshnessPolicy.assess(lt, now).stale();
                bf = new Availability.BatteryFacts(lt.batteryPercent(), fresh);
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
        try {
            return readOnlyTx.execute(status ->
                    computeAlternatives(
                            organizationId,
                            departmentId,
                            requestedHub,
                            type,
                            start,
                            duration,
                            refusalCode,
                            startsNow));
        } catch (RuntimeException e) {
            return Alternatives.EMPTY;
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
            boolean startsNow) {
        Instant deadline = clock.instant().plus(ALTERNATIVES_BUDGET);
        Optional<UseRules> rulesOpt = useRules.rulesFor(organizationId);
        if (rulesOpt.isEmpty()) {
            return Alternatives.EMPTY;
        }
        UseRules rules = rulesOpt.get();
        int effectiveQuota =
                quotaQuery.quotaOf(departmentId).map(d -> d.effectiveQuota()).orElse(0);
        Instant now = clock.instant();
        Instant earliestAlternativeStart = now.plus(Duration.ofMinutes(5));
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
                        deadline);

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
                                deadline);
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
            Instant deadline) {
        LinkedHashSet<Instant> candidateStarts = new LinkedHashSet<>();
        candidateStarts.addAll(
                repository.distinctQuotaEndCandidates(
                        organizationId, departmentId, start, horizon));
        candidateStarts.addAll(
                repository.distinctBlockedUntilCandidates(
                        organizationId, hubId, type, start, horizon));
        List<Instant> probes =
                candidateStarts.stream()
                        .filter(candidate -> !candidate.isBefore(earliestStart))
                        .filter(candidate -> !candidate.isAfter(horizon))
                        .sorted()
                        .toList();
        List<CandidateVehicle> candidates = hubVehicles.candidates(hubId, type);
        int tested = 0;
        for (Instant probeStart : probes) {
            if (tested >= MAX_PROBES || clock.instant().isAfter(deadline)) {
                break;
            }
            tested++;
            Instant probeEnd = probeStart.plus(duration);
            BookingInterval usage = BookingInterval.of(probeStart, probeEnd);
            List<BookingInterval> deptIntervals =
                    repository.overlappingQuotaIntervals(organizationId, departmentId, usage);
            if (!QuotaPolicy.admits(deptIntervals, usage, effectiveQuota)) {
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
        }
        return null;
    }

    private List<Instant> quotaProbes(
            UUID organizationId,
            UUID departmentId,
            UUID hubId,
            String type,
            Instant start,
            Instant horizon) {
        // A quota end is only the first candidate: the same vehicle may still be inside its
        // turnaround, so the earliest passing instant can be a blocked_until instead (contract
        // §3.7, "advancing to blocked_until"). Merge both, sorted and distinct, and keep the
        // bounded probe budget.
        java.util.TreeSet<Instant> merged = new java.util.TreeSet<>();
        merged.addAll(
                repository.distinctQuotaEndCandidates(
                        organizationId, departmentId, start, horizon));
        merged.addAll(
                repository.distinctBlockedUntilCandidates(
                        organizationId, hubId, type, start, horizon));
        return merged.stream().limit(MAX_PROBES).toList();
    }

    private List<OtherHub> findOtherHubs(
            UUID organizationId,
            HubView requestedHub,
            String type,
            Instant start,
            Duration duration,
            UseRules rules,
            boolean startsNow,
            Instant deadline) {
        List<HubView> orgHubs =
                hubs.list(organizationId).stream()
                        .filter(h -> !h.id().equals(requestedHub.id()))
                        .sorted(
                                Comparator.comparingInt(
                                                (HubView h) -> distanceMeters(requestedHub, h))
                                        .thenComparing(HubView::name)
                                        .thenComparing(HubView::id))
                        .limit(MAX_OTHER_HUBS_EXAMINED)
                        .toList();

        BookingInterval blocked =
                BookingInterval.of(start, start.plus(duration).plus(rules.turnaround()));
        List<OtherHub> result = new ArrayList<>();
        for (HubView hub : orgHubs) {
            if (result.size() >= MAX_OTHER_HUBS_RETURNED || clock.instant().isAfter(deadline)) {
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
