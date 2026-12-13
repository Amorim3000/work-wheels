package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RefusalClassifierTest {
    @Test
    void quotaExceededWinsOverOverlapAndVehicleUnavailable() {
        UUID v1 = UUID.randomUUID();
        assertThat(
                        RefusalClassifier.classify(
                                true,
                                Map.of(v1, Availability.ExclusionReason.TIME_CONFLICT)))
                .isEqualTo(BookingRefusalCode.QUOTA_EXCEEDED);
    }

    @Test
    void overlapWhenAtLeastOneCandidateFailsOnlyOnTimeConflict() {
        UUID v1 = UUID.randomUUID();
        UUID v2 = UUID.randomUUID();
        assertThat(
                        RefusalClassifier.classify(
                                false,
                                Map.of(
                                        v1,
                                        Availability.ExclusionReason.STATE,
                                        v2,
                                        Availability.ExclusionReason.TIME_CONFLICT)))
                .isEqualTo(BookingRefusalCode.OVERLAP);
    }

    @Test
    void vehicleUnavailableWhenNoCandidateFailsOnlyOnTimeConflict() {
        UUID v1 = UUID.randomUUID();
        assertThat(
                        RefusalClassifier.classify(
                                false,
                                Map.of(v1, Availability.ExclusionReason.BATTERY)))
                .isEqualTo(BookingRefusalCode.VEHICLE_UNAVAILABLE);
        assertThat(RefusalClassifier.classify(false, Map.of()))
                .isEqualTo(BookingRefusalCode.VEHICLE_UNAVAILABLE);
    }
}
