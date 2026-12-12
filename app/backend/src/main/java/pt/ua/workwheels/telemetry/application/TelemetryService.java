package pt.ua.workwheels.telemetry.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Ingestion rules: reject device clocks in the future, ignore unknown vehicles, order by
 * observed_at, react to faults.
 */
public class TelemetryService implements TelemetryIngestion {
    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    private final FleetApi fleet;
    private final LatestTelemetryStore store;
    private final TelemetryMetrics metrics;
    private final Clock clock;
    private final Duration maxFutureSkew;
    private final Executor onCommit;

    public TelemetryService(
            FleetApi fleet,
            LatestTelemetryStore store,
            TelemetryMetrics metrics,
            Clock clock,
            Duration maxFutureSkew,
            Executor onCommit) {
        this.fleet = fleet;
        this.store = store;
        this.metrics = metrics;
        this.clock = clock;
        this.maxFutureSkew = maxFutureSkew;
        this.onCommit = onCommit;
    }

    @Override
    public IngestOutcome ingest(VehicleObservation observation) {
        IngestOutcome outcome = decide(observation);
        metrics.count(outcome);
        return outcome;
    }

    private IngestOutcome decide(VehicleObservation observation) {
        Instant now = clock.instant();
        if (observation.observedAt().isAfter(now.plus(maxFutureSkew))) {
            log.warn(
                    "Telemetry rejected: observed_at {} is beyond the allowed clock skew, vehicle={}",
                    observation.observedAt(),
                    observation.vehicleIdentifier());
            return IngestOutcome.FUTURE;
        }
        Optional<VehicleRef> vehicle = fleet.findByIdentifier(observation.vehicleIdentifier());
        if (vehicle.isEmpty()) {
            log.debug("Telemetry dropped: unknown vehicle {}", observation.vehicleIdentifier());
            return IngestOutcome.UNKNOWN_VEHICLE;
        }
        VehicleRef ref = vehicle.get();
        return switch (store.upsertIfNewer(ref.id(), observation, now)) {
            case DUPLICATE -> IngestOutcome.DUPLICATE;
            case STALE -> IngestOutcome.STALE;
            case APPLIED -> {
                // FR-003: the lag ends when the latest state is committed; a rolled-back write has
                // none.
                onCommit.execute(() ->
                        metrics.lag(Duration.between(observation.observedAt(), clock.instant())));
                log.info(
                        "Telemetry applied vehicle={} battery={}% hub={} locked={} faults={} observedAt={}",
                        ref.identifier(),
                        observation.batteryPercent(),
                        observation.hubId(),
                        observation.locked(),
                        observation.faultCodes(),
                        observation.observedAt());
                // Only a blocking fault (ADR 0013) matters here; ticket creation (US08) is out of
                // scope and recovery never clears maintenance.
                if (FaultCatalog.blocks(observation.faultCodes())) {
                    fleet.markUnderMaintenance(ref.id());
                    log.info(
                            "Vehicle {} marked under maintenance by blocking fault codes {}",
                            ref.identifier(),
                            observation.faultCodes());
                }
                yield IngestOutcome.APPLIED;
            }
        };
    }
}
