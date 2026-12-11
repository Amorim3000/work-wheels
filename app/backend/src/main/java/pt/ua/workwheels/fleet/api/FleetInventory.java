package pt.ua.workwheels.fleet.api;

import java.util.List;

/**
 * A snapshot of the fleet: the lifecycle states and types the fleet knows (in its own order, so a
 * reader can show a zero for an empty one) and one entry per vehicle.
 */
public record FleetInventory(
        List<String> states, List<String> types, List<InventoryVehicle> vehicles) {
    public FleetInventory {
        states = List.copyOf(states);
        types = List.copyOf(types);
        vehicles = List.copyOf(vehicles);
    }
}
