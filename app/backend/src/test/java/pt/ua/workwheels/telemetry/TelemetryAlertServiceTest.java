package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.TelemetryAlerts;
import pt.ua.workwheels.telemetry.application.TelemetryAlertService;
import pt.ua.workwheels.telemetry.domain.AlertKind;
import pt.ua.workwheels.telemetry.domain.AlertStore;

/** WW-28 AC6: offline comes from the BR5 rule (older than 50 s), open alerts from the last 24 h. */
class TelemetryAlertServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");
    private final List<AlertStore.LastReading> readings = new ArrayList<>();
    private final List<AlertStore.StoredAlert> open = new ArrayList<>();
    private Instant askedSince;

    private final AlertStore store =
            new AlertStore() {
                @Override
                public void raise(UUID v, AlertKind k, Instant o, String d, Instant r) {}

                @Override
                public List<StoredAlert> openSince(Instant since) {
                    askedSince = since;
                    return open;
                }

                @Override
                public List<LastReading> lastReadings() {
                    return readings;
                }

                @Override
                public boolean dismiss(UUID id, String subject, Instant at) {
                    return true;
                }
            };

    private final TelemetryAlertService service =
            new TelemetryAlertService(
                    store,
                    new FreshnessPolicy(Duration.ofSeconds(50)),
                    Duration.ofHours(24),
                    Clock.fixed(NOW, ZoneOffset.UTC));

    private void lastReading(String id, int secondsAgo) {
        Instant at = NOW.minusSeconds(secondsAgo);
        readings.add(new AlertStore.LastReading(UUID.randomUUID(), id, at, at));
    }

    @Test
    void fiftySecondsIsStillOnlineAndFiftyOneIsOffline() {
        lastReading("FRESH", 50);
        lastReading("SILENT", 51);
        lastReading("LONG-SILENT", 3 * 3600);

        TelemetryAlerts.Current current = service.current();

        assertThat(current.alerts())
                .extracting(TelemetryAlerts.VehicleAlert::vehicleIdentifier)
                .containsExactly("LONG-SILENT", "SILENT");
        assertThat(current.alerts())
                .extracting(TelemetryAlerts.VehicleAlert::detail)
                .containsExactly("No reading for 3 h", "No reading for 51 s");
        assertThat(current.alerts())
                .allSatisfy(a -> {
                    assertThat(a.kind()).isEqualTo("OFFLINE");
                    assertThat(a.id()).isNull();
                    assertThat(a.dismissible()).isFalse();
                });
    }

    @Test
    void openAlertsComeFromTheLastDayAfterTheOfflineOnes() {
        lastReading("SILENT", 120);
        UUID id = UUID.randomUUID();
        open.add(
                new AlertStore.StoredAlert(
                        id,
                        UUID.randomUUID(),
                        "DROP",
                        AlertKind.BATTERY_DROP,
                        NOW.minusSeconds(600),
                        "Battery fell from 80% to 60% in 30 s with no trip",
                        NOW.minusSeconds(600)));

        TelemetryAlerts.Current current = service.current();

        assertThat(askedSince).isEqualTo(NOW.minus(Duration.ofHours(24)));
        assertThat(current.asOf()).isEqualTo(NOW);
        assertThat(current.alerts())
                .extracting(TelemetryAlerts.VehicleAlert::kind)
                .containsExactly("OFFLINE", "BATTERY_DROP");
        assertThat(current.alerts().get(1).id()).isEqualTo(id);
        assertThat(current.alerts().get(1).dismissible()).isTrue();
    }
}
