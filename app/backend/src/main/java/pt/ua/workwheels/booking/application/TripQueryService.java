package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.api.CompletedTrips;
import pt.ua.workwheels.booking.api.OverdueCandidate;
import pt.ua.workwheels.booking.api.TransitionOutcome;
import pt.ua.workwheels.booking.api.TripFacts;
import pt.ua.workwheels.booking.api.TripHistoryPage;
import pt.ua.workwheels.booking.api.TripLifecycle;
import pt.ua.workwheels.booking.api.TripReads;
import pt.ua.workwheels.booking.api.TripView;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;

@Service
public class TripQueryService implements TripReads, TripLifecycle, CompletedTrips {
    private final TripStore trips;
    private final Clock clock;
    private final TripReadService views;

    public TripQueryService(TripStore trips, Clock clock, TripReadService views) {
        this.trips = trips;
        this.clock = clock;
        this.views = views;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TripFacts> activeTripOf(String subject) {
        return trips.findActiveBySubject(subject).map(TripQueryService::facts);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> productTripStatusOfBooking(UUID bookingId) {
        return trips.findByBooking(bookingId)
                .filter(Trip::isProductTrip)
                .map(t -> t.status().name());
    }

    @Override
    @Transactional(readOnly = true)
    public List<OverdueCandidate> overdueCandidates() {
        List<Trip> overdue = trips.findOverdue(clock.instant());
        var booked = trips.bookedDurations(overdue.stream().map(Trip::bookingId).toList());
        return overdue.stream()
                .map(t ->
                        new OverdueCandidate(
                                t.id(),
                                t.organizationId(),
                                t.plannedEnd(),
                                Math.toIntExact(booked.get(t.bookingId()).toMinutes()),
                                t.fullHubExtensionAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TripHistoryPage historyOf(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1..100");
        List<Trip> rows = trips.history(subject, cursorActualStart, cursorTripId, limit + 1);
        return new TripHistoryPage(
                rows.stream().limit(limit).map(TripQueryService::facts).toList(),
                rows.size() > limit);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TripView> activeTripViewOf(String subject) {
        return views.activeMine(subject);
    }

    @Override
    @Transactional(readOnly = true)
    public TripHistoryPage completedHistoryOf(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1..100");
        List<Trip> rows =
                trips.completedHistory(subject, cursorActualStart, cursorTripId, limit + 1);
        return new TripHistoryPage(
                rows.stream().limit(limit).map(TripQueryService::facts).toList(),
                rows.size() > limit);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public TransitionOutcome markOverdue(UUID tripId) {
        Optional<Trip> locked = trips.lockByIdForUpdate(tripId);
        if (locked.isEmpty()) return TransitionOutcome.NOT_ACTIVE;
        Trip trip = locked.get();
        if (trip.status() == TripStatus.OVERDUE) return TransitionOutcome.UNCHANGED;
        if (trip.status() != TripStatus.IN_PROGRESS) return TransitionOutcome.NOT_ACTIVE;
        trips.update(trip.markOverdue());
        return TransitionOutcome.TRANSITIONED;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public TransitionOutcome closeAfterRecovery(UUID tripId, Instant closedAt) {
        Optional<Trip> locked = trips.lockByIdForUpdate(tripId);
        if (locked.isEmpty()) return TransitionOutcome.NOT_ACTIVE;
        Trip trip = locked.get();
        if (trip.status() == TripStatus.RECOVERED) return TransitionOutcome.UNCHANGED;
        if (trip.status() != TripStatus.OVERDUE) return TransitionOutcome.NOT_ACTIVE;
        trips.update(trip.closeAfterRecovery(closedAt));
        return TransitionOutcome.TRANSITIONED;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompletedTrips.Fact> between(UUID organizationId, Instant from, Instant to) {
        return trips.completedBetween(organizationId, from, to).stream()
                .map(t ->
                        new CompletedTrips.Fact(
                                t.id(), t.departmentId(), t.actualStart(), t.actualEnd()))
                .toList();
    }

    private static TripFacts facts(Trip t) {
        return new TripFacts(
                t.id(),
                t.organizationId(),
                t.bookingId(),
                t.subject(),
                t.departmentId(),
                t.vehicleId(),
                t.status().name(),
                t.actualStart(),
                t.plannedEnd(),
                t.startHubId(),
                t.actualEnd(),
                t.endHubId(),
                t.fullHubExtensionAt());
    }
}
