package pt.ua.workwheels.fleet.api;

/**
 * Read-only view of the whole fleet for dashboards (WW-26, reporting). Unlike {@link FleetApi} it
 * runs in the caller's tenant scope, so row-level security decides which vehicles are seen, and it
 * has no write operation.
 */
public interface FleetInventoryQuery {
    /**
     * Every vehicle visible to the caller, read with one statement so that each vehicle appears
     * exactly once with its committed state, plus the lifecycle states and vehicle types in the
     * fleet's own order.
     */
    FleetInventory inventory();
}
