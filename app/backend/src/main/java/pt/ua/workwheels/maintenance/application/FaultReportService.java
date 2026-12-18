package pt.ua.workwheels.maintenance.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVehicleNotFoundException;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.telemetry.api.FaultCategories;

/**
 * WW-32: an employee reports a fault on a vehicle of their organization. The report becomes a
 * maintenance ticket through {@link TicketService#open}, so it follows the same rules as an
 * operator's or telemetry's ticket: one unresolved ticket per vehicle and category (BR6, AC5), the
 * SLA deadline, and the block taken in the same transaction under the vehicle lock (E6). A blocking
 * category takes an available vehicle out of service; a vehicle in use stays in use, so a trip is
 * not interrupted (D-04, AC3). Severity comes from the fault catalogue and priority from {@link
 * FaultPriority}; the employee chooses neither.
 *
 * <p>A vehicle outside the caller's organization is answered exactly like a vehicle that does not
 * exist (AC6), so a report cannot be used to learn about other organizations' fleets.
 */
public class FaultReportService {
    /** The longest note kept; the ticket description adds a short prefix to it. */
    public static final int MAX_NOTE = 1000;

    private final FleetApi fleet;
    private final TicketService tickets;

    public FaultReportService(FleetApi fleet, TicketService tickets) {
        this.fleet = fleet;
        this.tickets = tickets;
    }

    public FaultReportResult report(FaultReportCommand command) {
        validate(command);
        String identifier = command.vehicleIdentifier().strip();
        VehicleRef ref =
                fleet.findByIdentifier(identifier).orElseThrow(TicketVehicleNotFoundException::new);
        requireOwnOrganization(ref);
        OpenResult result =
                tickets.open(
                        new OpenTicketCommand(
                                ref.id(),
                                "REPAIR",
                                FaultPriority.forCategory(command.faultCategory()),
                                FaultCategories.isBlockingCategory(command.faultCategory()),
                                command.faultCategory(),
                                description(command.note()),
                                command.reporter()));
        return new FaultReportResult(
                result.ticket(), ref.identifier(), result.created(), result.escalated());
    }

    /**
     * The fleet lookup reads every organization; the caller may report only their own. The open
     * then reads the vehicle again under the lock with the caller's own scope, so a vehicle moved
     * to another organization in between is not found either.
     */
    private void requireOwnOrganization(VehicleRef ref) {
        TenantContext.Scope scope = TenantContext.current();
        if (scope == null) {
            throw new TicketVehicleNotFoundException();
        }
        if (scope.allOrganizations()) {
            return;
        }
        VehicleSnapshot vehicle =
                fleet.findById(ref.id()).orElseThrow(TicketVehicleNotFoundException::new);
        if (!Objects.equals(vehicle.organizationId(), scope.organizationId())) {
            throw new TicketVehicleNotFoundException();
        }
    }

    private static void validate(FaultReportCommand command) {
        List<FieldError> errors = new ArrayList<>();
        if (command.vehicleIdentifier() == null || command.vehicleIdentifier().isBlank()) {
            errors.add(new FieldError("vehicleIdentifier", "must not be blank"));
        }
        if (!FaultCategories.isKnownCategory(command.faultCategory())) {
            errors.add(new FieldError("faultCategory", "must be a catalogue category"));
        }
        if (command.note() != null && command.note().strip().length() > MAX_NOTE) {
            errors.add(new FieldError("note", "must be at most " + MAX_NOTE + " characters"));
        }
        if (!errors.isEmpty()) {
            throw new TicketValidationException(errors);
        }
    }

    static String description(String note) {
        if (note == null || note.isBlank()) {
            return "Reported by an employee, with no note.";
        }
        return "Reported by an employee: " + note.strip();
    }
}
