package pt.ua.workwheels.maintenance.api;

/**
 * Read-only ticket counts for dashboards (WW-26, reporting), in the caller's tenant scope. Unlike
 * {@link MaintenanceApi} it never switches to the system scope.
 */
public interface TicketSummaryQuery {
    TicketSummary summary();
}
