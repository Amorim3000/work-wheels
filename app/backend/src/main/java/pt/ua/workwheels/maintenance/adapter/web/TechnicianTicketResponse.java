package pt.ua.workwheels.maintenance.adapter.web;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pt.ua.workwheels.maintenance.application.TechnicianTicketDetail;
import pt.ua.workwheels.maintenance.application.TechnicianTicketView;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * The technician's list row ({@code faults} and {@code battery} are null there) and detail. {@code
 * hub} is the hub of the vehicle's latest telemetry, null when it never reported; {@code battery}
 * is null in the detail of such a vehicle.
 */
record TechnicianTicketResponse(
        UUID id,
        UUID vehicleId,
        String vehicleIdentifier,
        String hub,
        boolean locationStale,
        Long locationAgeSeconds,
        String kind,
        String priority,
        boolean blocking,
        String faultCategory,
        String description,
        String status,
        Instant createdAt,
        Instant deadline,
        long timeLeftSeconds,
        long version,
        List<FaultResponse> faults,
        BatteryResponse battery) {
    record FaultResponse(String code, String category, boolean blocking) {}

    record BatteryResponse(int percent, Instant observedAt, long ageSeconds, boolean stale) {}

    static TechnicianTicketResponse of(TechnicianTicketView view) {
        return build(
                view.ticket(),
                view.vehicleIdentifier(),
                view.hubId(),
                view.locationStale(),
                view.locationAge(),
                view.timeLeft().toSeconds(),
                null,
                null);
    }

    static TechnicianTicketResponse of(TechnicianTicketDetail detail) {
        return build(
                detail.ticket(),
                detail.vehicleIdentifier(),
                detail.hubId(),
                detail.locationStale(),
                detail.locationAge(),
                detail.timeLeft().toSeconds(),
                detail.faults().stream()
                        .map(f -> new FaultResponse(f.code(), f.category(), f.blocking()))
                        .toList(),
                detail.battery() == null
                        ? null
                        : new BatteryResponse(
                                detail.battery().percent(),
                                detail.battery().observedAt(),
                                detail.battery().age().toSeconds(),
                                detail.battery().stale()));
    }

    private static TechnicianTicketResponse build(
            Ticket t,
            String vehicleIdentifier,
            String hub,
            boolean locationStale,
            Duration locationAge,
            long timeLeftSeconds,
            List<FaultResponse> faults,
            BatteryResponse battery) {
        return new TechnicianTicketResponse(
                t.id(),
                t.vehicleId(),
                vehicleIdentifier,
                hub,
                locationStale,
                locationAge == null ? null : locationAge.toSeconds(),
                t.kind().name(),
                t.priority().name(),
                t.blocking(),
                t.faultCategory(),
                t.description(),
                t.status().name(),
                t.createdAt(),
                t.deadline(),
                timeLeftSeconds,
                t.version(),
                faults,
                battery);
    }
}
