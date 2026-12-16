package pt.ua.workwheels.booking.adapter;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.booking.application.ReassignmentSweep;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;

@Component
public class VehicleWithdrawnListener {
    private final ReassignmentSweep sweep;

    public VehicleWithdrawnListener(ReassignmentSweep sweep) {
        this.sweep = sweep;
    }

    // Fleet publishes the event from its after-commit synchronization.
    @EventListener
    public void onVehicleWithdrawn(VehicleWithdrawn event) {
        if (event.organizationId() == null) {
            return;
        }
        sweep.runOnce();
    }
}
