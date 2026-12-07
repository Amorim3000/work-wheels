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
import pt.ua.workwheels.maintenance.domain.StaleReading;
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
    private final StaleReading staleReading;

    public TechnicianTicketService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            Duration staleAfter) {
        this(tickets, fleet, telemetry, clock, staleAfter, StaleReading.SHOW_FLAGGED);
    }

    public TechnicianTicketService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            Duration staleAfter,
            StaleReading staleReading) {
        this.staleReading = staleReading;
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
                .map(t -> {
                    Optional<LatestTelemetry> latest =
                            reports.computeIfAbsent(t.vehicleId(), telemetry::findByVehicleId);
                    Optional<LatestTelemetry> usable = usable(latest, now);
                    Duration age = usable.map(l -> ageOf(l, now)).orElse(null);
                    return new TechnicianTicketView(
                            t,
                            vehicles.computeIfAbsent(t.vehicleId(), fleet::findById)
                                    .map(VehicleSnapshot::identifier)
                                    .orElse(null),
                            usable.map(LatestTelemetry::hubId).orElse(null),
                            age,
                            isStale(age),
                            Duration.between(now, t.deadline()));
                })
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
        Optional<LatestTelemetry> usable = usable(latest, now);
        TechnicianTicketDetail.Battery battery = usable.map(l -> battery(l, now)).orElse(null);
        Duration age = usable.map(l -> ageOf(l, now)).orElse(null);
        return new TechnicianTicketDetail(
                ticket,
                identifier,
                usable.map(LatestTelemetry::hubId).orElse(null),
                age,
                isStale(age),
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
     * The age is the worse of two clocks: the device's {@code observedAt} (a buffered message is
     * old even if it was received just now) and the server's {@code receivedAt} (a device clock
     * that runs fast cannot make an old reading look fresh). It is never negative.
     */
    private static Duration ageOf(LatestTelemetry latest, Instant now) {
        Duration byDevice = Duration.between(latest.observedAt(), now);
        Duration byServer = Duration.between(latest.receivedAt(), now);
        Duration age = byDevice.compareTo(byServer) >= 0 ? byDevice : byServer;
        return age.isNegative() ? Duration.ZERO : age;
    }

    /**
     * D4: in {@code UNKNOWN} mode a stale reading is treated as if the vehicle had not reported.
     */
    private Optional<LatestTelemetry> usable(Optional<LatestTelemetry> latest, Instant now) {
        return staleReading == StaleReading.UNKNOWN
                ? latest.filter(l -> !isStale(ageOf(l, now)))
                : latest;
    }

    private boolean isStale(Duration age) {
        return age != null && age.compareTo(staleAfter) > 0;
    }

    private TechnicianTicketDetail.Battery battery(LatestTelemetry latest, Instant now) {
        Duration age = ageOf(latest, now);
        return new TechnicianTicketDetail.Battery(
                latest.batteryPercent(), latest.observedAt(), age, isStale(age));
    }
}
