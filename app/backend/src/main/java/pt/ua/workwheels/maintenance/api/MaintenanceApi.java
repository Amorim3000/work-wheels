package pt.ua.workwheels.maintenance.api;

import java.util.UUID;

/**
 * The only way other modules reach maintenance. Opening tickets from telemetry (WW-28) and employee
 * reports (WW-32) will be added here when those stories need it.
 */
public interface MaintenanceApi {
    /**
     * True while the vehicle has an unresolved blocking ticket: trip end (WW-88) uses it to decide
     * whether the vehicle goes to maintenance after the return, and ticket resolution (WW-35) uses
     * it before releasing the vehicle (BR18).
     */
    boolean hasUnresolvedBlockingTicket(UUID vehicleId);
}
