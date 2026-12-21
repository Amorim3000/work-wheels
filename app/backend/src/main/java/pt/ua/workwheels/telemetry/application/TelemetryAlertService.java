package pt.ua.workwheels.telemetry.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.TelemetryAlerts;
import pt.ua.workwheels.telemetry.domain.AlertStore;

/** WW-28 AC6: offline vehicles first (oldest reading first), then open alerts, newest first. */
public class TelemetryAlertService implements TelemetryAlerts {
    public static final String OFFLINE = "OFFLINE";

    private final AlertStore store;
    private final FreshnessPolicy offline;
    private final Duration window;
    private final Clock clock;

    public TelemetryAlertService(
            AlertStore store, FreshnessPolicy offline, Duration window, Clock clock) {
        this.store = store;
        this.offline = offline;
        this.window = window;
        this.clock = clock;
    }

    @Override
    public Current current() {
        Instant now = clock.instant();
        List<VehicleAlert> alerts = new ArrayList<>();
        store.lastReadings().stream()
                .filter(r -> offline.assess(r.observedAt(), r.receivedAt(), now).stale())
                .sorted(Comparator.comparing(AlertStore.LastReading::observedAt))
                .forEach(r -> {
                    var age = offline.assess(r.observedAt(), r.receivedAt(), now).age();
                    alerts.add(
                            new VehicleAlert(
                                    null,
                                    r.vehicleId(),
                                    r.vehicleIdentifier(),
                                    OFFLINE,
                                    r.observedAt(),
                                    "No reading for " + human(age),
                                    false));
                });
        store.openSince(now.minus(window))
                .forEach(a ->
                        alerts.add(
                                new VehicleAlert(
                                        a.id(),
                                        a.vehicleId(),
                                        a.vehicleIdentifier(),
                                        a.kind().name(),
                                        a.observedAt(),
                                        a.detail(),
                                        true)));
        return new Current(now, window, List.copyOf(alerts));
    }

    @Override
    public boolean dismiss(UUID alertId, String subject) {
        return store.dismiss(alertId, subject, clock.instant());
    }

    private static String human(Duration age) {
        long s = age.toSeconds();
        if (s < 120) return s + " s";
        if (s < 7200) return (s / 60) + " min";
        if (s < 172_800) return (s / 3600) + " h";
        return (s / 86_400) + " days";
    }
}
