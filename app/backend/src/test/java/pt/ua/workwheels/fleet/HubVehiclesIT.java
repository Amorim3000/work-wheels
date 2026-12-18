package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** Public fleet port contract used by booking, backed by the caller's PostgreSQL scope. */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class HubVehiclesIT {
    @Autowired private HubVehicles vehicles;
    @Autowired private FleetApi fleet;
    @Autowired private org.springframework.jdbc.core.simple.JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    private UUID vehicleId;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("HubVehicles IT");
        hubId = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'HubVehicles IT Hub', 'Aveiro', 40.64, -8.65, 10, 0)")
                    .params(hubId, org.id())
                    .update();
            return null;
        });
        vehicleId =
                fleet.registerIfAbsent(
                                "HUB-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Synthetic test bike"),
                                org.id(),
                                hubId)
                        .id();
    }

    @Test
    void candidatesAreScopedToTheCallerAndReturnTheFreshFleetState() {
        var candidates =
                TenantContext.call(
                        TenantContext.Scope.of(org.id()),
                        () -> vehicles.candidates(hubId, "ELECTRIC_BIKE"));

        assertThat(candidates)
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.id()).isEqualTo(vehicleId);
                    assertThat(candidate.organizationId()).isEqualTo(org.id());
                    assertThat(candidate.currentHubId()).isEqualTo(hubId);
                    assertThat(candidate.active()).isTrue();
                    assertThat(candidate.relocating()).isFalse();
                });
        assertThat(
                        TenantContext.call(
                                TenantContext.Scope.of(UUID.randomUUID()),
                                () -> vehicles.candidates(hubId, "ELECTRIC_BIKE")))
                .isEmpty();
        assertThat(
                        TenantContext.call(
                                TenantContext.Scope.of(org.id()),
                                () -> vehicles.candidates(UUID.randomUUID(), "ELECTRIC_BIKE")))
                .isEmpty();
    }

    @Test
    void lockByIdsRequiresAndJoinsTheCallersTransaction() {
        assertThatThrownBy(() ->
                        TenantContext.call(
                                TenantContext.Scope.of(org.id()),
                                () -> vehicles.lockByIds(hubId, "ELECTRIC_BIKE")))
                .isInstanceOf(IllegalTransactionStateException.class);

        var locked =
                TenantContext.call(
                        TenantContext.Scope.of(org.id()),
                        () -> tx.execute(status -> vehicles.lockByIds(hubId, "ELECTRIC_BIKE")));

        assertThat(locked).extracting(CandidateVehicle::id).containsExactly(vehicleId);
    }

    @Test
    void lockByIdsKeepsCandidatesThatMovedAwayAfterTheInitialSearch() {
        db.system(() -> {
            jdbc.sql(
                            "UPDATE vehicle SET current_hub_id = NULL, relocating_to_hub_id = ? WHERE id = ?")
                    .params(hubId, vehicleId)
                    .update();
            return null;
        });

        var locked =
                TenantContext.call(
                        TenantContext.Scope.of(org.id()),
                        () -> tx.execute(status -> vehicles.lockByIds(hubId, "ELECTRIC_BIKE")));

        assertThat(locked)
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.id()).isEqualTo(vehicleId);
                    assertThat(candidate.currentHubId()).isNull();
                    assertThat(candidate.relocating()).isTrue();
                });
    }
}
