package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.api.DepositOutcome;
import pt.ua.workwheels.billing.api.Settlement;
import pt.ua.workwheels.billing.api.TripEndFacts;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * WW-118 FR-006, FR-007, FR-010: a fleet manager closes an overdue trip after recovering the
 * vehicle. One transaction, lock order trip → vehicle → ledger: the trip becomes RECOVERED with the
 * closing instant as its actual end, the vehicle goes to MAINTENANCE with no hub, and billing
 * records the overtime (capped at T, stopped at S) and exactly one deposit outcome.
 *
 * <p>The deposit is released only when the trip's user reported a fault during the trip and the
 * operator confirms it caused the recovery (PO Q-05 B); otherwise it is captured (BR12). A repeat
 * answers with the trip as it is and changes nothing (D-08).
 */
@Service
public class TripRecoveryService {
    private final TripStore trips;
    private final VehicleHubs vehicles;
    private final Settlement settlement;
    private final MaintenanceApi maintenance;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate read;
    private final MeterRegistry meters;
    private final LatestTelemetryQuery telemetry;

    public TripRecoveryService(
            TripStore trips,
            VehicleHubs vehicles,
            Settlement settlement,
            MaintenanceApi maintenance,
            Clock clock,
            PlatformTransactionManager transactions,
            MeterRegistry meters,
            LatestTelemetryQuery telemetry) {
        this.telemetry = telemetry;
        this.trips = trips;
        this.vehicles = vehicles;
        this.settlement = settlement;
        this.maintenance = maintenance;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
        this.meters = meters;
    }

    public record Result(Trip trip, DepositOutcome deposit, boolean closedNow) {}

    /**
     * Called under the caller's tenant scope (an operator fleet manager sees every organization).
     */
    public Result close(UUID tripId, boolean faultConfirmed) {
        // The read runs in a transaction so the caller's tenant scope reaches the database (ADR
        // 0016).
        Trip seen =
                read.execute(status -> trips.findById(tripId))
                        .filter(Trip::isProductTrip)
                        .orElseThrow(() -> new TripStartException("TRIP_NOT_FOUND"));
        // Read before the transaction: maintenance binds its own system scope (ADR 0016).
        Optional<Instant> faultReported =
                seen.actualStart() == null
                        ? Optional.empty()
                        : maintenance.firstFaultReportedBy(
                                seen.vehicleId(), seen.subject(), seen.actualStart());
        // W118-F-07: S is evaluated at the closure too, so the charge stops at S if it was reached.
        Optional<Instant> stop =
                OvertimeStops.evaluate(maintenance, telemetry, seen, clock.instant());
        DepositOutcome deposit =
                faultConfirmed && faultReported.isPresent()
                        ? DepositOutcome.RELEASE
                        : DepositOutcome.CAPTURE;
        return tx.execute(status -> {
            Trip trip =
                    trips.lockByIdForUpdate(tripId)
                            .orElseThrow(() -> new TripStartException("TRIP_NOT_FOUND"));
            if (trip.status() == TripStatus.RECOVERED) return new Result(trip, null, false);
            if (trip.status() != TripStatus.OVERDUE)
                throw new TripStartException("TRIP_NOT_OVERDUE");
            Instant closedAt = clock.instant();
            Trip closed = trip.closeAfterRecovery(closedAt);
            ReservationOutcome moved =
                    vehicles.recoverFromTrip(trip.vehicleId(), trip.organizationId());
            if (moved == ReservationOutcome.NOT_APPLICABLE
                    || moved == ReservationOutcome.VEHICLE_NOT_FOUND)
                throw new TripStartException("VEHICLE_NOT_RECOVERABLE");
            long bookedMinutes =
                    trips.bookedDurations(List.of(trip.bookingId()))
                            .get(trip.bookingId())
                            .toMinutes();
            settlement.onTripRecovered(
                    new TripEndFacts(
                            trip.id(),
                            trip.organizationId(),
                            trip.departmentId(),
                            trip.plannedEnd(),
                            closedAt,
                            Math.toIntExact(bookedMinutes),
                            trip.fullHubExtensionAt(),
                            true,
                            OvertimeStops.settle(trips, trip, stop)),
                    deposit);
            trips.update(closed);
            meters.counter("workwheels.trip.recovery", "deposit", deposit.name()).increment();
            return new Result(closed, deposit, true);
        });
    }
}
