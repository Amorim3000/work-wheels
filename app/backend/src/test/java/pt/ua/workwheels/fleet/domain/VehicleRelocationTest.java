package pt.ua.workwheels.fleet.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import pt.ua.workwheels.fleet.api.RelocationOutcome;

/** WW-33: the transit marker and who may be relocated (FR-004, FR-005, FR-007, FR-010, FR-012). */
class VehicleRelocationTest {
    private static final UUID ORG = UUID.randomUUID();
    private static final UUID ORIGIN = UUID.randomUUID();
    private static final UUID DESTINATION = UUID.randomUUID();

    private static Vehicle vehicle(
            VehicleState state, UUID organization, UUID hub, UUID relocatingTo) {
        return new Vehicle(
                UUID.randomUUID(),
                "WW-R-1",
                VehicleType.ELECTRIC_BIKE,
                state,
                true,
                Map.of("model", "M"),
                organization,
                hub,
                relocatingTo,
                3L);
    }

    private static Vehicle atOrigin() {
        return vehicle(VehicleState.AVAILABLE, ORG, ORIGIN, null);
    }

    private static Vehicle inTransit(VehicleState state) {
        return vehicle(state, ORG, null, DESTINATION);
    }

    @Test
    void anAvailableVehicleAtTheOriginWithBothHubsOfItsOrganizationMayBeRelocated() {
        assertThat(atOrigin().relocationRefusal(ORIGIN, ORG, ORG)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "IN_USE, VEHICLE_IN_TRIP",
        "RESERVED, VEHICLE_NOT_RELOCATABLE",
        "MAINTENANCE, VEHICLE_NOT_RELOCATABLE",
        "RETIRED, VEHICLE_NOT_RELOCATABLE"
    })
    void onlyAnAvailableVehicleMayBeRelocated(VehicleState state, RelocationOutcome refusal) {
        assertThat(vehicle(state, ORG, ORIGIN, null).relocationRefusal(ORIGIN, ORG, ORG))
                .contains(refusal);
    }

    @Test
    void aTripIsReportedBeforeTheOtherReasons() {
        assertThat(
                        vehicle(VehicleState.IN_USE, ORG, null, null)
                                .relocationRefusal(ORIGIN, UUID.randomUUID(), ORG))
                .contains(RelocationOutcome.VEHICLE_IN_TRIP);
    }

    @Test
    void bothHubsMustBelongToTheVehiclesOrganization() {
        UUID other = UUID.randomUUID();
        assertThat(atOrigin().relocationRefusal(ORIGIN, other, ORG))
                .contains(RelocationOutcome.HUB_NOT_IN_VEHICLE_ORGANIZATION);
        assertThat(atOrigin().relocationRefusal(ORIGIN, ORG, other))
                .contains(RelocationOutcome.HUB_NOT_IN_VEHICLE_ORGANIZATION);
        assertThat(
                        vehicle(VehicleState.AVAILABLE, null, null, null)
                                .relocationRefusal(ORIGIN, ORG, ORG))
                .contains(RelocationOutcome.HUB_NOT_IN_VEHICLE_ORGANIZATION);
    }

    @Test
    void theVehicleMustBeAtTheOrigin() {
        assertThat(atOrigin().relocationRefusal(UUID.randomUUID(), ORG, ORG))
                .contains(RelocationOutcome.ORIGIN_MISMATCH);
        assertThat(inTransit(VehicleState.AVAILABLE).relocationRefusal(ORIGIN, ORG, ORG))
                .contains(RelocationOutcome.ORIGIN_MISMATCH);
    }

    @Test
    void startingLeavesTheHubAndMarksTheDestinationAndNothingElse() {
        Vehicle before = atOrigin();

        Vehicle after = before.startingRelocation(DESTINATION);

        assertThat(after.currentHubId()).isNull();
        assertThat(after.relocatingToHubId()).isEqualTo(DESTINATION);
        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields("currentHubId", "relocatingToHubId")
                .isEqualTo(before);
    }

    @Test
    void onlyAVehicleAtAHubCanStartARelocation() {
        assertThatThrownBy(() -> inTransit(VehicleState.AVAILABLE).startingRelocation(DESTINATION))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @EnumSource(
            value = VehicleState.class,
            names = {"AVAILABLE", "MAINTENANCE", "RETIRED"})
    void arrivingKeepsTheStateAndClearsTheMarker(VehicleState state) {
        Vehicle before = inTransit(state);

        Vehicle after = before.arrivedAt(DESTINATION);

        assertThat(after.currentHubId()).isEqualTo(DESTINATION);
        assertThat(after.relocatingToHubId()).isNull();
        assertThat(after.state()).isEqualTo(state);
        assertThat(after.active()).isEqualTo(before.active());
    }

    @Test
    void arrivingElsewhereThanTheMarkerSaysIsRefused() {
        assertThatThrownBy(() -> inTransit(VehicleState.AVAILABLE).arrivedAt(ORIGIN))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> atOrigin().arrivedAt(DESTINATION))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aVehicleInTransitIsNotAtTheOperatorsLocation() {
        assertThat(inTransit(VehicleState.AVAILABLE).placeableFromOperatorLocation()).isFalse();
        assertThatThrownBy(() -> inTransit(VehicleState.AVAILABLE).atHub(ORIGIN))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aVehicleInTransitCannotChangeOrganization() {
        assertThatThrownBy(() -> inTransit(VehicleState.AVAILABLE).allocatedTo(UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void otherChangesKeepTheMarker() {
        Vehicle v = inTransit(VehicleState.AVAILABLE);

        assertThat(v.markUnderMaintenance().relocatingToHubId()).isEqualTo(DESTINATION);
        assertThat(v.markUnderMaintenance().releaseFromMaintenance().relocatingToHubId())
                .isEqualTo(DESTINATION);
        assertThat(v.deactivate(3L).relocatingToHubId()).isEqualTo(DESTINATION);
        assertThat(v.retire(3L).relocatingToHubId()).isEqualTo(DESTINATION);
        assertThat(v.edit(null, "ELECTRIC_BIKE", Map.of("model", "N"), 3L).relocatingToHubId())
                .isEqualTo(DESTINATION);
    }

    /** A confirmed removal means the vehicle is gone: no orphan marker stays behind (FR-006a). */
    @Test
    void aConfirmedRemovalClearsTheMarker() {
        Vehicle retired = inTransit(VehicleState.RETIRED);

        Vehicle removed = retired.confirmRemoval(3L);

        assertThat(removed.organizationId()).isNull();
        assertThat(removed.relocatingToHubId()).isNull();
    }
}
