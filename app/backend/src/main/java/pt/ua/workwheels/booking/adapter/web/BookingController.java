package pt.ua.workwheels.booking.adapter.web;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;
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
            String cancelReason) {
        static BookingResponse from(Booking b) {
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
                    List.of(),
                    cancelledAt,
                    cancelReason);
        }
    }

    private final CreateBooking createBooking;
    private final BookingStore repository;

    public BookingController(CreateBooking createBooking, BookingStore repository) {
        this.createBooking = createBooking;
        this.repository = repository;
    }

    @PostMapping
    public ResponseEntity<BookingResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody CreateBookingRequest body) {
        UUID orgId = TenantContext.current().organizationId();
        CreateBooking.Result result =
                createBooking.create(
                        new CreateBooking.Command(
                                jwt.getSubject(),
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

    @GetMapping
    public List<BookingResponse> listMine(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        UUID orgId = TenantContext.current().organizationId();
        int clampedLimit = Math.min(Math.max(limit, 1), 200);
        int clampedOffset = Math.min(Math.max(offset, 0), 10_000);
        return repository.listMine(orgId, jwt.getSubject(), clampedLimit, clampedOffset).stream()
                .map(BookingResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public BookingResponse getOne(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return repository
                .findByIdForOwner(id, jwt.getSubject())
                .map(BookingResponse::from)
                .orElseThrow(() ->
                        new BookingNotFoundException("BOOKING_NOT_FOUND", "Booking not found"));
    }
}
