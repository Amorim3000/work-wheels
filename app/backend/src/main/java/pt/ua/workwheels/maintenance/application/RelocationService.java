package pt.ua.workwheels.maintenance.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.RelocationAssessment;
import pt.ua.workwheels.fleet.api.RelocationRefusedException;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.fleet.api.VehiclePlacement;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.api.VehicleBookingsQuery;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.RelocationAlreadyOpenException;
import pt.ua.workwheels.maintenance.domain.RelocationRoute;
import pt.ua.workwheels.maintenance.domain.RelocationRouteRepository;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.VehicleHasBookingsException;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;

/**
 * WW-33: opens relocations and applies their effect on the vehicle when the technician starts and
 * completes them. A relocation is a WW-116 ticket of kind {@code RELOCATION} plus its route;
 * status, assignment and history are the ticket's own.
 *
 * <p>Locks (XD-17): the vehicle's maintenance lock, then the ticket, then the vehicle row, then (on
 * arrival only) the destination hub. Fleet owns every vehicle write; this service never writes it
 * directly. Relocation changes neither the fleet size nor the hubs' capacity, so BR23 is not
 * involved; BR11 is checked on arrival, and no place is reserved before that (Q4).
 */
public class RelocationService implements TicketKindEffects {
    private static final String CATEGORY = TicketKind.RELOCATION.name();

    private final TicketRepository tickets;
    private final RelocationRouteRepository routes;
    private final VehicleHubs vehicleHubs;
    private final Hubs hubs;
    private final FleetApi fleet;
    private final Optional<VehicleBookingsQuery> bookings;
    private final Clock clock;
    private final SlaPolicy sla;

    public RelocationService(
            TicketRepository tickets,
            RelocationRouteRepository routes,
            VehicleHubs vehicleHubs,
            Hubs hubs,
            FleetApi fleet,
            Optional<VehicleBookingsQuery> bookings,
            Clock clock,
            SlaPolicy sla) {
        this.tickets = tickets;
        this.routes = routes;
        this.vehicleHubs = vehicleHubs;
        this.hubs = hubs;
        this.fleet = fleet;
        this.bookings = bookings;
        this.clock = clock;
        this.sla = sla;
    }

    /**
     * Ticket and route in one transaction. Order of the refusals: invalid fields, unknown vehicle
     * or hub, another unresolved relocation (the same route is answered with the existing one, even
     * after the vehicle left the origin), then whether the vehicle can be relocated now.
     */
    public RelocationResult create(CreateRelocationCommand command) {
        validate(command);
        return tickets.withVehicleLock(command.vehicleId(), () -> createLocked(command));
    }

    private RelocationResult createLocked(CreateRelocationCommand command) {
        RelocationAssessment vehicle =
                vehicleHubs.assessRelocation(
                        command.vehicleId(), command.originHubId(), command.destinationHubId());
        Optional<Ticket> open = tickets.findUnresolved(command.vehicleId(), CATEGORY);
        if (open.isPresent()) {
            // A relocation ticket opened before WW-33 has no route: it is another relocation.
            RelocationRoute route =
                    routes.findByTicketId(open.get().id())
                            .filter(r ->
                                    r.sameAs(command.originHubId(), command.destinationHubId()))
                            .orElseThrow(RelocationAlreadyOpenException::new);
            return new RelocationResult(view(open.get(), route), false);
        }
        vehicle.refusal()
                .ifPresent(outcome -> {
                    throw new RelocationRefusedException(outcome);
                });
        Ticket ticket = tickets.insert(ticket(command, vehicle.organizationId()));
        RelocationRoute route =
                new RelocationRoute(
                        ticket.id(),
                        vehicle.organizationId(),
                        command.originHubId(),
                        command.destinationHubId());
        routes.insert(route);
        return new RelocationResult(view(ticket, route), true);
    }

    /**
     * @param technician null for the fleet manager, who sees every relocation; otherwise only the
     *     technician the ticket is assigned to sees it, resolved or not
     * @throws TicketNotFoundException when it does not exist or is not visible to the caller
     */
    public RelocationView find(UUID ticketId, String technician) {
        Ticket ticket =
                tickets.findById(ticketId)
                        .filter(t -> technician == null || t.isAssignedTo(technician))
                        .orElseThrow(TicketNotFoundException::new);
        return routes.findByTicketId(ticketId)
                .map(route -> view(ticket, route))
                .orElseThrow(TicketNotFoundException::new);
    }

    /**
     * The vehicle leaves the origin and is in transit. Bookings are read after fleet locked the
     * vehicle row. A relocation ticket without a route (opened before WW-33) has no vehicle effect.
     */
    @Override
    public void onStart(Ticket ticket) {
        routeOf(ticket)
                .ifPresent(route -> {
                    vehicleHubs.startRelocation(
                            ticket.vehicleId(), route.originHubId(), route.destinationHubId());
                    if (bookings.map(b -> b.hasUnfinishedBooking(ticket.vehicleId()))
                            .orElse(false)) {
                        throw new VehicleHasBookingsException();
                    }
                });
    }

    /** The vehicle arrives; refused (the ticket stays in progress) while the hub is full. */
    @Override
    public void onResolve(Ticket ticket) {
        routeOf(ticket)
                .ifPresent(route ->
                        vehicleHubs.completeRelocation(
                                ticket.vehicleId(), route.destinationHubId()));
    }

    private Optional<RelocationRoute> routeOf(Ticket ticket) {
        return ticket.kind() == TicketKind.RELOCATION
                ? routes.findByTicketId(ticket.id())
                : Optional.empty();
    }

    private void validate(CreateRelocationCommand command) {
        List<FieldError> errors = new ArrayList<>();
        if (command.vehicleId() == null) {
            errors.add(new FieldError("vehicleId", "must be given"));
        }
        if (command.originHubId() == null) {
            errors.add(new FieldError("originHubId", "must be given"));
        }
        if (command.destinationHubId() == null) {
            errors.add(new FieldError("destinationHubId", "must be given"));
        } else if (command.destinationHubId().equals(command.originHubId())) {
            errors.add(new FieldError("destinationHubId", "must differ from the origin hub"));
        }
        try {
            ticket(command, null); // only to collect the ticket's own field errors
        } catch (TicketValidationException e) {
            errors.addAll(e.fields());
        }
        if (!errors.isEmpty()) {
            throw new TicketValidationException(errors);
        }
    }

    /** Never blocking (Q7): a relocation does not take the vehicle out of service. */
    private Ticket ticket(CreateRelocationCommand command, UUID organizationId) {
        return Ticket.open(
                command.vehicleId(),
                organizationId,
                CATEGORY,
                command.priority(),
                false,
                CATEGORY,
                command.description(),
                command.createdBy(),
                clock.instant(),
                sla);
    }

    private RelocationView view(Ticket ticket, RelocationRoute route) {
        Optional<VehiclePlacement> placement = vehicleHubs.placement(ticket.vehicleId());
        return new RelocationView(
                ticket,
                route,
                fleet.findById(ticket.vehicleId()).map(VehicleSnapshot::identifier).orElse(null),
                name(route.originHubId()),
                name(route.destinationHubId()),
                placement.map(VehiclePlacement::currentHubId).orElse(null),
                placement.map(VehiclePlacement::currentHubName).orElse(null));
    }

    private String name(UUID hubId) {
        return hubs.find(hubId).map(HubView::name).orElse(null);
    }
}
