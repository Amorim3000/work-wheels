package pt.ua.workwheels.telemetry.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;
import pt.ua.workwheels.telemetry.domain.FaultOutbox;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Ingestion rules: reject device clocks in the future, ignore unknown vehicles, order by
 * observed_at, react to faults.
 */
public class TelemetryService implements TelemetryIngestion {
    private static final int MAX_CODE = 40;
    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    private final FleetApi fleet;
    private final LatestTelemetryStore store;
    private final FaultOutbox faults;
    private final TelemetryMetrics metrics;
    private final Clock clock;
    private final Duration maxFutureSkew;
    private final Executor onCommit;

    public TelemetryService(
            FleetApi fleet,
            LatestTelemetryStore store,
            FaultOutbox faults,
            TelemetryMetrics metrics,
            Clock clock,
            Duration maxFutureSkew,
            Executor onCommit) {
        this.fleet = fleet;
        this.store = store;
        this.faults = faults;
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
                // A blocking fault (ADR 0013) takes the vehicle out of service, except during a
                // trip (WW-107 D-04): there the ticket blocks it after the return. Recovery never
                // clears maintenance. Every fault waits in the outbox, in this same transaction,
                // until maintenance opens its ticket (WW-28, decision E2).
                List<FaultCatalog.Entry> reported = byCategory(observation.faultCodes());
                if (!reported.isEmpty()) {
                    faults.record(
                            ref.id(), observation.hubId(), observation.observedAt(), reported, now);
                }
                if (FaultCatalog.blocks(observation.faultCodes())) {
                    fleet.markUnderMaintenanceUnlessInUse(
                            ref.id(), new MaintenanceChange(null, null));
                    log.info(
                            "Vehicle {} has blocking fault codes {}: out of service unless in a trip",
                            ref.identifier(),
                            observation.faultCodes());
                }
                yield IngestOutcome.APPLIED;
            }
        };
    }

    /**
     * One entry per category, first code wins; an unlisted code is {@code UNKNOWN} and blocking
     * (D-12, fail-safe), like {@link FaultCatalog#blocks}.
     */
    static List<FaultCatalog.Entry> byCategory(List<String> faultCodes) {
        Map<String, FaultCatalog.Entry> byCategory = new LinkedHashMap<>();
        for (String code : faultCodes) {
            FaultCatalog.Entry entry =
                    FaultCatalog.find(code)
                            .orElseGet(() ->
                                    new FaultCatalog.Entry(
                                            unknownCode(code),
                                            FaultCatalog.UNKNOWN_CATEGORY,
                                            true));
            byCategory.putIfAbsent(entry.category(), entry);
        }
        return List.copyOf(byCategory.values());
    }

    private static String unknownCode(String code) {
        String text = code == null || code.isBlank() ? "?" : code.strip();
        return text.length() > MAX_CODE ? text.substring(0, MAX_CODE) : text;
    }
}
