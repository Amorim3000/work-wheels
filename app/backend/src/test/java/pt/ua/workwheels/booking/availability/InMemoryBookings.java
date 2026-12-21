package pt.ua.workwheels.booking.availability;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.CancelReason;
import pt.ua.workwheels.fleet.api.CandidateVehicle;

/**
 * The booking table as a list. It only has to agree with the SQL adapter on the reads that search
 * and creation use; {@link PostgresAvailabilityWorld} runs the same scenarios against the SQL.
 */
class InMemoryBookings implements BookingStore {
    private static final int PAGE = 20;
    final List<Booking> rows = new ArrayList<>();
    private final Function<UUID, CandidateVehicle> vehicles;

    /** How many instants the two candidate reads returned, to check that the reads are bounded. */
    int candidateReads;

    InMemoryBookings(Function<UUID, CandidateVehicle> vehicles) {
        this.vehicles = vehicles;
    }

    private Stream<Booking> blocking(UUID organizationId) {
        return rows.stream()
                .filter(b -> b.organizationId().equals(organizationId))
                .filter(b ->
                        b.status() == BookingStatus.CONFIRMED
                                || b.status() == BookingStatus.STARTED);
    }

    private static boolean meets(Instant start, Instant end, BookingInterval other) {
        return start.compareTo(other.end()) < 0 && end.compareTo(other.start()) > 0;
    }

