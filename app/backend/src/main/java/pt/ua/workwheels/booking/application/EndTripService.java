package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.api.Settlement;
import pt.ua.workwheels.billing.api.TripEndFacts;
import pt.ua.workwheels.booking.domain.BlockedDecision;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.NearestHubs;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

@Service
public class EndTripService {
    public record Result(
            Trip trip,
            boolean full,
            boolean extensionGrantedNow,
            List<NearestHubs.Result> alternatives) {}

    private final BookingStore bookings;
    private final TripStore trips;
    private final Hubs hubs;
    private final VehicleHubs fleet;
    private final MaintenanceApi maintenance;
    private final LatestTelemetryQuery telemetry;
    private final Settlement settlement;
    private final MeterRegistry meters;
    private final Clock clock;
    private final TransactionTemplate read;
    private final TransactionTemplate tx;

    public EndTripService(
            BookingStore bookings,
            TripStore trips,
            Hubs hubs,
            VehicleHubs fleet,
            MaintenanceApi maintenance,
            LatestTelemetryQuery telemetry,
            Settlement settlement,
            MeterRegistry meters,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.bookings = bookings;
        this.trips = trips;
        this.hubs = hubs;
        this.fleet = fleet;
        this.maintenance = maintenance;
        this.telemetry = telemetry;
        this.settlement = settlement;
        this.meters = meters;
        this.clock = clock;
        this.read = new TransactionTemplate(transactions);
        this.read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.read.setReadOnly(true);
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Result end(UUID tripId, UUID hubId, String subject) {
        Trip visible =
                read.execute(status ->
                        trips.findByIdForOwner(tripId, subject)
                                .filter(Trip::isProductTrip)
                                .orElseThrow(() -> new TripStartException("TRIP_NOT_FOUND")));
        HubView destination =
                read.execute(status ->
                        hubs.find(hubId)
                                .orElseThrow(() -> new TripStartException("HUB_NOT_FOUND")));
        if (!destination.organizationId().equals(visible.organizationId()))
            throw new TripStartException("HUB_NOT_FOUND");
        // W118-F-07: S is evaluated at the return too, before the transaction (ADR 0016).
        java.util.Optional<java.time.Instant> stop =
                visible.isActive()
                        ? OvertimeStops.evaluate(maintenance, telemetry, visible, clock.instant())
                        : java.util.Optional.<java.time.Instant>empty();
        Result result = tx.execute(status -> finish(visible, destination, subject, stop));
        if (result.full()) {
            HubView origin = destination;
            List<NearestHubs.Hub> candidates =
                    hubs.list(visible.organizationId()).stream()
                            .map(h ->
                                    new NearestHubs.Hub(
                                            h.id(),
                                            h.organizationId(),
                                            h.name(),
                                            h.latitude().doubleValue(),
                                            h.longitude().doubleValue(),
                                            h.freePlaces()))
                            .toList();
            List<NearestHubs.Result> alternatives =
                    NearestHubs.closest(
                            candidates,
                            visible.organizationId(),
                            destination.id(),
                            origin.latitude().doubleValue(),
                            origin.longitude().doubleValue());
            return new Result(result.trip(), true, result.extensionGrantedNow(), alternatives);
        }
        return result;
    }

    private Result finish(
            Trip visible,
            HubView destination,
            String subject,
            java.util.Optional<java.time.Instant> stop) {
        Booking booking =
                bookings.lockByIdForUpdate(visible.bookingId())
                        .orElseThrow(() -> new TripStartException("TRIP_NOT_FOUND"));
        Trip trip =
                trips.lockByIdForUpdate(visible.id())
                        .orElseThrow(() -> new TripStartException("TRIP_NOT_FOUND"));
        if (!trip.subject().equals(subject)) throw new TripStartException("TRIP_NOT_FOUND");
        if (trip.status() == TripStatus.COMPLETED) {
            if (destination.id().equals(trip.endHubId()))
                return new Result(trip, false, false, List.of());
            throw new TripStartException("TRIP_COMPLETED_AT_OTHER_HUB");
        }
        if (trip.status() == TripStatus.RECOVERED) throw new TripStartException("TRIP_NOT_ACTIVE");
        if (!trip.isActive()) throw new TripStartException("TRIP_NOT_FOUND");
        ReturnResult parked =
                fleet.parkAtReturn(
                        trip.vehicleId(),
                        destination.id(),
                        () -> {
                            // WW-118 Q-03: the overdue trip's own RECOVERY ticket ends with
                            // this return, so it does not keep the vehicle in maintenance.
                            boolean ticketBlocked =
                                    trip.status() == TripStatus.OVERDUE
                                            ? maintenance
                                                    .hasUnresolvedBlockingTicketOtherThanRecoveryOf(
                                                            trip.vehicleId(), trip.id())
                                            : maintenance.hasUnresolvedBlockingTicket(
                                                    trip.vehicleId());
                            boolean faultBlocked =
                                    telemetry
                                            .findByVehicleId(trip.vehicleId())
                                            .map(reading ->
                                                    BlockedDecision.blocks(
                                                            false, reading.faultCodes()))
                                            .orElse(false);
                            return ticketBlocked || faultBlocked;
                        });
        if (parked.outcome() == ReturnResult.Outcome.HUB_FULL) {
            boolean granted = trip.fullHubExtensionAt() == null;
            Trip extended = trip.extendAtFullHub(clock.instant());
            if (extended != trip) trips.update(extended);
            meters.counter("workwheels.trip.end", "outcome", "HUB_FULL").increment();
            return new Result(extended, true, granted, List.of());
        }
        if (parked.outcome() == ReturnResult.Outcome.HUB_NOT_FOUND)
            throw new TripStartException("HUB_NOT_FOUND");
        if (parked.outcome() != ReturnResult.Outcome.PARKED
                && parked.outcome() != ReturnResult.Outcome.PARKED_IN_MAINTENANCE)
            throw new TripStartException("VEHICLE_NOT_PLACEABLE");
        Trip completed = trip.endAt(clock.instant(), destination.id());
        settlement.onTripEnded(
                new TripEndFacts(
                        trip.id(),
                        trip.organizationId(),
                        trip.departmentId(),
                        trip.plannedEnd(),
                        completed.actualEnd(),
                        Math.toIntExact(
                                Duration.between(booking.startAt(), booking.endAt()).toMinutes()),
                        trip.fullHubExtensionAt(),
                        trip.status() == TripStatus.OVERDUE,
                        OvertimeStops.settle(trips, trip, stop)));
        trips.update(completed);
        if (trip.status() == TripStatus.OVERDUE)
            maintenance.closeRecoveryTicketOnReturn(trip.id(), trip.subject());
        // PO decision XD-22: free only the counted quota interval on early return. The booking's
        // blocked_until remains unchanged so vehicle availability still follows the planned buffer.
        bookings.releaseQuotaAtReturn(trip.bookingId(), completed.actualEnd());
        meters.counter("workwheels.trip.end", "outcome", "COMPLETED").increment();
        if (parked.outcome() == ReturnResult.Outcome.PARKED_IN_MAINTENANCE)
            meters.counter("workwheels.trip.end.to_maintenance").increment();
        return new Result(completed, false, false, List.of());
    }
}
