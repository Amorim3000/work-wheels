package pt.ua.workwheels.booking.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Booking(
        UUID id,
        UUID organizationId,
        UUID departmentId,
        String subject,
        UUID hubId,
        UUID destinationHubId,
        UUID vehicleId,
        String vehicleIdentifier,
        String vehicleType,
        BookingStatus status,
        CancelReason cancelReason,
        Instant startAt,
        Instant endAt,
        Instant quotaEnd,
        Instant blockedUntil,
        Instant noShowDeadline,
        long rulesVersion,
        int maxDurationMin,
        int minBatteryPercent,
        int noShowMin,
        long depositCents,
        String depositCurrency,
        String clientRequestId,
        String requestFingerprint,
        Instant createdAt,
        Instant statusChangedAt,
        long version) {

    public Booking cancel(Instant now, CancelReason reason) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(reason, "reason");
        requireConfirmed("cancel");
        return new Booking(
                id,
                organizationId,
                departmentId,
                subject,
                hubId,
                destinationHubId,
                vehicleId,
                vehicleIdentifier,
                vehicleType,
                BookingStatus.CANCELLED,
                reason,
                startAt,
                endAt,
                quotaEnd,
                blockedUntil,
                noShowDeadline,
                rulesVersion,
                maxDurationMin,
                minBatteryPercent,
                noShowMin,
                depositCents,
                depositCurrency,
                clientRequestId,
                requestFingerprint,
                createdAt,
                now,
                Math.incrementExact(version));
    }

    /** The values a booking is admitted under; a successful change takes them again (D-09). */
    public record Terms(
            long rulesVersion,
            int maxDurationMin,
            int minBatteryPercent,
            int noShowMin,
            long depositCents,
            String depositCurrency) {}

    /**
     * WW-31: the same booking on a new interval, possibly on an equivalent vehicle. Identity,
     * owner, department, hub and type never change, and it counts as one version.
     */
    public Booking reschedule(
            UUID chosenVehicleId,
            String chosenVehicleIdentifier,
            BookingInterval usage,
            Instant newBlockedUntil,
            Instant newNoShowDeadline,
            Terms terms) {
        Objects.requireNonNull(chosenVehicleId, "chosenVehicleId");
        Objects.requireNonNull(usage, "usage");
        Objects.requireNonNull(terms, "terms");
        requireConfirmed("reschedule");
        if (newBlockedUntil.isBefore(usage.end())) {
            throw new IllegalArgumentException("turnaround cannot be negative");
        }
        return new Booking(
                id,
                organizationId,
                departmentId,
                subject,
                hubId,
                destinationHubId,
                chosenVehicleId,
                chosenVehicleIdentifier,
                vehicleType,
                status,
                cancelReason,
                usage.start(),
                usage.end(),
                usage.end(),
                newBlockedUntil,
                newNoShowDeadline,
                terms.rulesVersion(),
                terms.maxDurationMin(),
                terms.minBatteryPercent(),
                terms.noShowMin(),
                terms.depositCents(),
                terms.depositCurrency(),
                clientRequestId,
                requestFingerprint,
                createdAt,
                statusChangedAt,
                Math.incrementExact(version));
    }

    public Booking swapVehicle(
            UUID replacementId, String replacementIdentifier, String replacementType) {
        Objects.requireNonNull(replacementId, "replacementId");
        Objects.requireNonNull(replacementIdentifier, "replacementIdentifier");
        Objects.requireNonNull(replacementType, "replacementType");
        requireConfirmed("swap vehicle");
        if (replacementIdentifier.isBlank() || replacementType.isBlank()) {
            throw new IllegalArgumentException(
                    "replacement vehicle identifier and type are required");
        }
        if (vehicleId.equals(replacementId)) {
            throw new IllegalArgumentException(
                    "replacement vehicle must differ from the current vehicle");
        }
        if (!vehicleType.equals(replacementType)) {
            throw new IllegalArgumentException(
                    "replacement vehicle type must match the booking type");
        }
        return new Booking(
                id,
                organizationId,
                departmentId,
                subject,
                hubId,
                destinationHubId,
                replacementId,
                replacementIdentifier,
                replacementType,
                status,
                cancelReason,
                startAt,
                endAt,
                quotaEnd,
                blockedUntil,
                noShowDeadline,
                rulesVersion,
                maxDurationMin,
                minBatteryPercent,
                noShowMin,
                depositCents,
                depositCurrency,
                clientRequestId,
                requestFingerprint,
                createdAt,
                statusChangedAt,
                Math.incrementExact(version));
    }

    private void requireConfirmed(String operation) {
        if (status != BookingStatus.CONFIRMED) {
            throw new IllegalStateException(
                    "cannot " + operation + " a booking in " + status + " state");
        }
    }
}