    @Override
    public Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId, List<UUID> vehicleIds, BookingInterval blocked) {
        return overlappingBlockedByVehicle(organizationId, vehicleIds, blocked, null);
    }

    @Override
    public Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId,
            List<UUID> vehicleIds,
            BookingInterval blocked,
            UUID excludedBookingId) {
        return blocking(organizationId)
                .filter(b -> !b.id().equals(excludedBookingId))
                .filter(b -> vehicleIds.contains(b.vehicleId()))
                .filter(b -> meets(b.startAt(), b.blockedUntil(), blocked))
                .collect(
                        Collectors.groupingBy(
                                Booking::vehicleId,
                                Collectors.mapping(
                                        b -> BookingInterval.of(b.startAt(), b.blockedUntil()),
                                        Collectors.toList())));
    }

    @Override
    public Map<UUID, Availability.PreviousBookingFacts> previousBookingByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start) {
        return previousBookingByVehicle(organizationId, vehicleIds, start, null);
    }

    @Override
    public Map<UUID, Availability.PreviousBookingFacts> previousBookingByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start, UUID excludedBookingId) {
        return blocking(organizationId)
                .filter(b -> !b.id().equals(excludedBookingId))
                .filter(b -> vehicleIds.contains(b.vehicleId()))
                .filter(b -> !b.blockedUntil().isAfter(start))
                .collect(
                        Collectors.toMap(
                                Booking::vehicleId,
                                b ->
                                        new Availability.PreviousBookingFacts(
                                                b.endAt(), b.blockedUntil()),
                                (a, b) -> a.blockedUntil().isAfter(b.blockedUntil()) ? a : b));
    }

    @Override
    public List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage) {
        return overlappingQuotaIntervals(organizationId, departmentId, usage, null);
    }

    @Override
    public List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage, UUID excludedBookingId) {
        return blocking(organizationId)
                .filter(b -> !b.id().equals(excludedBookingId))
                .filter(b -> b.departmentId().equals(departmentId))
                .filter(b -> meets(b.startAt(), b.quotaEnd(), usage))
                .map(b -> BookingInterval.of(b.startAt(), b.quotaEnd()))
                .toList();
    }

    @Override
    public List<Instant> distinctBlockedUntilCandidates(
            UUID organizationId, UUID hubId, String type, Instant after, Instant horizon) {
        return page(
                blocking(organizationId)
                        .filter(b -> {
                            CandidateVehicle v = vehicles.apply(b.vehicleId());
                            return hubId.equals(v.currentHubId())
                                    && v.type().equals(type)
                                    && v.active()
                                    && !v.relocating()
                                    && List.of("AVAILABLE", "RESERVED").contains(v.state());
                        })
                        .map(Booking::blockedUntil),
                after,
                horizon);
    }

    @Override
    public List<Instant> distinctQuotaEndCandidates(
            UUID organizationId, UUID departmentId, Instant after, Instant horizon) {
        return page(
                blocking(organizationId)
                        .filter(b -> b.departmentId().equals(departmentId))
                        .map(Booking::quotaEnd),
                after,
                horizon);
    }

    private List<Instant> page(Stream<Instant> instants, Instant after, Instant horizon) {
        candidateReads++;
        return instants.filter(i -> i.isAfter(after) && !i.isAfter(horizon))
                .distinct()
                .sorted()
                .limit(PAGE)
                .toList();
    }

    @Override
    public InsertOutcome insertWithSavepoint(Booking booking) {
        if (hasVisibleOverlap(
                booking.vehicleId(),
                BookingInterval.of(booking.startAt(), booking.blockedUntil()))) {
            return InsertOutcome.EXCLUSION_CONFLICT;
        }
        rows.add(booking);
        return InsertOutcome.INSERTED;
    }

    @Override
    public boolean hasVisibleOverlap(UUID vehicleId, BookingInterval blocked) {
        return rows.stream()
                .filter(b -> b.vehicleId().equals(vehicleId))
                .filter(b ->
                        b.status() == BookingStatus.CONFIRMED
                                || b.status() == BookingStatus.STARTED)
                .anyMatch(b -> meets(b.startAt(), b.blockedUntil(), blocked));
    }

    @Override
    public void setLocalLockTimeoutMillis(long millis) {
        // One thread: there is nothing to wait for.
    }

    @Override
    public Optional<Booking> findByIdempotencyKey(
            UUID organizationId, String subject, String clientRequestId) {
        return Optional.empty();
    }

    // The rest of the port serves other use cases; a call from search or creation is a mistake.

    private static UnsupportedOperationException unused() {
        return new UnsupportedOperationException("not part of search or creation");
    }

    @Override
    public Optional<Booking> findByIdForOwner(UUID id, String subject) {
        throw unused();
    }

    @Override
    public List<Booking> listMine(
            UUID organizationId, String subject, BookingStatus status, int limit, int offset) {
        throw unused();
    }

    @Override
    public long countMine(UUID organizationId, String subject, BookingStatus status) {
        throw unused();
    }

    @Override
    public List<Booking> upcomingMine(UUID organizationId, String subject, Instant now, int limit) {
        throw unused();
    }

    @Override
    public boolean hasActiveTrip(String subject) {
        throw unused();
    }

    @Override
    public int releaseQuotaAtReturn(UUID bookingId, Instant actualEnd) {
        throw unused();
    }

    @Override
    public List<Booking> lockConfirmedForSubject(String subject) {
        throw unused();
    }

    @Override
    public int cancelConfirmed(UUID bookingId, CancelReason reason, Instant now) {
        throw unused();
    }

    @Override
    public boolean hasOpenConfirmedBooking(UUID vehicleId, Instant now) {
        throw unused();
    }

    @Override
    public Optional<Booking> lockByIdForOwner(UUID id, String subject) {
        throw unused();
    }

    @Override
    public boolean rescheduleWithSavepoint(Booking changed) {
        throw unused();
    }

    @Override
    public boolean hasVisibleOverlapExcept(
            UUID vehicleId, BookingInterval blocked, UUID excludedBookingId) {
        throw unused();
    }

    @Override
    public boolean hasUnfinishedBooking(UUID vehicleId, Instant now) {
        throw unused();
    }

    @Override
    public Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf) {
        throw unused();
    }

    @Override
    public Optional<Booking> lockByIdForUpdate(UUID bookingId) {
        throw unused();
    }

    @Override
    public List<Booking> lockConfirmedForVehicle(
            UUID organizationId, UUID vehicleId, Instant after) {
        throw unused();
    }

    @Override
    public List<UUID> confirmedBookingIdsForVehicle(
            UUID organizationId, UUID vehicleId, Instant after) {
        throw unused();
    }

    @Override
    public boolean updateVehicleWithSavepoint(UUID bookingId, UUID newVehicleId) {
        throw unused();
    }

    @Override
    public List<ReassignableBooking> findWithdrawnConfirmedBookings(
            Instant now, Instant afterStart, UUID afterId) {
        throw unused();
    }

    @Override
    public Set<UUID> withdrawnBookingIds(
            UUID organizationId, String subject, Collection<UUID> bookingIds) {
        return Set.of();
    }
}
