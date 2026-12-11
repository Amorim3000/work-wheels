package pt.ua.workwheels.reporting.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.support.TransactionOperations;
import pt.ua.workwheels.fleet.api.FleetInventory;
import pt.ua.workwheels.fleet.api.FleetInventoryQuery;
import pt.ua.workwheels.maintenance.api.TicketSummary;
import pt.ua.workwheels.maintenance.api.TicketSummaryQuery;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.reporting.domain.Client;
import pt.ua.workwheels.reporting.domain.DashboardFilter;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;
import pt.ua.workwheels.reporting.domain.FleetOverview;
import pt.ua.workwheels.reporting.domain.ShortagePolicy;
import pt.ua.workwheels.reporting.domain.UnknownClientException;
import pt.ua.workwheels.reporting.domain.VehicleFacts;

/**
 * WW-26 operator dashboard. Read-only and uncached (W26-D12): every call reads the committed rows
 * through the public read interfaces of fleet, maintenance and organization, in the caller's tenant
 * scope. The client list and the vehicles of one answer are read inside one read-only REPEATABLE
 * READ transaction (Jira AC5, review finding W26-F-12), so the whole answer is one snapshot of
 * committed rows: a change committed between the two reads is either wholly visible or not at all.
 */
public class FleetDashboardService {
    private final FleetInventoryQuery inventory;
    private final ClientDirectory directory;
    private final TicketSummaryQuery tickets;
    private final ShortagePolicy policy;
    private final Clock clock;
    private final TransactionOperations snapshot;

    /**
     * @param snapshot runs one answer's reads in one transaction; the configuration gives a
     *     read-only REPEATABLE READ one (the tenant scope is bound when it begins)
     */
    public FleetDashboardService(
            FleetInventoryQuery inventory,
            ClientDirectory directory,
            TicketSummaryQuery tickets,
            ShortagePolicy policy,
            Clock clock,
            TransactionOperations snapshot) {
        this.inventory = inventory;
        this.directory = directory;
        this.tickets = tickets;
        this.policy = policy;
        this.clock = clock;
        this.snapshot = snapshot;
    }

    /**
     * W26-D11: an unknown type is a validation error, a client id that names no client is not
     * found. A blank type means no type filter.
     */
    public FleetDashboard overview(UUID clientId, String type) {
        return snapshot.execute(status -> read(clientId, type));
    }

    private FleetDashboard read(UUID clientId, String type) {
        String typeFilter = type == null || type.isBlank() ? null : type.strip();
        List<Client> clients =
                directory.clients().stream().map(c -> new Client(c.id(), c.name())).toList();
        if (clientId != null && clients.stream().noneMatch(c -> c.id().equals(clientId))) {
            throw new UnknownClientException();
        }
        FleetInventory fleet = inventory.inventory();
        if (typeFilter != null && !fleet.types().contains(typeFilter)) {
            throw new DashboardValidationException("type", "must be one of " + fleet.types());
        }
        List<VehicleFacts> vehicles =
                fleet.vehicles().stream()
                        .map(v ->
                                new VehicleFacts(
                                        v.type(), v.state(), v.active(), v.organizationId()))
                        .toList();
        FleetOverview overview =
                FleetOverview.of(
                        fleet.states(),
                        fleet.types(),
                        vehicles,
                        clients,
                        new DashboardFilter(clientId, typeFilter),
                        policy);
        return new FleetDashboard(
                clock.instant(), overview, clients, fleet.types(), policy.threshold());
    }

    /** W26-D9: fleet-wide, not filtered, so it matches the ticket list it links to. */
    public TicketPanel tickets() {
        TicketSummary summary = tickets.summary();
        return new TicketPanel(
                clock.instant(), summary.open(), summary.unassigned(), summary.nearDeadline());
    }
}
