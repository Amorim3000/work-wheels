package pt.ua.workwheels.reporting.domain;

import java.util.UUID;

/** Optional client and type filters; null means "all". */
public record DashboardFilter(UUID clientId, String type) {
    public static DashboardFilter none() {
        return new DashboardFilter(null, null);
    }

    boolean matches(VehicleFacts vehicle) {
        return (clientId == null || clientId.equals(vehicle.organizationId()))
                && (type == null || type.equals(vehicle.type()));
    }
}
