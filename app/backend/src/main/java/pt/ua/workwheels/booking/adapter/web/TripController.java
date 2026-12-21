package pt.ua.workwheels.booking.adapter.web;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.booking.api.TripView;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.application.EndTripService;
import pt.ua.workwheels.booking.application.TripReadService;
import pt.ua.workwheels.booking.application.TripRecoveryService;
import pt.ua.workwheels.booking.application.TripStartException;
import pt.ua.workwheels.booking.application.TripStartService;
import pt.ua.workwheels.booking.domain.ReturnTiming;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.api.RuleDefaults;
import pt.ua.workwheels.organization.api.TenantContext;

@RestController
@RequestMapping("/api/v1")
public class TripController {
    private final TripStartService starts;
    private final TripReadService reads;
    private final EndTripService ends;
    private final Clock clock;
    private final CreateBooking createBooking;
    private final TripRecoveryService recoveries;

    public TripController(
            TripStartService starts,
            TripReadService reads,
            EndTripService ends,
            CreateBooking createBooking,
            TripRecoveryService recoveries,
            Clock clock) {
        this.recoveries = recoveries;
        this.starts = starts;
        this.reads = reads;
        this.ends = ends;
        this.createBooking = createBooking;
        this.clock = clock;
    }

    public record EndRequest(@NotNull UUID hubId) {}

    /** WW-118: whether the operator confirms the user's reported fault caused the recovery. */
    public record RecoveryRequest(@NotNull Boolean faultConfirmed) {}

    /**
     * WW-118 FR-006: a fleet manager closes an overdue trip after recovering the vehicle. 200 with
     * the trip (also on a repeat), 404 for an unknown trip, 409 {@code TRIP_NOT_OVERDUE}.
     */
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "The trip, RECOVERED; the same answer on a repeat"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: only a fleet manager"),
        @ApiResponse(responseCode = "404", description = "TRIP_NOT_FOUND"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "TRIP_NOT_OVERDUE, or VEHICLE_NOT_RECOVERABLE when the vehicle is not away on this trip"),
        @ApiResponse(
                responseCode = "422",
                description = "VALIDATION_FAILED: faultConfirmed missing")
    })
    @PostMapping("/trips/{tripId}/recovery")
    public ResponseEntity<TripView> recover(
            @PathVariable UUID tripId,
            @Valid @org.springframework.web.bind.annotation.RequestBody RecoveryRequest request) {
        TripRecoveryService.Result result = recoveries.close(tripId, request.faultConfirmed());
        return ResponseEntity.ok(reads.find(result.trip().id()).orElseThrow());
    }

    public record ImmediateRequest(
            @NotNull UUID hubId, @NotNull String type, @NotNull Integer durationMinutes) {}

    @PostMapping("/bookings/{bookingId}/trip")
    public ResponseEntity<TripView> start(
            @PathVariable UUID bookingId, Authentication authentication) {
        TripStartService.Result result = starts.start(bookingId, Identity.subject(authentication));
        TripView view =
                reads.findMine(result.trip().id(), Identity.subject(authentication)).orElseThrow();
        return result.created()
                ? ResponseEntity.created(URI.create("/api/v1/trips/" + view.id())).body(view)
                : ResponseEntity.ok(view);
    }

    @PostMapping("/trips")
    public ResponseEntity<TripView> immediate(
            @Valid @org.springframework.web.bind.annotation.RequestBody ImmediateRequest request,
            @org.springframework.web.bind.annotation.RequestHeader(
                            value = "Idempotency-Key",
                            required = false)
                    String key,
            Authentication authentication) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new TripStartException("VALIDATION_FAILED");
        }
        String subject = Identity.subject(authentication);
        var booking =
                createBooking.create(
                        new CreateBooking.Command(
                                subject,
                                TenantContext.current().organizationId(),
                                request.hubId(),
                                request.type(),
                                "now",
                                request.durationMinutes(),
                                null,
                                key),
                        "POST /api/v1/trips");
        TripStartService.Result result = starts.start(booking.booking().id(), subject, true);
        TripView view = reads.findMine(result.trip().id(), subject).orElseThrow();
        return booking.replayed() || !result.created()
                ? ResponseEntity.ok(view)
                : ResponseEntity.created(URI.create("/api/v1/trips/" + view.id())).body(view);
    }

    @GetMapping("/trips/{tripId}")
    public ResponseEntity<TripView> get(@PathVariable UUID tripId, Authentication authentication) {
        return reads.findMine(tripId, Identity.subject(authentication))
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new TripStartException("TRIP_NOT_FOUND"));
    }

    @GetMapping("/trips/active")
    public ResponseEntity<TripView> active(Authentication authentication) {
        return reads.activeMine(Identity.subject(authentication))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/trips/{tripId}/end")
    public ResponseEntity<?> end(
            @PathVariable UUID tripId,
            @Valid @org.springframework.web.bind.annotation.RequestBody EndRequest request,
            Authentication authentication) {
        EndTripService.Result result =
                ends.end(tripId, request.hubId(), Identity.subject(authentication));
        if (result.full()) {
            Instant returnBy =
                    ReturnTiming.returnBy(
                            result.trip().plannedEnd(),
                            RuleDefaults.OVERTIME_GRACE.toMinutes(),
                            result.trip().fullHubExtensionAt() != null);
            ProblemDetail problem =
                    Problems.of(
                            HttpStatus.CONFLICT,
                            "HUB_FULL",
                            "This hub has no free place. Choose one of the alternatives.");
            problem.setProperty("returnBy", returnBy);
            problem.setProperty("extensionGrantedNow", result.extensionGrantedNow());
            problem.setProperty("alternatives", result.alternatives());
            problem.setProperty("alternativesAsOf", clock.instant());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
        }
        return ResponseEntity.ok(
                reads.findMine(result.trip().id(), Identity.subject(authentication)).orElseThrow());
    }
}
