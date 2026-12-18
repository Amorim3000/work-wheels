package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.reporting.adapter.health.ActuatorPlatformHealth;
import pt.ua.workwheels.reporting.domain.PlatformHealth;

class ActuatorPlatformHealthTest {
    @ParameterizedTest
    @CsvSource({
        "UP, UP",
        "DOWN, DOWN",
        "OUT_OF_SERVICE, DOWN",
        "UNKNOWN, UNKNOWN",
        "DEGRADED, UNKNOWN",
    })
    void onlyUpIsHealthy(String status, PlatformHealth expected) {
        assertThat(new ActuatorPlatformHealth(() -> status, Duration.ofSeconds(1)).current())
                .isEqualTo(expected);
    }

    @Test
    void anErrorIsUnknown() {
        ActuatorPlatformHealth health =
                new ActuatorPlatformHealth(
                        () -> {
                            throw new IllegalStateException("indicator failed");
                        },
                        Duration.ofSeconds(1));

        assertThat(health.current()).isEqualTo(PlatformHealth.UNKNOWN);
    }

    @Test
    void aSlowIndicatorIsUnknownWithinTheBudget() {
        CountDownLatch never = new CountDownLatch(1);
        ActuatorPlatformHealth health =
                new ActuatorPlatformHealth(
                        () -> {
                            try {
                                never.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            return "UP";
                        },
                        Duration.ofMillis(100));

        assertThat(health.current()).isEqualTo(PlatformHealth.UNKNOWN);
    }
}
