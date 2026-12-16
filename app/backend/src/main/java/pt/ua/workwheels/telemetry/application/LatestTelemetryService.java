package pt.ua.workwheels.telemetry.application;

import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;

public class LatestTelemetryService implements LatestTelemetryQuery {
    private final LatestTelemetryStore store;
    private final int lowBatteryPercent;

    public LatestTelemetryService(LatestTelemetryStore store, int lowBatteryPercent) {
        this.store = store;
        this.lowBatteryPercent = lowBatteryPercent;
    }

    @Override
    public Optional<LatestTelemetry> findByVehicleId(UUID vehicleId) {
        return store.find(vehicleId)
                .map(stored ->
                        new LatestTelemetry(
                                stored.vehicleId(),
                                stored.observation().batteryPercent(),
                                stored.observation().batteryPercent() < lowBatteryPercent,
                                stored.observation().hubId(),
                                stored.observation().locked(),
                                stored.observation().faultCodes(),
                                stored.observation().observedAt(),
                                stored.receivedAt(),
                                stored.observation().position(),
                                stored.positionSince()));
    }
}
