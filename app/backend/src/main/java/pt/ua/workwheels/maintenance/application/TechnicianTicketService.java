package pt.ua.workwheels.maintenance.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketOrder;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.telemetry.api.FaultCategories;
import pt.ua.workwheels.telemetry.api.FaultCategory;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * WW-34: a technician's own work. The caller's subject is the only filter, so a technician can
 * neither list nor open another technician's ticket (BR17); anything that is not theirs is "not
 * found", the same answer as an id that does not exist.
 */
public class TechnicianTicketService {
    private final TicketRepository tickets;
    private final FleetApi fleet;
    private final LatestTelemetryQuery telemetry;
    private final Clock clock;
    private final Duration staleAfter;

    public TechnicianTicketService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            Duration staleAfter) {
        this.tickets = tickets;
        this.fleet = fleet;
        this.telemetry = telemetry;
        this.clock = clock;
        this.staleAfter = staleAfter;
    }

    /** Unresolved tickets assigned to {@code subject}, most urgent first (BR16). */
    public List<TechnicianTicketView> list(String subject) {
        Instant now = clock.instant();
        List<Ticket> mine = new ArrayList<>(tickets.findUnresolvedAssignedTo(subject));
        mine.sort(TicketOrder.forTechnician());
        Map<UUID, Optional<VehicleSnapshot>> vehicles = new HashMap<>();
        Map<UUID, Optional<LatestTelemetry>> reports = new HashMap<>();
        return mine.stream()
                .map(t ->
                        new TechnicianTicketView(
                                t,
                                vehicles.computeIfAbsent(t.vehicleId(), fleet::findById)
                                        .map(VehicleSnapshot::identifier)
                                        .orElse(null),
                                reports.computeIfAbsent(t.vehicleId(), telemetry::findByVehicleId)
                                        .map(LatestTelemetry::hubId)
                                        .orElse(null),
                                Duration.between(now, t.deadline())))
                .toList();
    }

    /**
     * @throws TicketNotFoundException when it does not exist or is not assigned to {@code subject}
     */
    public TechnicianTicketDetail detail(UUID ticketId, String subject) {
        Ticket ticket =
                tickets.findById(ticketId)
                        .filter(t -> subject != null && subject.equals(t.assigneeSubject()))
                        .orElseThrow(TicketNotFoundException::new);
        Instant now = clock.instant();
        String identifier =
                fleet.findById(ticket.vehicleId()).map(VehicleSnapshot::identifier).orElse(null);
        Optional<LatestTelemetry> latest = telemetry.findByVehicleId(ticket.vehicleId());
        List<TechnicianTicketDetail.Fault> faults =
                latest.map(l -> faults(l.faultCodes())).orElse(List.of());
        TechnicianTicketDetail.Battery battery = latest.map(l -> battery(l, now)).orElse(null);
        return new TechnicianTicketDetail(
                ticket,
                identifier,
                latest.map(LatestTelemetry::hubId).orElse(null),
                faults,
                battery,
                Duration.between(now, ticket.deadline()));
    }

    private static List<TechnicianTicketDetail.Fault> faults(List<String> codes) {
        return codes.stream()
                .map(code -> {
                    FaultCategory category = FaultCategories.forCode(code);
                    return new TechnicianTicketDetail.Fault(
                            code, category.category(), category.blocking());
                })
                .toList();
    }

    /**
     * BR5: the age is always given; older than the limit means stale, equal to it is still fresh.
     */
    private TechnicianTicketDetail.Battery battery(LatestTelemetry latest, Instant now) {
        Duration age = Duration.between(latest.observedAt(), now);
        return new TechnicianTicketDetail.Battery(
                latest.batteryPercent(), latest.observedAt(), age, age.compareTo(staleAfter) > 0);
    }
}
