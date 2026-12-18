package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore.Write;
import pt.ua.workwheels.telemetry.domain.StoredTelemetry;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;

/**
 * Real PostgreSQL: the conditional upsert, the foreign key and the read model. MQTT is off in this
 * context.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class JdbcLatestTelemetryStoreIT {
    private static final Instant T = Instant.parse("2026-11-19T10:00:00.123456Z");
    @Autowired LatestTelemetryStore store;
    @Autowired LatestTelemetryQuery query;
    @Autowired JdbcClient jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;

    private VehicleRef vehicle() {
        VehicleRef ref = new VehicleRef(UUID.randomUUID(), "bike-" + UUID.randomUUID());
        TelemetryFixtures.insertVehicle(tx, jdbc, ref);
        return ref;
    }

    private VehicleRef ownedVehicle(UUID organizationId) {
        VehicleRef ref = new VehicleRef(UUID.randomUUID(), "bike-" + UUID.randomUUID());
        TenantContext.system(() ->
                tx.execute(status ->
                        jdbc.sql(
                                        "INSERT INTO vehicle (id, identifier, type, state, organization_id, version) VALUES (:id, :identifier, 'ELECTRIC_BIKE', 'AVAILABLE', :org, 0)")
                                .param("id", ref.id())
                                .param("identifier", ref.identifier())
                                .param("org", organizationId)
                                .update()));
        return ref;
    }

    /** The store joins the vehicle table; reads need an operator-scoped transaction (ADR 0016). */
    private Optional<StoredTelemetry> find(VehicleRef v) {
        return TenantContext.system(() -> tx.execute(status -> store.find(v.id())));
    }

    private static VehicleObservation obs(VehicleRef v, Instant at, int battery, String... faults) {
        return new VehicleObservation(
                v.identifier(), at, battery, "hub-001", true, List.of(faults));
    }

    @Test
    void insertsThenAppliesNewerDuplicateAndStaleAreIgnored() {
        VehicleRef v = vehicle();
        assertThat(store.upsertIfNewer(v.id(), obs(v, T, 80), T.plusSeconds(1)))
                .isEqualTo(Write.APPLIED);
        assertThat(store.upsertIfNewer(v.id(), obs(v, T, 10), T.plusSeconds(2)))
                .isEqualTo(Write.DUPLICATE);
        assertThat(store.upsertIfNewer(v.id(), obs(v, T.minusSeconds(5), 99), T.plusSeconds(3)))
                .isEqualTo(Write.STALE);
        assertThat(
                        store.upsertIfNewer(
                                v.id(), obs(v, T.plusSeconds(5), 70, "E1", "E2"), T.plusSeconds(4)))
                .isEqualTo(Write.APPLIED);
        var stored = find(v).orElseThrow();
        assertThat(stored.observation().batteryPercent()).isEqualTo(70);
        assertThat(stored.observation().faultCodes()).containsExactly("E1", "E2");
        assertThat(stored.observation().observedAt()).isEqualTo(T.plusSeconds(5));
        assertThat(stored.receivedAt())
                .isEqualTo(T.plusSeconds(4).truncatedTo(java.time.temporal.ChronoUnit.MICROS));
    }

    @Test
    void ignoredWritesLeaveTheRowUntouched() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), obs(v, T, 80), T.plusSeconds(1));
        store.upsertIfNewer(v.id(), obs(v, T, 10), T.plusSeconds(2));
        store.upsertIfNewer(v.id(), obs(v, T.minusSeconds(1), 5), T.plusSeconds(3));
        var stored = find(v).orElseThrow();
        assertThat(stored.observation().batteryPercent()).isEqualTo(80);
        assertThat(stored.receivedAt()).isEqualTo(T.plusSeconds(1));
    }

    @Test
    void microsecondPrecisionRoundTripsSoRedeliveryIsADuplicate() {
        VehicleRef v = vehicle();
        VehicleObservation o = obs(v, Instant.parse("2026-11-19T10:00:00.987654321Z"), 50);
        assertThat(store.upsertIfNewer(v.id(), o, T)).isEqualTo(Write.APPLIED);
        assertThat(store.upsertIfNewer(v.id(), o, T)).isEqualTo(Write.DUPLICATE);
    }

    @Test
    void rejectsStateForAVehicleThatDoesNotExist() {
        VehicleRef ghost = new VehicleRef(UUID.randomUUID(), "ghost");
        assertThatThrownBy(() -> store.upsertIfNewer(ghost.id(), obs(ghost, T, 50), T))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void queryExposesDerivedLowBattery() {
        VehicleRef v = vehicle();
        assertThat(query.findByVehicleId(v.id())).isEmpty();
        store.upsertIfNewer(v.id(), obs(v, T, 19), T);
        assertThat(query.findByVehicleId(v.id()).orElseThrow().lowBattery()).isTrue();
        store.upsertIfNewer(v.id(), obs(v, T.plusSeconds(1), 20), T);
        assertThat(query.findByVehicleId(v.id()).orElseThrow().lowBattery()).isFalse();
    }

    @Test
    void batchReadIsOneScopedQueryOverEveryRequestedVehicle() {
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        VehicleRef a = ownedVehicle(orgA);
        VehicleRef b = ownedVehicle(orgB);
        store.upsertIfNewer(a.id(), obs(a, T, 80), T);
        store.upsertIfNewer(b.id(), obs(b, T, 30), T);

        Map<UUID, LatestTelemetry> caller =
                TenantContext.call(
                        TenantContext.Scope.of(orgA),
                        () -> query.findByVehicleIds(List.of(a.id(), b.id())));

        assertThat(caller).containsOnlyKeys(a.id());
        assertThat(caller.get(a.id()).batteryPercent()).isEqualTo(80);

        Map<UUID, LatestTelemetry> operator =
                TenantContext.system(() -> query.findByVehicleIds(List.of(a.id(), b.id())));
        assertThat(operator).containsOnlyKeys(a.id(), b.id());
    }

    @Test
    void deletingTheVehicleRemovesItsState() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), obs(v, T, 50), T);
        // Unscoped, row-level security would delete nothing (fail-closed): delete as the operator.
        TenantContext.system(() ->
                tx.execute(status ->
                        jdbc.sql("DELETE FROM vehicle WHERE id = :id")
                                .param("id", v.id())
                                .update()));
        assertThat(find(v)).isEmpty();
    }

    // ---- WW-28, R-4: GPS position and since when the vehicle has been there ----

    private static final GeoPosition HUB =
            new GeoPosition(new BigDecimal("40.6303"), new BigDecimal("-8.6575"));
    private static final GeoPosition ELSEWHERE =
            new GeoPosition(new BigDecimal("40.6310"), new BigDecimal("-8.6575"));

    private static VehicleObservation at(VehicleRef v, Instant when, GeoPosition position) {
        return new VehicleObservation(
                v.identifier(), when, 50, "hub-001", true, List.of(), position);
    }

    @Test
    void ww28PositionSinceStaysWhileThePositionIsUnchanged() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(30), HUB), T.plusSeconds(30));
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(61), HUB), T.plusSeconds(61));
        var stored = find(v).orElseThrow();
        assertThat(stored.observation().position()).isEqualTo(HUB);
        assertThat(stored.positionSince()).isEqualTo(T);
        assertThat(stored.observation().observedAt()).isEqualTo(T.plusSeconds(61));
    }

    @Test
    void ww28MovingRestartsPositionSince() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(30), ELSEWHERE), T.plusSeconds(30));
        var stored = find(v).orElseThrow();
        assertThat(stored.observation().position()).isEqualTo(ELSEWHERE);
        assertThat(stored.positionSince()).isEqualTo(T.plusSeconds(30));
    }

    @Test
    void ww28AReadingWithoutAFixClearsThePositionAndTheNextFixStartsAgain() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(10), null), T.plusSeconds(10));
        var lost = find(v).orElseThrow();
        assertThat(lost.observation().gpsPosition()).isEmpty();
        assertThat(lost.positionSince()).isNull();

        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(20), HUB), T.plusSeconds(20));
        assertThat(find(v).orElseThrow().positionSince()).isEqualTo(T.plusSeconds(20));
    }

    @Test
    void ww28DuplicateAndStaleReadingsLeavePositionAndSinceUntouched() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        assertThat(store.upsertIfNewer(v.id(), at(v, T, ELSEWHERE), T.plusSeconds(1)))
                .isEqualTo(Write.DUPLICATE);
        assertThat(
                        store.upsertIfNewer(
                                v.id(), at(v, T.minusSeconds(5), ELSEWHERE), T.plusSeconds(2)))
                .isEqualTo(Write.STALE);
        var stored = find(v).orElseThrow();
        assertThat(stored.observation().position()).isEqualTo(HUB);
        assertThat(stored.positionSince()).isEqualTo(T);
    }

    @Test
    void ww28TheDatabaseRefusesHalfAPosition() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        jdbc.sql(
                                        "UPDATE vehicle_telemetry_state SET longitude = NULL WHERE vehicle_id = :id")
                                .param("id", v.id())
                                .update())
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void ww28TheQueryExposesPositionAndStationaryProof() {
        VehicleRef v = vehicle();
        // Readings 30 s apart, within the BR5 limit, so the proof is not broken by a gap.
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(30), HUB), T.plusSeconds(30));
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(60), HUB), T.plusSeconds(60));
        var latest =
                TenantContext.system(() -> tx.execute(status -> query.findByVehicleId(v.id())))
                        .orElseThrow();
        assertThat(latest.position()).isEqualTo(HUB);
        assertThat(latest.positionSince()).isEqualTo(T);
        assertThat(latest.stationaryFor(java.time.Duration.ofMinutes(1), T)).isTrue();
        assertThat(latest.stationaryProofAt(java.time.Duration.ofMinutes(1), T))
                .contains(T.plusSeconds(60));
    }

    @Test
    void ww28TheBatchReadCarriesPositionAndStationaryProofLikeTheSingleRead() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(30), HUB), T.plusSeconds(30));
        Map<UUID, LatestTelemetry> batch =
                TenantContext.system(() -> query.findByVehicleIds(List.of(v.id())));
        assertThat(batch.get(v.id()).position()).isEqualTo(HUB);
        assertThat(batch.get(v.id()).positionSince()).isEqualTo(T);
        var single = TenantContext.system(() -> query.findByVehicleId(v.id())).orElseThrow();
        assertThat(batch.get(v.id())).isEqualTo(single);
    }

    @Test
    void ww28AGapLongerThanTheStalenessLimitRestartsPositionSince() {
        // Nobody saw the vehicle for 51 s (BR5 limit PT50S): it may have moved and come back.
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(51), HUB), T.plusSeconds(51));
        assertThat(find(v).orElseThrow().positionSince()).isEqualTo(T.plusSeconds(51));
    }

    @Test
    void ww28AGapExactlyAtTheStalenessLimitKeepsPositionSince() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(50), HUB), T.plusSeconds(50));
        assertThat(find(v).orElseThrow().positionSince()).isEqualTo(T);
    }

    @Test
    void ww28LosingTheFixAndReacquiringTheSamePositionRestartsTheProof() {
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(10), null), T.plusSeconds(10));
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(20), HUB), T.plusSeconds(20));
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(30), HUB), T.plusSeconds(30));
        assertThat(find(v).orElseThrow().positionSince()).isEqualTo(T.plusSeconds(20));
    }

    @Test
    void w28d4AJitterOfOneMicrodegreeRestartsTheProof() {
        // W28-D4: the specification requires an unchanged position and gives no tolerance, so any
        // change of the stored coordinates restarts the proof. A tolerance would be a new PO
        // requirement; this test would then change and compare against a fixed reference.
        VehicleRef v = vehicle();
        store.upsertIfNewer(v.id(), at(v, T, HUB), T);
        var jitter =
                new pt.ua.workwheels.telemetry.api.GeoPosition(
                        HUB.latitude().add(new java.math.BigDecimal("0.000001")), HUB.longitude());
        store.upsertIfNewer(v.id(), at(v, T.plusSeconds(10), jitter), T.plusSeconds(10));
        assertThat(find(v).orElseThrow().positionSince()).isEqualTo(T.plusSeconds(10));
    }
}
