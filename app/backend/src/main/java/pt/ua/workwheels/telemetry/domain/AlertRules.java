package pt.ua.workwheels.telemetry.domain;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import pt.ua.workwheels.telemetry.api.GeoPosition;

/**
 * WW-28 AC6: which operator alerts a newly applied reading raises, compared with the reading it
 * replaces. Pure; the thresholds are configurable defaults approved by the PO on 2026-12-20
 * (W28-D3).
 *
 * <ul>
 *   <li>{@code BATTERY_DROP}: the battery fell by at least {@code batteryDropPoints} percentage
 *       points since the previous reading, that reading is less than {@code batteryDropWindow} old,
 *       and the vehicle is not in a trip (a trip drains the battery normally).
 *   <li>{@code MOVEMENT_WITHOUT_TRIP}: both readings have a GPS fix, they are more than {@code
 *       movementMinimumMeters} apart, and the vehicle is not in a trip.
 * </ul>
 */
public final class AlertRules {
    private static final double EARTH_RADIUS_METERS = 6_371_000;

    private AlertRules() {}

    public record Thresholds(
            int batteryDropPoints, Duration batteryDropWindow, double movementMinimumMeters) {
        public Thresholds {
            if (batteryDropPoints < 1 || batteryDropPoints > 100) {
                throw new IllegalArgumentException("batteryDropPoints must be 1..100");
            }
            if (batteryDropWindow == null
                    || batteryDropWindow.isZero()
                    || batteryDropWindow.isNegative()) {
                throw new IllegalArgumentException("batteryDropWindow must be positive");
            }
            if (movementMinimumMeters < 0 || Double.isNaN(movementMinimumMeters)) {
                throw new IllegalArgumentException("movementMinimumMeters must be >= 0");
            }
        }

        /**
         * The defaults approved by the PO on 2026-12-20 (W28-D3); configuration may change them.
         */
        public static Thresholds proposed() {
            return new Thresholds(15, Duration.ofMinutes(10), 0);
        }
    }

    public record Raised(AlertKind kind, String detail) {}

    /**
     * @param previous the reading the current one replaces; {@code null} for the first reading
     * @param inTrip whether the vehicle is in use (a started trip) when the reading is applied
     */
    public static List<Raised> detect(
            VehicleObservation previous,
            VehicleObservation current,
            boolean inTrip,
            Thresholds thresholds) {
        List<Raised> raised = new ArrayList<>();
        if (previous == null || inTrip || !current.observedAt().isAfter(previous.observedAt())) {
            return raised;
        }
        Duration gap = Duration.between(previous.observedAt(), current.observedAt());
        int drop = previous.batteryPercent() - current.batteryPercent();
        if (drop >= thresholds.batteryDropPoints()
                && gap.compareTo(thresholds.batteryDropWindow()) < 0) {
            raised.add(
                    new Raised(
                            AlertKind.BATTERY_DROP,
                            "Battery fell from %d%% to %d%% in %s with no trip"
                                    .formatted(
                                            previous.batteryPercent(),
                                            current.batteryPercent(),
                                            human(gap))));
        }
        if (previous.position() != null && current.position() != null) {
            double meters = distanceMeters(previous.position(), current.position());
            if (meters > thresholds.movementMinimumMeters()) {
                raised.add(
                        new Raised(
                                AlertKind.MOVEMENT_WITHOUT_TRIP,
                                "Moved about %d m with no trip".formatted(Math.round(meters))));
            }
        }
        return raised;
    }

    /** Haversine distance; enough for the few hundred metres an alert is about. */
    public static double distanceMeters(GeoPosition a, GeoPosition b) {
        double lat1 = Math.toRadians(a.latitude().doubleValue());
        double lat2 = Math.toRadians(b.latitude().doubleValue());
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(b.longitude().doubleValue() - a.longitude().doubleValue());
        double h =
                Math.sin(dLat / 2) * Math.sin(dLat / 2)
                        + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    private static String human(Duration gap) {
        long seconds = gap.toSeconds();
        return seconds < 60 ? seconds + " s" : (seconds / 60) + " min";
    }
}
