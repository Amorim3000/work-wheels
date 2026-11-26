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
import pt.ua.workwheels.fleet.application.VehicleService;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** The contract other modules (telemetry, booking) code against, exercised through the public interface only. */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class FleetApiIT {
    @Autowired
    private FleetApi fleetApi;
    @Autowired
    private VehicleService service;
    @Autowired
    private VehicleFixtures db;

    private static String unique() {
        return "API-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void findsAVehicleByBusinessIdentifierAndNotByUnknownOnes() {
        String identifier = unique();
        var registered = service.register(identifier, "ELECTRIC_BIKE", Map.of("model", "m"));

        var ref = fleetApi.findByIdentifier(identifier).orElseThrow();

        assertThat(ref.id()).isEqualTo(registered.id());
        assertThat(ref.identifier()).isEqualTo(identifier);
        assertThat(fleetApi.findByIdentifier("does-not-exist")).isEmpty();
    }

    @Test
    void lookupUsesTheSameCanonicalFormAsUniqueness() {
        String identifier = unique();
        var registered = service.register(identifier, "ELECTRIC_BIKE", Map.of("model", "m"));

        assertThat(fleetApi.findByIdentifier(identifier.toLowerCase()).orElseThrow().id()).isEqualTo(registered.id());
        assertThat(fleetApi.findByIdentifier(" " + identifier.toUpperCase() + " ").orElseThrow().id()).isEqualTo(registered.id());
    }

    @Test
    void markUnderMaintenanceMovesActiveStatesAndIsIdempotent() {
        for (String from : new String[] {"AVAILABLE", "RESERVED", "IN_USE"}) {
            String identifier = unique();
            UUID id = service.register(identifier, "CARGO_BIKE", Map.of("model", "m")).id();
            db.setState(identifier, from);

            fleetApi.markUnderMaintenance(id);
            long versionAfterFirst = db.stored(identifier).getVersion();
            fleetApi.markUnderMaintenance(id);

            assertThat(db.stored(identifier).getState()).as("from %s", from).isEqualTo("MAINTENANCE");
            assertThat(db.stored(identifier).getVersion()).as("second call is a no-op").isEqualTo(versionAfterFirst);
        }
    }

    @Test
    void markUnderMaintenanceLeavesRetiredAloneAndRejectsUnknownIds() {
        String identifier = unique();
        UUID id = service.register(identifier, "CARGO_BIKE", Map.of("model", "m")).id();
        db.setState(identifier, "RETIRED");

        fleetApi.markUnderMaintenance(id);

        assertThat(db.stored(identifier).getState()).isEqualTo("RETIRED");
        assertThatThrownBy(() -> fleetApi.markUnderMaintenance(UUID.randomUUID())).isInstanceOf(VehicleNotFoundException.class);
    }
}
