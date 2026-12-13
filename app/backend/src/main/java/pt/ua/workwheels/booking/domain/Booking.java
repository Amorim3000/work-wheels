package pt.ua.workwheels.booking.domain;

import java.time.Instant;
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
        long version) {}
