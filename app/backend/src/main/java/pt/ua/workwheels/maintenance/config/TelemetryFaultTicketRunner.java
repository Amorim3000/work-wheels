package pt.ua.workwheels.maintenance.config;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import pt.ua.workwheels.maintenance.application.TelemetryFaultTickets;

/**
 * Runs {@link TelemetryFaultTickets} on one background thread, at start-up and then at a fixed
 * delay (WW-28, decision E2). A failed run is logged and the next one tries again.
 */
class TelemetryFaultTicketRunner implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(TelemetryFaultTicketRunner.class);

    private final TelemetryFaultTickets tickets;
    private final Duration interval;
    private ScheduledExecutorService scheduler;

    TelemetryFaultTicketRunner(TelemetryFaultTickets tickets, Duration interval) {
        this.tickets = tickets;
        this.interval = interval;
    }

    @Override
    public synchronized void start() {
        scheduler =
                Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread thread = new Thread(r, "telemetry-fault-tickets");
                    thread.setDaemon(true);
                    return thread;
                });
        scheduler.scheduleWithFixedDelay(
                this::runOnce, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void runOnce() {
        try {
            tickets.processPending();
        } catch (RuntimeException e) {
            log.warn("Telemetry fault tickets: run failed, retrying in {}", interval, e);
        }
    }

    @Override
    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return scheduler != null;
    }
}
