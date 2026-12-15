package pt.ua.workwheels.telemetry.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Arrays;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;

/**
 * Counter {@code telemetry.messages{result=...}}; every result is registered up front so it reads
 * 0, not absent. WW-117 adds {@code telemetry.lag}, from a reading's {@code observed_at} to its
 * committed latest state (ADR 0008).
 */
public class TelemetryMetrics {
    private final MeterRegistry registry;
    private final Timer lag;
    private final io.micrometer.core.instrument.Counter invalidLag;

    public TelemetryMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (IngestOutcome outcome : IngestOutcome.values()) counter(outcome);
        this.lag =
                Timer.builder("telemetry.lag")
                        .serviceLevelObjectives(
                                Arrays.stream(
                                                new long[] {
                                                    250, 500, 1000, 2000, 3000, 5000, 10000, 30000,
                                                    60000
                                                })
                                        .mapToObj(Duration::ofMillis)
                                        .toArray(Duration[]::new))
                        .register(registry);
        this.invalidLag = registry.counter("telemetry.lag.invalid");
    }

    /** A negative duration (device clock ahead) is counted apart and never enters the p95. */
    public void lag(Duration duration) {
        if (duration.isNegative()) {
            invalidLag.increment();
        } else {
            lag.record(duration);
        }
    }

    public void count(IngestOutcome outcome) {
        counter(outcome).increment();
    }

    private io.micrometer.core.instrument.Counter counter(IngestOutcome outcome) {
        return registry.counter("telemetry.messages", "result", outcome.tag());
    }
}
