package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pure domain availability evaluation shared by search (WW-29) and booking assignment (WW-30). */
public final class Availability {
    public enum EligibilityMode {
        LIVE,
        SNAPSHOT
    }

    public enum ExclusionReason {
        RELOCATING,
        NOT_AT_HUB,
        INACTIVE,
        STATE,
        TYPE_MISMATCH,
        BATTERY,
        TIME_CONFLICT
    }

    public record BatteryFacts(Integer percent, boolean fresh, Instant observedAt) {
        public BatteryFacts(Integer percent, boolean fresh) {
            this(percent, fresh, null);
        }
    }

    /** The preceding confirmed booking's unbuffered end and its buffered availability boundary. */
    public record PreviousBookingFacts(Instant bookingEnd, Instant blockedUntil) {}

    public record VehicleFacts(
            UUID id,
            String identifier,
            String type,
            String state,
            boolean active,
            UUID organizationId,
            UUID currentHubId,
            boolean relocating,
            BatteryFacts battery,
            List<BookingInterval> blockedIntervals,
            PreviousBookingFacts previousBooking) {}

    public record AssignRequest(
            UUID organizationId,
            UUID hubId,
            String requestedType,
            BookingInterval blockedInterval,
            Instant start,
            boolean startsNow,
            int minBatteryPercent,
            EligibilityMode eligibilityMode) {}

    public record AssignResult(
            List<VehicleSelector.Candidate> ranked, Map<UUID, ExclusionReason> excluded) {}

    private Availability() {}

    public static AssignResult assign(AssignRequest req, List<VehicleFacts> candidates) {
        List<VehicleSelector.Candidate> passing = new ArrayList<>();
        Map<UUID, ExclusionReason> excluded = new LinkedHashMap<>();

        for (VehicleFacts v : candidates) {
            ExclusionReason reason = firstFailure(req, v);
            if (reason != null) {
                excluded.put(v.id(), reason);
            } else {
                Duration gapFromPreviousBooking =
                        v.previousBooking() == null
                                ? null
                                : Duration.between(v.previousBooking().bookingEnd(), req.start());
                boolean unknownBat =
                        v.battery() == null
                                || !v.battery().fresh()
                                || v.battery().percent() == null;
                Integer pct = unknownBat ? null : v.battery().percent();
                passing.add(
                        new VehicleSelector.Candidate(
                                v.id(), v.identifier(), gapFromPreviousBooking, pct, unknownBat));
            }
        }
        return new AssignResult(VehicleSelector.rank(passing), excluded);
    }

    public static ExclusionReason firstFailure(AssignRequest req, VehicleFacts v) {
        if (v.relocating()) {
            return ExclusionReason.RELOCATING;
        }
        if (!req.organizationId().equals(v.organizationId())
                || !req.hubId().equals(v.currentHubId())) {
            return ExclusionReason.NOT_AT_HUB;
        }
        if (!v.active()) {
            return ExclusionReason.INACTIVE;
        }
        if (!"AVAILABLE".equals(v.state()) && !"RESERVED".equals(v.state())) {
            return ExclusionReason.STATE;
        }
        if (!req.requestedType().equals(v.type())) {
            return ExclusionReason.TYPE_MISMATCH;
        }
        if (req.startsNow()
                && (v.battery() == null
                        || !v.battery().fresh()
                        || v.battery().percent() == null
                        || v.battery().percent() < req.minBatteryPercent())) {
            return ExclusionReason.BATTERY;
        }
        for (BookingInterval existing : v.blockedIntervals()) {
            if (req.blockedInterval().overlaps(existing)) {
                return ExclusionReason.TIME_CONFLICT;
            }
        }
        return null;
    }
}
