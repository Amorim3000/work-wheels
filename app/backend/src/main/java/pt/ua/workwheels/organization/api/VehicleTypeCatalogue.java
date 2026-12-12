package pt.ua.workwheels.organization.api;

import java.util.Set;

/**
 * Port declared by organization and implemented by fleet (dependency inversion, as {@link
 * HubOccupancy}): the vehicle types the fleet knows. Organization validates restrictions and
 * resolves eligibility against it and never keeps its own list, so there is one catalogue (the
 * fleet's {@code VehicleType}, values still proposed, not confirmed by the PO). Type names are the
 * fleet's enum names.
 */
public interface VehicleTypeCatalogue {
    Set<String> vehicleTypes();
}
