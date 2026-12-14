package pt.ua.workwheels.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;

public interface BookingStore {
    enum InsertOutcome {
        INSERTED,
        EXCLUSION_CONFLICT,
        IDEMPOTENCY_CONFLICT
    }

    record ReassignableBooking(UUID id, UUID organizationId) {}

    void setLocalLockTimeoutMillis(long millis);

    Optional<Booking> findByIdempotencyKey(
            UUID organizationId, String subject, String clientRequestId);

    InsertOutcome insertWithSavepoint(Booking booking);

    boolean hasVisibleOverlap(UUID vehicleId, BookingInterval blocked);

    Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId, List<UUID> vehicleIds, BookingInterval blocked);

    Map<UUID, Instant> previousBlockedUntilByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start);

    List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage);

    Optional<Booking> findByIdForOwner(UUID id, String subject);

    List<Booking> listMine(
            UUID organizationId, String subject, BookingStatus status, int limit, int offset);

    long countMine(UUID organizationId, String subject, BookingStatus status);

    boolean hasActiveTrip(String subject);

    int cancelAllWithoutTrip(String subject, Instant now);

    boolean hasUnfinishedBooking(UUID vehicleId, Instant now);

    Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf);

    Optional<Booking> lockByIdForUpdate(UUID bookingId);

    boolean updateVehicleWithSavepoint(UUID bookingId, UUID newVehicleId);

    List<ReassignableBooking> findWithdrawnConfirmedBookings(Instant now);

    /**
     * Read-time warning (XD-11/RQ-05): which of the caller's CONFIRMED bookings are still on a
     * withdrawn vehicle. Never stored; one query, so a list read has no per-booking N+1.
     */
    Set<UUID> withdrawnBookingIds(
            UUID organizationId, String subject, Collection<UUID> bookingIds);

    List<Instant> distinctBlockedUntilCandidates(
            UUID organizationId, UUID hubId, String type, Instant after, Instant horizon);

    List<Instant> distinctQuotaEndCandidates(
            UUID organizationId, UUID departmentId, Instant after, Instant horizon);
}
