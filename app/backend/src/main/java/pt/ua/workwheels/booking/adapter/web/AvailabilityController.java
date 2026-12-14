package pt.ua.workwheels.booking.adapter.web;

import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.booking.application.AvailabilityService;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingValidationException;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;

/**
 * WW-29 read-only search. The values are the booking body values so the page hands the same four to
 * {@code POST /api/v1/bookings}; the search is advice and reserves nothing (FR-016).
 */
@RestController
@RequestMapping("/api/v1/availability")
@Tag(name = "Availability", description = "Employee search for bookable vehicles (WW-29)")
public class AvailabilityController {
    private static final Duration HORIZON = Duration.ofDays(30);
    private static final int HORIZON_DAYS = 30;

    public record VehicleView(
            String identifier,
            String type,
            Integer batteryPercent,
            boolean batteryUnknown,
            Instant batteryObservedAt) {}

    public record NextFreeStartView(Instant start, Instant end, int vehicleCount) {}

    public record OtherHubView(UUID hubId, String name, int distanceMeters, int vehicleCount) {}

    public record AlternativesView(NextFreeStartView nextFreeStart, List<OtherHubView> otherHubs) {}

    public record AvailabilityResponse(
            UUID hubId,
            String type,
            Instant start,
            Instant end,
            Instant evaluatedAt,
            List<VehicleView> vehicles,
            String reason,
            AlternativesView alternatives) {}

    public record OptionsResponse(
            List<String> eligibleTypes, long maxDurationMinutes, int horizonDays) {}

    private final AvailabilityService availability;
    private final MembershipService memberships;
    private final UseRulesApi useRules;
    private final VehicleTypeCatalogue typeCatalogue;
    private final Clock clock;
    private final MeterRegistry meters;

    public AvailabilityController(
            AvailabilityService availability,
            MembershipService memberships,
            UseRulesApi useRules,
            VehicleTypeCatalogue typeCatalogue,
            Clock clock,
            MeterRegistry meters) {
        this.availability = availability;
        this.memberships = memberships;
        this.useRules = useRules;
        this.typeCatalogue = typeCatalogue;
        this.clock = clock;
        this.meters = meters;
    }

