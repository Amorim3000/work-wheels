package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.application.VehicleService;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * The contract other modules (telemetry, booking) code against, exercised through the public
 * interface only.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class FleetApiIT {
    @Autowired private FleetApi fleetApi;
    @Autowired private VehicleService service;
    @Autowired private VehicleFixtures db;

    private static String unique() {
        return "API-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Test setup has no caller either: it runs in the explicit operator scope (ADR 0016), like the
     * production caller of FleetApi.
     */
    private Vehicle register(String identifier, String type) {
        return TenantContext.system(
                () -> service.register(identifier, type, Map.of("model", "m"), null));
    }

    @Test
    void findsAVehicleByBusinessIdentifierAndNotByUnknownOnes() {
        String identifier = unique();
        var registered = register(identifier, "ELECTRIC_BIKE");

        var ref = fleetApi.findByIdentifier(identifier).orElseThrow();

        assertThat(ref.id()).isEqualTo(registered.id());
        assertThat(ref.identifier()).isEqualTo(identifier);
        assertThat(fleetApi.findByIdentifier("does-not-exist")).isEmpty();
    }

    @Test
    void lookupUsesTheSameCanonicalFormAsUniqueness() {
        String identifier = unique();
        var registered = register(identifier, "ELECTRIC_BIKE");

        assertThat(fleetApi.findByIdentifier(identifier.toLowerCase()).orElseThrow().id())
                .isEqualTo(registered.id());
        assertThat(
                        fleetApi.findByIdentifier(" " + identifier.toUpperCase() + " ")
                                .orElseThrow()
                                .id())
                .isEqualTo(registered.id());
    }

    @Test
    void findsASnapshotByIdAndNotAnUnknownId() {
        String identifier = unique();
        var registered = register(identifier, "ELECTRIC_BIKE");

        var snapshot = fleetApi.findById(registered.id()).orElseThrow();

        assertThat(snapshot.id()).isEqualTo(registered.id());
        assertThat(snapshot.identifier()).isEqualTo(identifier);
        assertThat(snapshot.state()).isEqualTo("AVAILABLE");
        assertThat(snapshot.active()).as("ADR 0013: a new vehicle is inactive").isFalse();
        assertThat(snapshot.organizationId()).isNull();
        assertThat(fleetApi.findById(UUID.randomUUID())).isEmpty();
    }

    @Test
    void markUnderMaintenanceIsIdempotentWhenManyCallersRaceOnTheSameVehicle() throws Exception {
        String identifier = unique();
        var registered = register(identifier, "ELECTRIC_BIKE");
        int callers = 8;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(callers);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < callers; i++) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            fleetApi.markUnderMaintenance(registered.id());
                            return null;
                        }));
            }
            start.countDown();
            for (var future : futures) {
                future.get(); // any lost optimistic-lock race would surface here
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(db.stored(identifier).getState()).isEqualTo("MAINTENANCE");
    }

    @Test
    void markUnderMaintenanceMovesActiveStatesAndIsIdempotent() {
        for (String from : new String[] {"AVAILABLE", "RESERVED", "IN_USE"}) {
            String identifier = unique();
            UUID id = register(identifier, "CARGO_BIKE").id();
            db.setState(identifier, from);

            fleetApi.markUnderMaintenance(id);
            long versionAfterFirst = db.stored(identifier).getVersion();
            fleetApi.markUnderMaintenance(id);

            assertThat(db.stored(identifier).getState())
                    .as("from %s", from)
                    .isEqualTo("MAINTENANCE");
            assertThat(db.stored(identifier).getVersion())
                    .as("second call is a no-op")
                    .isEqualTo(versionAfterFirst);
        }
    }

    @Test
    void markUnderMaintenanceLeavesRetiredAloneAndRejectsUnknownIds() {
        String identifier = unique();
        UUID id = register(identifier, "CARGO_BIKE").id();
        db.setState(identifier, "RETIRED");

        fleetApi.markUnderMaintenance(id);

        assertThat(db.stored(identifier).getState()).isEqualTo("RETIRED");
        assertThatThrownBy(() -> fleetApi.markUnderMaintenance(UUID.randomUUID()))
                .isInstanceOf(VehicleNotFoundException.class);
    }

    @Test
    void markUnderMaintenanceUnlessInUseMovesFreeVehiclesAndLeavesAVehicleInUseAlone() {
        for (String from : new String[] {"AVAILABLE", "RESERVED"}) {
            String identifier = unique();
            UUID id = register(identifier, "CARGO_BIKE").id();
            db.setState(identifier, from);

            fleetApi.markUnderMaintenanceUnlessInUse(
                    id, new MaintenanceChange(null, null, java.time.Instant.EPOCH));

            assertThat(db.stored(identifier).getState())
                    .as("from %s", from)
                    .isEqualTo("MAINTENANCE");
        }
        for (String untouched : new String[] {"IN_USE", "RETIRED", "MAINTENANCE"}) {
            String identifier = unique();
            UUID id = register(identifier, "CARGO_BIKE").id();
            db.setState(identifier, untouched);
            long version = db.stored(identifier).getVersion();

            fleetApi.markUnderMaintenanceUnlessInUse(
                    id, new MaintenanceChange(null, null, java.time.Instant.EPOCH));

            assertThat(db.stored(identifier).getState())
                    .as("from %s", untouched)
                    .isEqualTo(untouched);
            assertThat(db.stored(identifier).getVersion()).isEqualTo(version);
        }
        assertThatThrownBy(() ->
                        fleetApi.markUnderMaintenanceUnlessInUse(
                                UUID.randomUUID(),
                                new MaintenanceChange(null, null, java.time.Instant.EPOCH)))
                .isInstanceOf(VehicleNotFoundException.class);
    }

    // --- WW-35 (BR18): releaseFromMaintenance ---

    @Test
    void releaseFromMaintenanceMovesMaintenanceToAvailableAndKeepsTheActiveFlag() {
        for (boolean active : new boolean[] {true, false}) {
            String identifier = unique();
            UUID id = register(identifier, "CARGO_BIKE").id();
            db.setState(identifier, "MAINTENANCE");
            db.setActive(identifier, active);

            assertThat(
                            fleetApi.releaseFromMaintenance(
                                    id, new MaintenanceChange(null, null, java.time.Instant.EPOCH)))
                    .isTrue();

            assertThat(db.stored(identifier).getState()).isEqualTo("AVAILABLE");
            assertThat(db.stored(identifier).isActive())
                    .as("an inactive vehicle stays inactive (ADR 0013)")
                    .isEqualTo(active);
        }
    }

    @Test
    void releaseFromMaintenanceLeavesEveryOtherStateAloneAndRejectsUnknownIds() {
        for (String untouched : new String[] {"AVAILABLE", "RESERVED", "IN_USE", "RETIRED"}) {
            String identifier = unique();
            UUID id = register(identifier, "CARGO_BIKE").id();
            db.setState(identifier, untouched);
            long version = db.stored(identifier).getVersion();

            assertThat(
                            fleetApi.releaseFromMaintenance(
                                    id, new MaintenanceChange(null, null, java.time.Instant.EPOCH)))
                    .as("from %s", untouched)
                    .isFalse();

            assertThat(db.stored(identifier).getState()).isEqualTo(untouched);
            assertThat(db.stored(identifier).getVersion()).isEqualTo(version);
        }
        assertThatThrownBy(() ->
                        fleetApi.releaseFromMaintenance(
                                UUID.randomUUID(),
                                new MaintenanceChange(null, null, java.time.Instant.EPOCH)))
                .isInstanceOf(VehicleNotFoundException.class);
    }
}
