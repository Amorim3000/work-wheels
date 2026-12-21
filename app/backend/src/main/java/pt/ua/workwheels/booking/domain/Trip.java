package pt.ua.workwheels.booking.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Trip lifecycle aggregate; STARTING and START_FAILED are operational attempts, not product trips.
 */
public record Trip(
        UUID id,
        UUID organizationId,
        UUID bookingId,
        String subject,
        UUID departmentId,
        UUID vehicleId,
        boolean vehicleSwapped,
        TripStatus status,
        Instant startRequestedAt,
        Instant actualStart,
        Instant plannedEnd,
        UUID startHubId,
        Instant actualEnd,
        UUID endHubId,
        Instant fullHubExtensionAt,
        boolean overdueExtensionUsed,
        boolean wasOverdue,
        String failureReason,
        long version) {
    public Trip {
        Objects.requireNonNull(id);
        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(subject);
        Objects.requireNonNull(departmentId);
        Objects.requireNonNull(vehicleId);
        Objects.requireNonNull(status);
        Objects.requireNonNull(startRequestedAt);
        if (version < 0) throw new IllegalArgumentException("version must be non-negative");
        if (status == TripStatus.IN_PROGRESS
                && (actualStart == null || plannedEnd == null || startHubId == null))
            throw new IllegalArgumentException("active trip needs start facts");
        if (status == TripStatus.COMPLETED
                && (actualEnd == null
                        || endHubId == null
                        || actualStart == null
                        || actualEnd.isBefore(actualStart)))
            throw new IllegalArgumentException("completed trip needs valid end facts");
        if (status == TripStatus.START_FAILED && (failureReason == null || failureReason.isBlank()))
            throw new IllegalArgumentException("failed start needs a reason");
        if (status != TripStatus.START_FAILED && failureReason != null)
            throw new IllegalArgumentException("failure reason only applies to failed starts");
    }

    public static Trip starting(
            UUID id,
            UUID organizationId,
            UUID bookingId,
            String subject,
            UUID departmentId,
            UUID vehicleId,
            Instant requestedAt) {
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                false,
                TripStatus.STARTING,
                requestedAt,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0);
    }

    public Trip activate(Instant now, Instant plannedEnd, UUID hubId, boolean depositSucceeded) {
        if (status != TripStatus.STARTING)
            throw new IllegalStateException("only a starting attempt can activate");
        if (!depositSucceeded)
            throw new IllegalStateException("deposit must be confirmed before activation");
        Objects.requireNonNull(now);
        Objects.requireNonNull(plannedEnd);
        Objects.requireNonNull(hubId);
        if (!plannedEnd.isAfter(now))
            throw new IllegalArgumentException("planned end must follow actual start");
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                vehicleSwapped,
                TripStatus.IN_PROGRESS,
                startRequestedAt,
                now,
                plannedEnd,
                hubId,
                null,
                null,
                fullHubExtensionAt,
                false,
                false,
                null,
                version + 1);
    }

    public Trip failStart(String reason) {
        if (status != TripStatus.STARTING)
            throw new IllegalStateException("only a starting attempt can fail");
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                vehicleSwapped,
                TripStatus.START_FAILED,
                startRequestedAt,
                null,
                null,
                null,
                null,
                null,
                fullHubExtensionAt,
                false,
                false,
                Objects.requireNonNull(reason),
                version + 1);
    }

    public Trip replaceVehicleBeforeActivation(UUID replacementVehicleId) {
        if (status != TripStatus.STARTING)
            throw new IllegalStateException("only a starting attempt can swap vehicles");
        Objects.requireNonNull(replacementVehicleId);
        if (replacementVehicleId.equals(vehicleId)) return this;
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                replacementVehicleId,
                true,
                status,
                startRequestedAt,
                actualStart,
                plannedEnd,
                startHubId,
                actualEnd,
                endHubId,
                fullHubExtensionAt,
                overdueExtensionUsed,
                wasOverdue,
                failureReason,
                version + 1);
    }

    public Trip extendAtFullHub(Instant now) {
        if (status != TripStatus.IN_PROGRESS && status != TripStatus.OVERDUE)
            throw new IllegalStateException("trip is not active");
        if (fullHubExtensionAt != null) return this;
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                vehicleSwapped,
                status,
                startRequestedAt,
                actualStart,
                plannedEnd,
                startHubId,
                actualEnd,
                endHubId,
                Objects.requireNonNull(now),
                overdueExtensionUsed,
                status == TripStatus.OVERDUE || wasOverdue,
                null,
                version + 1);
    }

    public Trip endAt(Instant now, UUID hubId) {
        if (status != TripStatus.IN_PROGRESS && status != TripStatus.OVERDUE)
            throw new IllegalStateException("trip is not active");
        Objects.requireNonNull(now);
        Objects.requireNonNull(hubId);
        if (now.isBefore(actualStart)) throw new IllegalArgumentException("end precedes start");
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                vehicleSwapped,
                TripStatus.COMPLETED,
                startRequestedAt,
                actualStart,
                plannedEnd,
                startHubId,
                now,
                hubId,
                fullHubExtensionAt,
                overdueExtensionUsed,
                status == TripStatus.OVERDUE || wasOverdue,
                null,
                version + 1);
    }

    public Trip markOverdue() {
        if (status == TripStatus.OVERDUE) return this;
        if (status != TripStatus.IN_PROGRESS)
            throw new IllegalStateException("trip is not in progress");
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                vehicleSwapped,
                TripStatus.OVERDUE,
                startRequestedAt,
                actualStart,
                plannedEnd,
                startHubId,
                actualEnd,
                endHubId,
                fullHubExtensionAt,
                overdueExtensionUsed,
                true,
                null,
                version + 1);
    }

    /**
     * WW-118 FR-006: the operator closes an overdue trip; the closing instant is its actual end
     * (Francisco, point 3), so the overtime and the history have an end.
     */
    public Trip closeAfterRecovery(Instant closedAt) {
        if (status == TripStatus.RECOVERED) return this;
        if (status != TripStatus.OVERDUE) throw new IllegalStateException("trip is not overdue");
        return new Trip(
                id,
                organizationId,
                bookingId,
                subject,
                departmentId,
                vehicleId,
                vehicleSwapped,
                TripStatus.RECOVERED,
                startRequestedAt,
                actualStart,
                plannedEnd,
                startHubId,
                closedAt,
                endHubId,
                fullHubExtensionAt,
                overdueExtensionUsed,
                true,
                null,
                version + 1);
    }

    public boolean isProductTrip() {
        return status == TripStatus.IN_PROGRESS
                || status == TripStatus.OVERDUE
                || status == TripStatus.COMPLETED
                || status == TripStatus.RECOVERED;
    }

    public boolean isActive() {
        return status == TripStatus.IN_PROGRESS || status == TripStatus.OVERDUE;
    }
}
