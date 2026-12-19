package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.api.TripView;
import pt.ua.workwheels.booking.domain.ReturnTiming;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.RuleDefaults;

@Service
public class TripReadService {
    private final TripStore trips;
    private final FleetApi fleet;
    private final Clock clock;

    public TripReadService(TripStore trips, FleetApi fleet, Clock clock) {
        this.trips = trips;
        this.fleet = fleet;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<TripView> findMine(UUID tripId, String subject) {
        return trips.findByIdForOwner(tripId, subject).filter(Trip::isProductTrip).map(this::view);
    }

    /** WW-118: an operator's read of any trip in its scope (the recovery closure answer). */
    @Transactional(readOnly = true)
    public Optional<TripView> find(UUID tripId) {
        return trips.findById(tripId).filter(Trip::isProductTrip).map(this::view);
    }

    @Transactional(readOnly = true)
    public Optional<TripView> activeMine(String subject) {
        return trips.findActiveBySubject(subject).map(this::view);
    }

    private TripView view(Trip trip) {
        String identifier = fleet.findById(trip.vehicleId()).map(v -> v.identifier()).orElse(null);
        Instant now = clock.instant();
        boolean active =
                trip.status() == TripStatus.IN_PROGRESS || trip.status() == TripStatus.OVERDUE;
        Instant returnBy =
                active
                        ? ReturnTiming.returnBy(
                                trip.plannedEnd(),
                                RuleDefaults.OVERTIME_GRACE.toMinutes(),
                                trip.fullHubExtensionAt() != null)
                        : null;
        List<TripView.Warning> warnings = new ArrayList<>();
        if (trip.status() == TripStatus.IN_PROGRESS) {
            long minutes =
                    trips.bookedDurations(List.of(trip.bookingId()))
                            .get(trip.bookingId())
                            .toMinutes();
            if (ReturnTiming.endApproaching(now, trip.plannedEnd(), minutes))
                warnings.add(
                        new TripView.Warning(
                                "END_APPROACHING",
                                trip.plannedEnd().minus(Duration.ofMinutes(5)),
                                returnBy));
            if (!now.isBefore(trip.plannedEnd()))
                warnings.add(new TripView.Warning("RETURN_BY", trip.plannedEnd(), returnBy));
            // Q88-9: `at` is the reminder in force, so it changes every 15 minutes of overtime.
            ReturnTiming.currentOvertimeReminder(now, returnBy)
                    .ifPresent(reminder ->
                            warnings.add(
                                    new TripView.Warning("OVERTIME_RUNNING", reminder, returnBy)));
        }
        return new TripView(
                trip.id(),
                trip.bookingId(),
                trip.status().name(),
                identifier,
                trip.vehicleSwapped(),
                trip.startHubId(),
                trip.actualStart(),
                trip.plannedEnd(),
                returnBy,
                trip.actualEnd(),
                trip.endHubId(),
                List.copyOf(warnings));
    }
}
