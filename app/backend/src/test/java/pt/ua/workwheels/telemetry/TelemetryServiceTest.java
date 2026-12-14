package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.application.LatestTelemetryService;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.application.TelemetryService;
import pt.ua.workwheels.telemetry.domain.FaultOutbox;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.StoredTelemetry;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Ordering and reaction rules against in-memory ports; the SQL itself is covered by
 * JdbcLatestTelemetryStoreIT.
 */
class TelemetryServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");
    private final UUID bikeId = UUID.randomUUID();
    private final List<UUID> maintenanceCalls = new ArrayList<>();
    private String bikeState = "AVAILABLE";
    private final FleetApi fleet =
            new FleetApi() {
                public Optional<VehicleRef> findByIdentifier(String identifier) {
                    return identifier.equals("bike-001")
                            ? Optional.of(new VehicleRef(bikeId, identifier))
                            : Optional.empty();
                }

                public Optional<pt.ua.workwheels.fleet.api.VehicleSnapshot> findById(
                        UUID vehicleId) {
                    return vehicleId.equals(bikeId)
                            ? Optional.of(
                                    new pt.ua.workwheels.fleet.api.VehicleSnapshot(
                                            bikeId, "bike-001", bikeState, true, null))
                            : Optional.empty();
                }

                public void markUnderMaintenance(UUID vehicleId) {
                    throw new AssertionError("telemetry must never interrupt a trip (D-04)");
                }

                @Override
                public void markUnderMaintenanceUnlessInUse(UUID vehicleId) {
                    if (!"IN_USE".equals(bikeState)) {
                        maintenanceCalls.add(vehicleId);
                    }
                }

                @Override
                public void markUnderMaintenanceUnlessInUse(
                        UUID vehicleId, pt.ua.workwheels.fleet.api.MaintenanceChange cause) {
                    markUnderMaintenanceUnlessInUse(vehicleId);
                }

                public boolean releaseFromMaintenance(
                        UUID vehicleId, pt.ua.workwheels.fleet.api.MaintenanceChange cause) {
                    throw new AssertionError("telemetry must never release a vehicle");
                }

                public VehicleRef registerIfAbsent(
                        String identifier,
                        String type,
                        java.util.Map<String, String> attributes,
                        UUID organizationId,
                        UUID hubId) {
                    throw new UnsupportedOperationException();
                }
            };
    private final InMemoryStore store = new InMemoryStore();
    private final List<Recorded> outbox = new ArrayList<>();
    private final FaultOutbox faults =
            (vehicleId, hubId, observedAt, entries, receivedAt) ->
                    entries.forEach(e ->
                            outbox.add(
                                    new Recorded(
                                            vehicleId,
                                            e.code(),
                                            e.category(),
                                            e.blocking(),
                                            hubId,
                                            observedAt)));
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final TelemetryService service =
            new TelemetryService(
                    fleet,
                    store,
                    faults,
                    new TelemetryMetrics(registry),
                    Clock.fixed(NOW, ZoneOffset.UTC),
                    Duration.ofMinutes(5),
                    Runnable::run);

    private record Recorded(
            UUID vehicleId,
            String code,
            String category,
            boolean blocking,
            String hubId,
            Instant observedAt) {}

    private static VehicleObservation obs(
            String vehicle, Instant at, int battery, String... faults) {
        return new VehicleObservation(vehicle, at, battery, "hub-001", true, List.of(faults));
    }

    private double count(IngestOutcome outcome) {
        return registry.counter("telemetry.messages", "result", outcome.tag()).count();
    }

    @Test
    void appliesNewerAndIgnoresDuplicateAndStale() {
        assertThat(service.ingest(obs("bike-001", NOW.minusSeconds(30), 80)))
                .isEqualTo(IngestOutcome.APPLIED);
        assertThat(service.ingest(obs("bike-001", NOW.minusSeconds(30), 70)))
                .isEqualTo(IngestOutcome.DUPLICATE);
        assertThat(service.ingest(obs("bike-001", NOW.minusSeconds(60), 90)))
                .isEqualTo(IngestOutcome.STALE);
        assertThat(service.ingest(obs("bike-001", NOW.minusSeconds(10), 60)))
                .isEqualTo(IngestOutcome.APPLIED);
        assertThat(store.find(bikeId).orElseThrow().observation().batteryPercent()).isEqualTo(60);
        assertThat(count(IngestOutcome.APPLIED)).isEqualTo(2);
        assertThat(count(IngestOutcome.DUPLICATE)).isEqualTo(1);
        assertThat(count(IngestOutcome.STALE)).isEqualTo(1);
    }

    @Test
    void toleratesSmallClockSkewButRejectsFarFuture() {
        assertThat(service.ingest(obs("bike-001", NOW.plus(Duration.ofMinutes(5)), 50)))
                .isEqualTo(IngestOutcome.APPLIED);
        assertThat(
                        service.ingest(
                                obs(
                                        "bike-001",
                                        NOW.plus(Duration.ofMinutes(5)).plusSeconds(1),
                                        50)))
                .isEqualTo(IngestOutcome.FUTURE);
        assertThat(count(IngestOutcome.FUTURE)).isEqualTo(1);
    }

    @Test
    void aFutureDeviceClockNeverFreezesTheState() {
        service.ingest(obs("bike-001", NOW.plus(Duration.ofDays(365)), 10));
        assertThat(store.find(bikeId)).isEmpty();
        assertThat(service.ingest(obs("bike-001", NOW, 55))).isEqualTo(IngestOutcome.APPLIED);
    }

    @Test
    void dropsUnknownVehiclesWithoutCreatingThem() {
        assertThat(service.ingest(obs("bike-999", NOW, 50)))
                .isEqualTo(IngestOutcome.UNKNOWN_VEHICLE);
        assertThat(store.rows).isEmpty();
        assertThat(count(IngestOutcome.UNKNOWN_VEHICLE)).isEqualTo(1);
    }

    @Test
    void faultMarksMaintenanceOnlyWhenApplied() {
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "E42"));
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "E42")); // duplicate
        service.ingest(obs("bike-001", NOW.minusSeconds(40), 50, "E43")); // stale
        assertThat(maintenanceCalls).containsExactly(bikeId);
    }

    @Test
    void aBlockingFaultDuringATripLeavesTheVehicleInUseButStillWaitsForItsTicket() {
        bikeState = "IN_USE";

        assertThat(service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "E10")))
                .isEqualTo(IngestOutcome.APPLIED);

        assertThat(maintenanceCalls).isEmpty();
        assertThat(outbox)
                .containsExactly(
                        new Recorded(
                                bikeId, "E10", "BRAKES", true, "hub-001", NOW.minusSeconds(20)));
    }

    @Test
    void cosmeticFaultIsStoredButDoesNotBlockTheVehicle() {
        assertThat(service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "C01")))
                .isEqualTo(IngestOutcome.APPLIED);
        assertThat(maintenanceCalls).isEmpty();
        assertThat(store.find(bikeId).orElseThrow().observation().faultCodes())
                .containsExactly("C01");
    }

    @Test
    void unknownFaultCodeBlocksTheVehicle() {
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "X99"));
        assertThat(maintenanceCalls).containsExactly(bikeId);
    }

    @Test
    void mixedCosmeticAndBlockingCodesBlockOnce() {
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "C01", "E10"));
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "C01", "E10")); // duplicate
        assertThat(maintenanceCalls).containsExactly(bikeId);
    }

    @Test
    void healthyObservationNeverTouchesMaintenance() {
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 50, "E42"));
        service.ingest(obs("bike-001", NOW.minusSeconds(10), 99));
        assertThat(maintenanceCalls).hasSize(1);
        assertThat(store.find(bikeId).orElseThrow().observation().faultCodes()).isEmpty();
    }

    @Test
    void lowBatteryIsDerivedFromTheThreshold() {
        LatestTelemetryService query = new LatestTelemetryService(store, 20);
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 20));
        assertThat(query.findByVehicleId(bikeId).orElseThrow().lowBattery()).isFalse();
        service.ingest(obs("bike-001", NOW.minusSeconds(10), 19));
        assertThat(query.findByVehicleId(bikeId).orElseThrow().lowBattery()).isTrue();
        assertThat(query.findByVehicleId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void oneBatchCallReturnsEveryStoredVehicleAndSkipsUnknownIds() {
        LatestTelemetryService query = new LatestTelemetryService(store, 20);
        service.ingest(obs("bike-001", NOW.minusSeconds(20), 80));
        UUID other = UUID.randomUUID();
        store.rows.put(
                other,
                new StoredTelemetry(
                        other,
                        new VehicleObservation(
                                "bike-002", NOW.minusSeconds(10), 45, "hub-1", true, List.of()),
                        NOW.minusSeconds(9)));

        Map<UUID, LatestTelemetry> batch =
                query.findByVehicleIds(List.of(bikeId, other, UUID.randomUUID()));

        assertThat(batch).containsOnlyKeys(bikeId, other);
        assertThat(batch.get(bikeId).batteryPercent()).isEqualTo(80);
        assertThat(batch.get(other).batteryPercent()).isEqualTo(45);
    }

    /** Same contract as the SQL: newer wins, equal is duplicate, older is stale. */
    // WW-28, decision E2: every fault of an applied reading waits in the outbox for its ticket.

    @Test
    void ww28AnAppliedFaultIsRecordedInTheOutboxWithItsCategoryAndLocation() {
        service.ingest(obs("bike-001", NOW, 80, "E10"));

        assertThat(outbox)
                .containsExactly(new Recorded(bikeId, "E10", "BRAKES", true, "hub-001", NOW));
    }

    @Test
    void ww28ACosmeticFaultIsRecordedAsNotBlocking() {
        service.ingest(obs("bike-001", NOW, 80, "C01"));

        assertThat(outbox)
                .containsExactly(
                        new Recorded(bikeId, "C01", "COSMETIC_BODY", false, "hub-001", NOW));
        assertThat(maintenanceCalls).isEmpty();
    }

    @Test
    void ww28AnUnknownCodeIsRecordedAsUnknownAndBlocking() {
        service.ingest(obs("bike-001", NOW, 80, "Z99"));

        assertThat(outbox)
                .containsExactly(new Recorded(bikeId, "Z99", "UNKNOWN", true, "hub-001", NOW));
    }

    @Test
    void ww28OneEntryPerCategoryAndTheFirstCodeOfACategoryWins() {
        service.ingest(obs("bike-001", NOW, 80, "E10", "X1", "C01", "X2", "e10"));

        assertThat(outbox)
                .extracting(Recorded::category, Recorded::code)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("BRAKES", "E10"),
                        org.assertj.core.groups.Tuple.tuple("UNKNOWN", "X1"),
                        org.assertj.core.groups.Tuple.tuple("COSMETIC_BODY", "C01"));
    }

    @Test
    void ww28ARepeatedOrOlderReadingRecordsNothingMore() {
        service.ingest(obs("bike-001", NOW, 80, "E10"));
        service.ingest(obs("bike-001", NOW, 80, "E10"));
        service.ingest(obs("bike-001", NOW.minusSeconds(10), 80, "E20"));

        assertThat(outbox).hasSize(1);
    }

    @Test
    void ww28AReadingWithoutFaultsRecordsNothing() {
        service.ingest(obs("bike-001", NOW, 80));

        assertThat(outbox).isEmpty();
    }

    private static final class InMemoryStore implements LatestTelemetryStore {
        final Map<UUID, StoredTelemetry> rows = new HashMap<>();

        public Write upsertIfNewer(UUID id, VehicleObservation o, Instant receivedAt) {
            StoredTelemetry current = rows.get(id);
            if (current != null && !current.observation().observedAt().isBefore(o.observedAt())) {
                return current.observation().observedAt().equals(o.observedAt())
                        ? Write.DUPLICATE
                        : Write.STALE;
            }
            rows.put(id, new StoredTelemetry(id, o, receivedAt));
            return Write.APPLIED;
        }

        public Optional<StoredTelemetry> find(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        public List<StoredTelemetry> findByVehicleIds(Collection<UUID> ids) {
            return ids.stream().map(rows::get).filter(java.util.Objects::nonNull).toList();
        }
    }
}
