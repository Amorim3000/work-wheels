package pt.ua.workwheels.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * The fault-stop instant S of R-4: the trip's user reported a fault and the vehicle then stayed at
 * one GPS position for a minute. Evaluated by the overdue job every minute and, since the review of
 * 20 Dec (#181, W118-F-07), also at the return and at the operator's closure, so a trip that ends
 * before the next job run is not charged past S.
 */
final class OvertimeStops {
    static final Duration STATIONARY_PROOF = Duration.ofMinutes(1);

    private OvertimeStops() {}

    /** S if it is reached by {@code now}; call outside a business transaction (ADR 0016). */
    static Optional<Instant> evaluate(
            MaintenanceApi maintenance, LatestTelemetryQuery telemetry, Trip trip, Instant now) {
        if (trip.actualStart() == null) return Optional.empty();
        return maintenance
                .firstFaultReportedBy(trip.vehicleId(), trip.subject(), trip.actualStart())
                .flatMap(reported ->
                        telemetry
                                .findByVehicleId(trip.vehicleId())
                                .flatMap(latest ->
                                        latest.stationaryProofAt(STATIONARY_PROOF, reported)))
                .filter(s -> !s.isAfter(now));
    }

    /** The stored S, or the evaluated one written now (once, never moved). */
    static Instant settle(TripStore trips, Trip trip, Optional<Instant> evaluated) {
        Optional<Instant> stored = trips.overtimeStoppedAt(trip.id());
        if (stored.isPresent() || evaluated.isEmpty()) return stored.orElse(null);
        trips.recordOvertimeStop(trip.id(), evaluated.get());
        return trips.overtimeStoppedAt(trip.id()).orElse(null);
    }
}
