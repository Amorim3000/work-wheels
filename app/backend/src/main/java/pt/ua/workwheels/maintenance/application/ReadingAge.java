package pt.ua.workwheels.maintenance.application;

import java.time.Duration;
import java.time.Instant;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;

/**
 * BR5: how old a telemetry reading is. The worse of two clocks: the device's {@code observedAt} (a
 * buffered message is old even if it was received just now) and the server's {@code receivedAt} (a
 * device clock that runs fast cannot make an old reading look fresh). Never negative.
 */
final class ReadingAge {
    private ReadingAge() {}

    static Duration of(LatestTelemetry latest, Instant now) {
        Duration byDevice = Duration.between(latest.observedAt(), now);
        Duration byServer = Duration.between(latest.receivedAt(), now);
        Duration age = byDevice.compareTo(byServer) >= 0 ? byDevice : byServer;
        return age.isNegative() ? Duration.ZERO : age;
    }
}
