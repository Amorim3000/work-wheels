package pt.ua.workwheels.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.CancelReason;

public interface BookingStore {
    enum InsertOutcome {
        INSERTED,
        EXCLUSION_CONFLICT,
        IDEMPOTENCY_CONFLICT
    }

    record ReassignableBooking(UUID id, UUID organizationId, Instant startAt) {}

    void setLocalLockTimeoutMillis(long millis);

    Optional<Booking> findByIdempotencyKey(
            UUID organizationId, String subject, String clientRequestId);

    InsertOutcome insertWithSavepoint(Booking booking);

    boolean hasVisibleOverlap(UUID vehicleId, BookingInterval blocked);

    boolean hasVisibleOverlapExcept(
            UUID vehicleId, BookingInterval blocked, UUID excludedBookingId);

    Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId, List<UUID> vehicleIds, BookingInterval blocked);

    Map<UUID, Availability.PreviousBookingFacts> previousBookingByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start);

    List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage);

    /** The same three reads without one booking: a change never conflicts with itself. */
    Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId,
            List<UUID> vehicleIds,
            BookingInterval blocked,
            UUID excludedBookingId);

    Map<UUID, Availability.PreviousBookingFacts> previousBookingByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start, UUID excludedBookingId);

    List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage, UUID excludedBookingId);

    Optional<Booking> findByIdForOwner(UUID id, String subject);

    List<Booking> listMine(
            UUID organizationId, String subject, BookingStatus status, int limit, int offset);

    long countMine(UUID organizationId, String subject, BookingStatus status);

    /**
     * WW-89: the owner's {@code CONFIRMED} bookings that start after {@code now}, soonest first.
     */
    List<Booking> upcomingMine(UUID organizationId, String subject, Instant now, int limit);

    boolean hasActiveTrip(String subject);

    List<Booking> lockConfirmedForSubject(String subject);

    int cancelConfirmed(UUID bookingId, CancelReason reason, Instant now);

    /** Locks one booking of this owner; empty for an unknown id and for anyone else's (AC4). */
    Optional<Booking> lockByIdForOwner(UUID id, String subject);

    /**
     * True while some CONFIRMED booking of the vehicle has reached its start: it owns a RESERVED.
     */
    boolean hasOpenConfirmedBooking(UUID vehicleId, Instant now);

    /** WW-31 change, in a savepoint; false when the exclusion constraint refused the new row. */
    boolean rescheduleWithSavepoint(Booking changed);

    boolean hasUnfinishedBooking(UUID vehicleId, Instant now);

    Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf);

    Optional<Booking> lockByIdForUpdate(UUID bookingId);

    /** Frees counted quota on an early completed return without changing vehicle blocking time. */
    int releaseQuotaAtReturn(UUID bookingId, Instant actualEnd);

    /** Locks current confirmed bookings of one vehicle in ascending booking id order. */
    List<Booking> lockConfirmedForVehicle(UUID organizationId, UUID vehicleId, Instant after);

    /** Read-only snapshot used after vehicle locks to detect bookings created during locking. */
    List<UUID> confirmedBookingIdsForVehicle(UUID organizationId, UUID vehicleId, Instant after);

    boolean updateVehicleWithSavepoint(UUID bookingId, UUID newVehicleId);

    List<ReassignableBooking> findWithdrawnConfirmedBookings(
            Instant now, Instant afterStart, UUID afterId);

    /**
     * Read-time warning (XD-11/RQ-05): which of the caller's CONFIRMED bookings are still on a
     * withdrawn vehicle. Never stored; one query, so a list read has no per-booking N+1.
     */
    Set<UUID> withdrawnBookingIds(UUID organizationId, String subject, Collection<UUID> bookingIds);

    List<Instant> distinctBlockedUntilCandidates(
            UUID organizationId, UUID hubId, String type, Instant after, Instant horizon);

    List<Instant> distinctQuotaEndCandidates(
            UUID organizationId, UUID departmentId, Instant after, Instant horizon);
}
