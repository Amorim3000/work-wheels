package pt.ua.workwheels.telemetry.api;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A GPS fix in decimal degrees (WGS84), kept to {@value #SCALE} decimals (about 0.1 m), the
 * precision hubs use (WW-105). Two readings are at the same position when these rounded values are
 * equal (WW-28, R-4). A vehicle without a fix has no {@code GeoPosition}; it is never 0,0 (US07).
 */
public record GeoPosition(BigDecimal latitude, BigDecimal longitude) {
    public static final int SCALE = 6;
    private static final BigDecimal MAX_LATITUDE = BigDecimal.valueOf(90);
    private static final BigDecimal MAX_LONGITUDE = BigDecimal.valueOf(180);

    public GeoPosition {
        if (latitude == null || longitude == null) {
            throw new IllegalArgumentException("latitude and longitude are both required");
        }
        latitude = latitude.setScale(SCALE, RoundingMode.HALF_UP);
        longitude = longitude.setScale(SCALE, RoundingMode.HALF_UP);
        if (latitude.abs().compareTo(MAX_LATITUDE) > 0) {
            throw new IllegalArgumentException("latitude must be between -90 and 90");
        }
        if (longitude.abs().compareTo(MAX_LONGITUDE) > 0) {
            throw new IllegalArgumentException("longitude must be between -180 and 180");
        }
    }
}