    @GetMapping
    @Operation(
            summary = "Search available vehicles by hub, type, start and duration",
            description =
                    "Read-only advice for the booking form. The booking re-checks every condition"
                            + " inside its own transaction; nothing is reserved.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Vehicles listed, or an empty result with a reason and alternatives"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED"),
        @ApiResponse(responseCode = "404", description = "HUB_NOT_FOUND"),
        @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED or MAX_DURATION")
    })
    public ResponseEntity<AvailabilityResponse> search(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(required = true) @RequestParam(required = false) String hubId,
            @Parameter(required = true) @RequestParam(required = false) String type,
            @Parameter(required = true) @RequestParam(required = false) String start,
            @Parameter(required = true) @RequestParam(required = false) String durationMinutes) {
        UUID organizationId = TenantContext.current().organizationId();
        UUID departmentId = departmentOf(jwt);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        List<BookingValidationException.FieldError> errors = new ArrayList<>();
        UUID parsedHub = parseHub(hubId, errors);
        if (type == null || !typeCatalogue.vehicleTypes().contains(type)) {
            errors.add(new BookingValidationException.FieldError("type", "unknown vehicle type"));
        }
        ParsedStart parsedStart = parseStart(start, now, errors);
        Integer parsedDuration = parseDuration(durationMinutes, errors);

        UseRules rules =
                useRules.rulesFor(organizationId)
                        .orElseThrow(() ->
                                new IllegalStateException("Missing use rules for organization"));
        boolean tooLong =
                parsedDuration != null
                        && Duration.ofMinutes(parsedDuration).compareTo(rules.maxDuration()) > 0;
        if (!errors.isEmpty()) {
            if (tooLong) {
                errors.add(durationTooLong(rules));
            }
            count("validation");
            throw new BookingValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        if (tooLong) {
            count("validation");
            throw new BookingValidationException(
                    "MAX_DURATION",
                    "Duration exceeds organization maximum",
                    List.of(durationTooLong(rules)));
        }

        AvailabilityService.SearchResult result;
        try {
            result =
                    availability.search(
                            new AvailabilityService.SearchRequest(
                                    organizationId,
                                    departmentId,
                                    parsedHub,
                                    type,
                                    parsedStart.effective(now),
                                    Duration.ofMinutes(parsedDuration),
                                    parsedStart.startsNow(),
                                    now));
        } catch (BookingNotFoundException e) {
            count("hub_not_found");
            throw e;
        }
        count(
                result.reason() == null
                        ? "found"
                        : result.reason() == AvailabilityService.Reason.QUOTA_EXCEEDED
                                ? "quota"
                                : "empty");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(view(result, parsedHub, type));
    }

    @GetMapping("/options")
    @Operation(
            summary = "Options for the search form",
            description = "The department's eligible types, the maximum duration and the horizon.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Eligible types, maximum duration and horizon"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED")
    })
    public ResponseEntity<OptionsResponse> options(@AuthenticationPrincipal Jwt jwt) {
        UUID organizationId = TenantContext.current().organizationId();
        UUID departmentId = departmentOf(jwt);
        UseRules rules =
                useRules.rulesFor(organizationId)
                        .orElseThrow(() ->
                                new IllegalStateException("Missing use rules for organization"));
        Set<String> eligible = useRules.eligibleTypes(departmentId);
        List<String> sorted = eligible.stream().sorted().toList();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new OptionsResponse(sorted, rules.maxDuration().toMinutes(), HORIZON_DAYS));
    }

    private UUID departmentOf(Jwt jwt) {
        return memberships
                .bookingDepartmentOf(jwt.getSubject())
                .orElseThrow(() ->
                        new AccessDeniedException("Caller has no active EMPLOYEE department"));
    }

    /** Existence is checked by the service so 422 wins over 404 (contract order). */
    private static UUID parseHub(String raw, List<BookingValidationException.FieldError> errors) {
        if (raw == null || raw.isBlank()) {
            errors.add(new BookingValidationException.FieldError("hubId", "must not be blank"));
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            errors.add(new BookingValidationException.FieldError("hubId", "must be a UUID"));
            return null;
        }
    }

    private record ParsedStart(boolean startsNow, Instant explicit) {
        Instant effective(Instant now) {
            return startsNow ? now : explicit;
        }
    }

    private static ParsedStart parseStart(
            String raw, Instant now, List<BookingValidationException.FieldError> errors) {
        if (raw == null || raw.isBlank()) {
            errors.add(new BookingValidationException.FieldError("start", "must not be blank"));
            return new ParsedStart(false, null);
        }
        if ("now".equals(raw)) {
            return new ParsedStart(true, null);
        }
        try {
            Instant instant = OffsetDateTime.parse(raw).toInstant().truncatedTo(ChronoUnit.MICROS);
            if (instant.isBefore(now)) {
                errors.add(
                        new BookingValidationException.FieldError(
                                "start", "must not be in the past"));
            } else if (instant.isAfter(now.plus(HORIZON))) {
                errors.add(
                        new BookingValidationException.FieldError(
                                "start", "must not be more than 30 days in the future"));
            }
            return new ParsedStart(false, instant);
        } catch (DateTimeParseException e) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "start", "must be 'now' or ISO-8601 instant with offset"));
            return new ParsedStart(false, null);
        }
    }

    private static Integer parseDuration(
            String raw, List<BookingValidationException.FieldError> errors) {
        if (raw == null || raw.isBlank()) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "durationMinutes", "must be at least 1"));
            return null;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value < 1) {
                errors.add(
                        new BookingValidationException.FieldError(
                                "durationMinutes", "must be at least 1"));
                return null;
            }
            return value;
        } catch (NumberFormatException e) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "durationMinutes", "must be an integer"));
            return null;
        }
    }

    private static BookingValidationException.FieldError durationTooLong(UseRules rules) {
        return new BookingValidationException.FieldError(
                "durationMinutes", "Exceeds maximum of " + rules.maxDuration().toMinutes());
    }

    private static AvailabilityResponse view(
            AvailabilityService.SearchResult result, UUID hubId, String type) {
        List<VehicleView> vehicles =
                result.vehicles().stream()
                        .map(v ->
                                new VehicleView(
                                        v.identifier(),
                                        v.type(),
                                        v.battery().percent(),
                                        v.battery().unknown(),
                                        v.battery().observedAt()))
                        .toList();
        return new AvailabilityResponse(
                hubId,
                type,
                result.start(),
                result.end(),
                result.evaluatedAt(),
                vehicles,
                result.reason() == null ? null : result.reason().name(),
                alternatives(result.alternatives()));
    }

    private static AlternativesView alternatives(AvailabilityService.Alternatives value) {
        if (value == null) {
            return null;
        }
        AvailabilityService.NextFreeStart next = value.nextFreeStart();
        List<OtherHubView> hubs =
                value.otherHubs().stream()
                        .map(h ->
                                new OtherHubView(
                                        h.hubId(), h.name(), h.distanceMeters(), h.vehicleCount()))
                        .toList();
        return new AlternativesView(
                next == null
                        ? null
                        : new NextFreeStartView(next.start(), next.end(), next.vehicleCount()),
                hubs);
    }

    private void count(String outcome) {
        meters.counter("workwheels.availability.searches", "outcome", outcome).increment();
    }
}
