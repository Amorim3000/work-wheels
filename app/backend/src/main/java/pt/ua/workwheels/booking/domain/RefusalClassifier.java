package pt.ua.workwheels.booking.domain;

import java.util.Map;
import java.util.UUID;

/**
 * Single refusal classifier (R2) shared by booking creation and future change/immediate-use flows.
 */
public final class RefusalClassifier {
    private RefusalClassifier() {}

    public static BookingRefusalCode classify(
            boolean quotaExceeded, Map<UUID, Availability.ExclusionReason> excluded) {
        if (quotaExceeded) {
            return BookingRefusalCode.QUOTA_EXCEEDED;
        }
        boolean anyTimeOnly =
                excluded.values().stream()
                        .anyMatch(r -> r == Availability.ExclusionReason.TIME_CONFLICT);
        return anyTimeOnly ? BookingRefusalCode.OVERLAP : BookingRefusalCode.VEHICLE_UNAVAILABLE;
    }
}
