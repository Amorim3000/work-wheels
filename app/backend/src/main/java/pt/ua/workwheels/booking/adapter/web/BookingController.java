package pt.ua.workwheels.booking.adapter.web;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.booking.application.BookingCancellation;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.booking.application.BookingValidationException;
import pt.ua.workwheels.booking.application.BookingWarnings;
import pt.ua.workwheels.booking.application.ChangeBooking;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.api.TenantContext;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {
    public record CreateBookingRequest(
            UUID hubId,
            String type,
            String start,
            Integer durationMinutes,
            UUID destinationHubId) {}

    public record VehicleRefView(UUID id, String identifier) {}

    public record BookingResponse(
            UUID id,
            String status,
            UUID hubId,
            UUID destinationHubId,
            String type,
            VehicleRefView vehicle,
            Instant start,
            Instant end,
            long version,
            List<String> warnings,
            Instant cancelledAt,
            String cancelReason,
            // WW-302: the end of the start window (BR21), so the client offers Start trip only
            // while it is open.
            Instant noShowDeadline) {
        static BookingResponse from(Booking b) {
            return from(b, List.of());
        }

        static BookingResponse from(Booking b, List<String> warnings) {
            Instant cancelledAt =
                    b.status() == BookingStatus.CANCELLED ? b.statusChangedAt() : null;
            String cancelReason =
                    b.status() == BookingStatus.CANCELLED && b.cancelReason() != null
                            ? b.cancelReason().name()
                            : null;
            return new BookingResponse(
                    b.id(),
                    b.status().name(),
                    b.hubId(),
                    b.destinationHubId(),
                    b.vehicleType(),
                    new VehicleRefView(b.vehicleId(), b.vehicleIdentifier()),
                    b.startAt(),
                    b.endAt(),
                    b.version(),
                    warnings,
                    cancelledAt,
                    cancelReason,
                    b.noShowDeadline());
        }

        BookingResponse withWarning(String warning) {
            return new BookingResponse(
                    id,
                    status,
                    hubId,
                    destinationHubId,
                    type,
                    vehicle,
                    start,
                    end,
                    version,
                    List.of(warning),
                    cancelledAt,
                    cancelReason,
                    noShowDeadline);
        }
    }

    public record ChangeBookingRequest(String start, BigDecimal durationMinutes, Long version) {}

    private final CreateBooking createBooking;
    private final ChangeBooking changeBooking;
    private final BookingCancellation cancellation;
    private final BookingStore repository;
    private final BookingWarnings warnings;

    public BookingController(
            CreateBooking createBooking,
            ChangeBooking changeBooking,
            BookingCancellation cancellation,
            BookingStore repository,
            BookingWarnings warnings) {
        this.createBooking = createBooking;
        this.changeBooking = changeBooking;
        this.cancellation = cancellation;
        this.repository = repository;
        this.warnings = warnings;
    }

    @PatchMapping("/{id}")
    public BookingResponse change(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestBody ChangeBookingRequest body) {
        ChangeBooking.Result result =
                changeBooking.change(
                        new ChangeBooking.Command(
                                id,
                                Identity.subject(authentication),
                                body.start(),
                                body.durationMinutes(),
                                body.version()));
        BookingResponse response = BookingResponse.from(result.booking());
        return result.vehicleChanged() ? response.withWarning("VEHICLE_CHANGED") : response;
    }

    /** WW-31: free until the trip starts; repeating it answers the same body. */
    @PostMapping("/{id}/cancel")
    public BookingResponse cancel(Authentication authentication, @PathVariable UUID id) {
        requireOrganizationId();
        return BookingResponse.from(cancellation.cancelOne(id, Identity.subject(authentication)));
    }

    @PostMapping
    public ResponseEntity<BookingResponse> create(
            Authentication authentication,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody CreateBookingRequest body) {
        UUID orgId = requireOrganizationId();
        CreateBooking.Result result =
                createBooking.create(
                        new CreateBooking.Command(
                                Identity.subject(authentication),
                                orgId,
                                body.hubId(),
                                body.type(),
                                body.start(),
                                body.durationMinutes(),
                                body.destinationHubId(),
                                idempotencyKey));
        BookingResponse response = BookingResponse.from(result.booking());
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(response);
        }
        return ResponseEntity.created(URI.create("/api/v1/bookings/" + response.id()))
                .body(response);
    }

    public record BookingListResponse(List<BookingResponse> items, long total) {}

    @GetMapping
    public BookingListResponse listMine(
            Authentication authentication,
            @RequestParam(defaultValue = "true") boolean mine,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        List<BookingValidationException.FieldError> errors = new ArrayList<>();
        if (!mine) {
            errors.add(new BookingValidationException.FieldError("mine", "must be true"));
        }
        BookingStatus parsedStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                parsedStatus = BookingStatus.valueOf(status);
            } catch (IllegalArgumentException e) {
                errors.add(
                        new BookingValidationException.FieldError(
                                "status",
                                "must be one of CONFIRMED, STARTED, CANCELLED, RELEASED"));
            }
        }
        if (limit < 1 || limit > 200) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "limit", "must be between 1 and 200"));
        }
        if (offset < 0 || offset > 10_000) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "offset", "must be between 0 and 10000"));
        }
        if (!errors.isEmpty()) {
            throw new BookingValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        UUID orgId = requireOrganizationId();
        String subject = Identity.subject(authentication);
        List<Booking> rows = repository.listMine(orgId, subject, parsedStatus, limit, offset);
        Map<UUID, List<String>> warned = warnings.forBookings(orgId, subject, rows);
        List<BookingResponse> items =
                rows.stream()
                        .map(b -> BookingResponse.from(b, warned.getOrDefault(b.id(), List.of())))
                        .toList();
        long total = repository.countMine(orgId, subject, parsedStatus);
        return new BookingListResponse(items, total);
    }

    @GetMapping("/{id}")
    public BookingResponse getOne(Authentication authentication, @PathVariable UUID id) {
        UUID orgId = requireOrganizationId();
        String subject = Identity.subject(authentication);
        Booking booking =
                repository
                        .findByIdForOwner(id, subject)
                        .orElseThrow(() ->
                                new BookingNotFoundException(
                                        "BOOKING_NOT_FOUND", "Booking not found"));
        List<String> warned =
                warnings.forBookings(orgId, subject, List.of(booking)).getOrDefault(id, List.of());
        return BookingResponse.from(booking, warned);
    }

    /**
     * If deactivation or role removal commits between the role gate and {@code
     * TenantContextFilter}, the request arrives with no tenant scope: refuse with 403 rather than
     * letting RLS return 404 or dereferencing a null scope.
     */
    private static UUID requireOrganizationId() {
        TenantContext.Scope scope = TenantContext.current();
        if (scope == null || scope.organizationId() == null) {
            throw new AccessDeniedException("Caller has no active organization scope");
        }
        return scope.organizationId();
    }
}
