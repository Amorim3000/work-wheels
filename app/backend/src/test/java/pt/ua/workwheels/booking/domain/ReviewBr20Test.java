package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReviewBr20Test {
    static VehicleSelector.Candidate c(int id, Integer gap, int bat) {
        return new VehicleSelector.Candidate(
                new UUID(0, id),
                "V" + id,
                gap == null ? null : Duration.ofMinutes(gap),
                bat,
                false);
    }

    @Test
    void unlimitedGapHasGroupOnePriorityOverShorterGap() {
        var fresh = c(1, null, 25);
        var recent = c(2, 50, 90);
        assertThat(VehicleSelector.rank(List.of(fresh, recent)).getFirst()).isEqualTo(fresh);
    }

    @Test
    void finiteLargeGapIsGroupOneButBatteryOrdersWithinThatGroup() {
        var longGap = c(1, 100_000, 25);
        var recent = c(2, 50, 90);
        assertThat(VehicleSelector.rank(List.of(longGap, recent)).getFirst()).isEqualTo(longGap);
    }
}
