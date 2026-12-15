package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;

/** BR5: five publish intervals of 10 s; the age is the worse of the two clocks (PR #105). */
class FreshnessPolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private final FreshnessPolicy policy = new FreshnessPolicy(Duration.ofSeconds(50));

    @ParameterizedTest
    @CsvSource({
        // observed s ago, received s ago, age s, stale
        "40, 38, 40, false",
        "50, 50, 50, false",
        "51, 1,  51, true",
        "1,  51, 51, true",
        "-180, 0, 0, false",
        "-180, 60, 60, true",
    })
    void theWorseClockDecidesAndTheLimitItselfIsStillFresh(
            long observedAgo, long receivedAgo, long age, boolean stale) {
        FreshnessPolicy.Freshness freshness =
                policy.assess(NOW.minusSeconds(observedAgo), NOW.minusSeconds(receivedAgo), NOW);

        assertThat(freshness.age()).isEqualTo(Duration.ofSeconds(age));
        assertThat(freshness.stale()).isEqualTo(stale);
    }

    @Test
    void theLimitMustBePositive() {
        assertThatThrownBy(() -> new FreshnessPolicy(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
