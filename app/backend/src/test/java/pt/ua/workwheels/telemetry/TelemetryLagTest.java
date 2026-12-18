package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.application.TelemetryService;
import pt.ua.workwheels.telemetry.domain.FaultOutbox;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/** WW-117 FR-003: lag runs from observed_at to the committed latest-state update. */
class TelemetryLagTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");

    private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    /** A store whose write takes two seconds of the clock. */
    private TelemetryService service(LatestTelemetryStore.Write result) {
        return service(result, Runnable::run);
    }

    private TelemetryService service(LatestTelemetryStore.Write result, Executor onCommit) {
        FleetApi fleet = mock(FleetApi.class);
        when(fleet.findByIdentifier("bike-001"))
                .thenReturn(Optional.of(new VehicleRef(UUID.randomUUID(), "bike-001")));
        LatestTelemetryStore store = mock(LatestTelemetryStore.class);
        when(store.upsertIfNewer(any(), any(), any()))
                .thenAnswer(call -> {
                    time.set(NOW.plusSeconds(2));
                    return result;
                });
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(call -> time.get());
        return new TelemetryService(
                fleet,
                store,
                mock(FaultOutbox.class),
                new TelemetryMetrics(registry),
                clock,
                Duration.ofMinutes(5),
                onCommit);
    }

    private static VehicleObservation observedAt(Instant instant) {
        return new VehicleObservation("bike-001", instant, 80, "hub-001", true, List.of());
    }

    @Test
    void theLagIncludesTheWrite() {
        service(LatestTelemetryStore.Write.APPLIED).ingest(observedAt(NOW.minusSeconds(1)));

        assertThat(registry.get("telemetry.lag").timer().count()).isOne();
        assertThat(registry.get("telemetry.lag").timer().totalTime(TimeUnit.SECONDS)).isEqualTo(3);
    }

    @Test
    void theLagIsRecordedOnlyOnceTheTransactionCommits() {
        List<Runnable> waitingForCommit = new ArrayList<>();

        service(LatestTelemetryStore.Write.APPLIED, waitingForCommit::add)
                .ingest(observedAt(NOW.minusSeconds(1)));
        // A rollback drops what waits, so nothing is timed yet.
        assertThat(registry.get("telemetry.lag").timer().count()).isZero();

        time.set(NOW.plusSeconds(4));
        waitingForCommit.forEach(Runnable::run);

        assertThat(registry.get("telemetry.lag").timer().totalTime(TimeUnit.SECONDS)).isEqualTo(5);
    }

    @Test
    void aNegativeLagIsCountedApartAndNeverTimed() {
        service(LatestTelemetryStore.Write.APPLIED).ingest(observedAt(NOW.plusSeconds(60)));

        assertThat(registry.get("telemetry.lag").timer().count()).isZero();
        assertThat(registry.get("telemetry.lag.invalid").counter().count()).isOne();
    }

    @ParameterizedTest
    @EnumSource(
            value = LatestTelemetryStore.Write.class,
            names = "APPLIED",
            mode = EnumSource.Mode.EXCLUDE)
    void aMessageThatChangesNothingHasNoLag(LatestTelemetryStore.Write result) {
        service(result).ingest(observedAt(NOW.minusSeconds(1)));

        assertThat(registry.get("telemetry.lag").timer().count()).isZero();
        assertThat(registry.get("telemetry.lag.invalid").counter().count()).isZero();
    }
}
