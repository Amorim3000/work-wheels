package pt.ua.workwheels.fleet.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Current hub of a vehicle (WW-105; D-05, XD-13, FR-010, FR-016). */
class VehicleHubTest {
    private static final UUID ORG = UUID.randomUUID();
    private static final UUID HUB = UUID.randomUUID();

    private static Vehicle vehicle(VehicleState state, UUID organization, UUID hub) {
        return new Vehicle(
                UUID.randomUUID(),
                "WW-H-1",
                VehicleType.ELECTRIC_BIKE,
                state,
                false,
                Map.of("model", "M"),
                organization,
                hub,
                null,
                2L);
    }

    @Test
    void aRegisteredVehicleIsAtTheOperatorsLocation() {
        assertThat(Vehicle.register("WW-H-1", "CARGO_BIKE", Map.of("model", "M")).currentHubId())
                .isNull();
    }

    @ParameterizedTest
    @EnumSource(
            value = VehicleState.class,
            names = {"AVAILABLE", "RESERVED", "MAINTENANCE"})
    void anAllocatedVehicleAtNoHubAndNotInATripIsPlaceable(VehicleState state) {
        Vehicle v = vehicle(state, ORG, null);

        assertThat(v.placeableFromOperatorLocation()).isTrue();
        Vehicle placed = v.atHub(HUB);
        assertThat(placed.currentHubId()).isEqualTo(HUB);
        assertThat(placed).usingRecursiveComparison().ignoringFields("currentHubId").isEqualTo(v);
    }

    @Test
    void notPlaceableWhenUnallocatedInATripOrAlreadyAtAHub() {
        assertThat(vehicle(VehicleState.AVAILABLE, null, null).placeableFromOperatorLocation())
                .isFalse();
        assertThat(vehicle(VehicleState.IN_USE, ORG, null).placeableFromOperatorLocation())
                .isFalse();
        assertThat(vehicle(VehicleState.RETIRED, ORG, null).placeableFromOperatorLocation())
                .isFalse();
        assertThat(vehicle(VehicleState.AVAILABLE, ORG, HUB).placeableFromOperatorLocation())
                .isFalse();
    }

    @Test
    void anUnallocatedVehicleCannotBeAtAHub() {
        assertThatThrownBy(() -> vehicle(VehicleState.AVAILABLE, null, null).atHub(HUB))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aVehicleAtAHubCannotBeParkedAtAnotherOneButRepeatingIsHarmless() {
        Vehicle at = vehicle(VehicleState.AVAILABLE, ORG, HUB);

        assertThatThrownBy(() -> at.atHub(UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(at.atHub(HUB)).isEqualTo(at);
    }

    @Test
    void leavingAHubClearsOnlyTheHub() {
        Vehicle left = vehicle(VehicleState.AVAILABLE, ORG, HUB).withoutHub();

        assertThat(left.currentHubId()).isNull();
        assertThat(left.organizationId()).isEqualTo(ORG);
    }

    @Test
    void editAndMaintenanceKeepTheCurrentHub() {
        Vehicle at = vehicle(VehicleState.AVAILABLE, ORG, HUB);

        assertThat(at.edit(null, "ELECTRIC_BIKE", Map.of("model", "N"), 2L).currentHubId())
                .isEqualTo(HUB);
        assertThat(at.markUnderMaintenance().currentHubId()).isEqualTo(HUB);
        assertThat(at.activatedForSeed().currentHubId()).isEqualTo(HUB);
    }

    @Test
    void aVehicleAtAHubCannotChangeOrganization() {
        Vehicle at = vehicle(VehicleState.AVAILABLE, ORG, HUB);

        assertThatThrownBy(() -> at.allocatedTo(UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(at.allocatedTo(ORG).currentHubId()).isEqualTo(HUB);
        assertThat(vehicle(VehicleState.AVAILABLE, null, null).allocatedTo(ORG).organizationId())
                .isEqualTo(ORG);
    }

    /** WW-118 FR-010: the vehicle of an overdue trip closed by the operator. */
    @Test
    void aVehicleRecoveredFromATripIsInMaintenanceAtNoHubAndKeepsItsOrganization() {
        Vehicle away = vehicle(VehicleState.IN_USE, ORG, null);
        Vehicle recovered = away.recoveredFromTrip();
        assertThat(recovered.state()).isEqualTo(VehicleState.MAINTENANCE);
        assertThat(recovered.currentHubId()).isNull();
        assertThat(recovered.organizationId()).isEqualTo(ORG);
        assertThat(recovered.active()).isEqualTo(away.active());
        assertThat(recovered.recoveredFromTrip()).isSameAs(recovered);
    }

    @Test
    void onlyAVehicleAwayOnATripCanBeRecovered() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> vehicle(VehicleState.IN_USE, ORG, HUB).recoveredFromTrip())
                .isInstanceOf(IllegalStateException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> vehicle(VehicleState.AVAILABLE, ORG, null).recoveredFromTrip())
                .isInstanceOf(IllegalStateException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> vehicle(VehicleState.IN_USE, null, null).recoveredFromTrip())
                .isInstanceOf(IllegalStateException.class);
    }
}
