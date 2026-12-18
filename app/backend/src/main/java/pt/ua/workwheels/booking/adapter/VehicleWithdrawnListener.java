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

    // Fleet publishes this event from its afterCommit synchronization. A transactional listener
    // would register after the publishing transaction has already committed and never run.
    @EventListener
    public void onVehicleWithdrawn(VehicleWithdrawn event) {
        if (event.organizationId() == null) {
            return;
        }
        sweep.runOnce();
    }
}
