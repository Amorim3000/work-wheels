package pt.ua.workwheels.reporting.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** One window for every query of one answer: ends at the request time, whole seconds (RQ5). */
public record MeasurementPeriod(Preset preset, Instant from, Instant to) {
    public enum Preset {
        PT15M(Duration.ofMinutes(15)),
        PT1H(Duration.ofHours(1)),
        PT24H(Duration.ofHours(24)),
        P7D(Duration.ofDays(7));

        private final Duration length;

        Preset(Duration length) {
            this.length = length;
        }
    }

    /** {@code requested} absent means the last hour; anything but a preset is refused. */
    public static MeasurementPeriod of(String requested, Instant now) {
        Preset preset = Preset.PT1H;
        if (requested != null && !requested.isBlank()) {
            preset = null;
            for (Preset candidate : Preset.values()) {
                if (candidate.name().equals(requested)) {
                    preset = candidate;
                }
            }
            if (preset == null) {
                throw new DashboardValidationException(
                        "period", "must be one of PT15M, PT1H, PT24H or P7D");
            }
        }
        Instant to = now.truncatedTo(ChronoUnit.SECONDS);
        return new MeasurementPeriod(preset, to.minus(preset.length), to);
    }

    public long rangeSeconds() {
        return preset.length.toSeconds();
    }
}
