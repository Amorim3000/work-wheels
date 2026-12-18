package pt.ua.workwheels.booking.adapter;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.booking.application.ReassignmentSweep;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;

@Component
public class VehicleWithdrawnListener {
    private static final Logger LOG = LoggerFactory.getLogger(VehicleWithdrawnListener.class);

    private final ReassignmentSweep sweep;

    /**
     * WW-32: a blocking fault is published from inside the request (or MQTT) thread, after commit
     * but before that thread releases its connection, and many faults can arrive at once. Running
     * the sweep there needs a second connection per caller and starves the pool under concurrency
     * (DashboardConcurrencyIT). So a fault only asks for a sweep on one background thread; requests
     * that arrive while one is queued share it, and one arriving during a run queues the next.
     */
    private final ExecutorService faultSweeps =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "booking-fault-reassignment");
                thread.setDaemon(true);
                return thread;
            });

    private final AtomicBoolean faultSweepQueued = new AtomicBoolean();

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
        if (event.reason() == VehicleWithdrawn.Reason.BLOCKED) {
            requestFaultSweep();
            return;
        }
        sweep.runOnce();
    }

    private void requestFaultSweep() {
        if (!faultSweepQueued.compareAndSet(false, true)) {
            return;
        }
        faultSweeps.execute(() -> {
            faultSweepQueued.set(false);
            try {
                sweep.runOnce();
            } catch (RuntimeException e) {
                // The periodic sweep reads the stored vehicle state and retries (FR-018).
                LOG.warn("Booking reassignment after a blocking fault failed", e);
            }
        });
    }

    @PreDestroy
    void stop() {
        faultSweeps.shutdownNow();
    }
}
