package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingRequestPolicy;
import pt.ua.workwheels.booking.domain.QuotaPolicy;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;

/** Read-only, advisory search. Admission is still decided by CreateBooking under its locks. */
@Service
public class SearchAvailability {
    public record Command(
            String subject,
            UUID organizationId,
            String hubId,
            String type,
            String start,
            String durationMinutes) {}

    public record Vehicle(
            String identifier,
            String type,
            Integer batteryPercent,
            boolean batteryUnknown,
            Instant batteryObservedAt) {}

    public record Result(
            UUID hubId,
            String type,
            Instant start,
            Instant end,
            Instant evaluatedAt,
            List<Vehicle> vehicles,
            String reason,
            AvailabilityService.Alternatives alternatives) {}

    private final BookingStore store;
    private final MembershipService memberships;
    private final UseRulesApi rulesApi;
    private final DepartmentQuotaQuery quotaQuery;
    private final Hubs hubs;
    private final VehicleTypeCatalogue types;
    private final HubVehicles hubVehicles;
    private final AvailabilityService availabilityService;
    private final Clock clock;

    public SearchAvailability(
            BookingStore store,
            MembershipService memberships,
            UseRulesApi rulesApi,
            DepartmentQuotaQuery quotaQuery,
            Hubs hubs,
            VehicleTypeCatalogue types,
            HubVehicles hubVehicles,
            AvailabilityService availabilityService,
            Clock clock) {
        this.store = store;
        this.memberships = memberships;
        this.rulesApi = rulesApi;
        this.quotaQuery = quotaQuery;
        this.hubs = hubs;
        this.types = types;
        this.hubVehicles = hubVehicles;
        this.availabilityService = availabilityService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Result search(Command command) {
        UUID departmentId =
                memberships
                        .bookingDepartmentOf(command.subject())
                        .orElseThrow(() ->
                                new AccessDeniedException(
                                        "Caller has no active EMPLOYEE department"));
        List<BookingValidationException.FieldError> errors = new ArrayList<>();
        UUID hubId = null;
        try {
            hubId = UUID.fromString(command.hubId());
        } catch (RuntimeException e) {
            errors.add(new BookingValidationException.FieldError("hubId", "must be a UUID"));
        }
        if (command.type() == null || !types.vehicleTypes().contains(command.type())) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "type", "must be a known vehicle type"));
        }
        Integer duration = null;
        try {
            duration = Integer.valueOf(command.durationMinutes());
        } catch (RuntimeException e) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "durationMinutes", "must be an integer"));
        }
        BookingRequestPolicy.Request parsed = null;
        try {
            parsed = BookingRequestPolicy.parse(command.start(), duration);
        } catch (BookingRequestPolicy.ValidationException e) {
            for (BookingRequestPolicy.FieldError error : e.fields()) {
                if (duration != null || !error.field().equals("durationMinutes")) {
                    errors.add(
                            new BookingValidationException.FieldError(
                                    error.field(), error.message()));
                }
            }
        }
        Instant now = clock.instant();
        if (parsed != null) {
            try {
                BookingRequestPolicy.validateHorizon(parsed, now);
                BookingRequestPolicy.validateStartNotPast(parsed, now);
            } catch (BookingRequestPolicy.ValidationException e) {
                for (BookingRequestPolicy.FieldError error : e.fields()) {
                    errors.add(
                            new BookingValidationException.FieldError(
                                    error.field(), error.message()));
                }
            }
        }
        if (parsed == null && (duration == null || duration < 1)) {
            throw new BookingValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        UseRules rules =
                rulesApi.rulesFor(command.organizationId())
                        .orElseThrow(() ->
                                new IllegalStateException("Missing use rules for organization"));
        boolean tooLong = false;
        BookingRequestPolicy.Request durationProbe =
                parsed == null ? BookingRequestPolicy.parse("now", duration) : parsed;
        if (durationProbe != null) {
            try {
                BookingRequestPolicy.validate(durationProbe, rules.maxDuration(), now);
            } catch (BookingRequestPolicy.ValidationException e) {
                for (BookingRequestPolicy.FieldError error : e.fields()) {
                    if (errors.stream().noneMatch(f -> f.field().equals(error.field()))) {
                        errors.add(
                                new BookingValidationException.FieldError(
                                        error.field(), error.message()));
                    }
                }
                tooLong = "MAX_DURATION".equals(e.code());
            }
        }
        if (!errors.isEmpty()) {
            String code = tooLong && errors.size() == 1 ? "MAX_DURATION" : "VALIDATION_FAILED";
            throw new BookingValidationException(code, "Validation failed", errors);
        }
        HubView hub =
                hubs.find(hubId)
                        .filter(h -> command.organizationId().equals(h.organizationId()))
                        .orElseThrow(() ->
                                new BookingNotFoundException("HUB_NOT_FOUND", "Hub not found"));
        Instant start = parsed.effectiveStart(now);
        Instant end = start.plus(parsed.duration());
        BookingInterval usage = BookingInterval.of(start, end);
        int quota = quotaQuery.quotaOf(departmentId).map(q -> q.effectiveQuota()).orElse(0);
        boolean quotaExceeded =
                !QuotaPolicy.admits(
                        store.overlappingQuotaIntervals(
                                command.organizationId(), departmentId, usage),
                        usage,
                        quota);
        List<Vehicle> vehicles = List.of();
        if (!quotaExceeded) {
            List<CandidateVehicle> candidates = hubVehicles.candidates(hub.id(), command.type());
            BookingInterval blocked = BookingInterval.of(start, end.plus(rules.turnaround()));
            List<Availability.VehicleFacts> facts =
                    availabilityService.toVehicleFacts(
                            command.organizationId(), candidates, blocked, start, true);
            Availability.AssignResult assigned =
                    Availability.assign(
                            new Availability.AssignRequest(
                                    command.organizationId(),
                                    hub.id(),
                                    command.type(),
                                    blocked,
                                    start,
                                    parsed.startsNow(),
                                    rules.minBatteryPercent(),
                                    Availability.EligibilityMode.LIVE),
                            facts);
            var byId =
                    facts.stream()
                            .collect(
                                    java.util.stream.Collectors.toMap(
                                            Availability.VehicleFacts::id, f -> f));
            vehicles =
                    assigned.ranked().stream()
                            .map(c ->
                                    new Vehicle(
                                            c.identifier(),
                                            command.type(),
                                            c.batteryPercent(),
                                            c.batteryUnknown(),
                                            byId.get(c.id()).battery() == null
                                                    ? null
                                                    : byId.get(c.id()).battery().observedAt()))
                            .toList();
        }
        String reason =
                quotaExceeded
                        ? "QUOTA_EXCEEDED"
                        : vehicles.isEmpty() ? "NO_VEHICLE_AVAILABLE" : null;
        AvailabilityService.Alternatives alternatives =
                reason == null
                        ? null
                        : availabilityService.computeAlternativesSafe(
                                command.organizationId(),
                                departmentId,
                                hub,
                                command.type(),
                                start,
                                parsed.duration(),
                                quotaExceeded
                                        ? pt.ua.workwheels.booking.domain.BookingRefusalCode
                                                .QUOTA_EXCEEDED
                                        : pt.ua.workwheels.booking.domain.BookingRefusalCode
                                                .VEHICLE_UNAVAILABLE,
                                parsed.startsNow());
        return new Result(hubId, command.type(), start, end, now, vehicles, reason, alternatives);
    }
}
