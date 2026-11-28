package pt.ua.workwheels.telemetry.application;

import io.micrometer.core.instrument.MeterRegistry;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;

/**
 * Counter {@code telemetry.messages{result=...}}; every result is registered up front so it reads
 * 0, not absent.
 */
public class TelemetryMetrics {
    private final MeterRegistry registry;

    public TelemetryMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (IngestOutcome outcome : IngestOutcome.values()) counter(outcome);
    }

    public void count(IngestOutcome outcome) {
        counter(outcome).increment();
    }

    private io.micrometer.core.instrument.Counter counter(IngestOutcome outcome) {
        return registry.counter("telemetry.messages", "result", outcome.tag());
    }
}
