package pt.ua.workwheels.booking.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import pt.ua.workwheels.booking.application.ReassignmentSweep;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;

@Component
public class VehicleWithdrawnListener {
    private final ReassignmentSweep sweep;

    public VehicleWithdrawnListener(ReassignmentSweep sweep) {
        this.sweep = sweep;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onVehicleWithdrawn(VehicleWithdrawn event) {
        if (event.organizationId() == null) {
            return;
        }
        sweep.runOnce();
    }
}
