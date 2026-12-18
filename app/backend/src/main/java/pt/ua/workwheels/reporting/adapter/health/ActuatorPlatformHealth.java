package pt.ua.workwheels.reporting.adapter.health;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.reporting.domain.PlatformHealth;
import pt.ua.workwheels.reporting.domain.PlatformHealthSource;

/**
 * The backend's aggregated health, read in-process (FR-015): the browser never reaches {@code
 * /actuator/health}, and Prometheus plays no part.
 */
public class ActuatorPlatformHealth implements PlatformHealthSource {
    private static final Logger log = LoggerFactory.getLogger(ActuatorPlatformHealth.class);

    private final Supplier<String> status;
    private final Duration timeout;

    /**
     * @param status the aggregated status code, as the health endpoint computes it
     */
    public ActuatorPlatformHealth(Supplier<String> status, Duration timeout) {
        this.status = status;
        this.timeout = timeout;
    }

    @Override
    public PlatformHealth current() {
        FutureTask<String> task = new FutureTask<>(status::get);
        Thread.ofVirtual().start(task);
        try {
            return switch (String.valueOf(task.get(timeout.toMillis(), TimeUnit.MILLISECONDS))) {
                case "UP" -> PlatformHealth.UP;
                case "DOWN", "OUT_OF_SERVICE" -> PlatformHealth.DOWN;
                default -> PlatformHealth.UNKNOWN;
            };
        } catch (ExecutionException | TimeoutException e) {
            log.warn("Platform health is unknown: {}", e.getClass().getSimpleName());
            task.cancel(true);
            return PlatformHealth.UNKNOWN;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PlatformHealth.UNKNOWN;
        }
    }
}
