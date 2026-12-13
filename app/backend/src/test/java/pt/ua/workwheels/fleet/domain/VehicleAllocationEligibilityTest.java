package pt.ua.workwheels.fleet.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** WW-13 FR-004: what the allocation may take from the pool (tickets are checked separately). */
class VehicleAllocationEligibilityTest {

    @ParameterizedTest
    @EnumSource(VehicleState.class)
    void onlyAnAvailableVehicleOfThePoolIsEligibleWhateverItsActiveFlag(VehicleState state) {
        for (boolean active : new boolean[] {true, false}) {
            assertThat(vehicle(null, state, active).eligibleForAllocation())
                    .isEqualTo(state == VehicleState.AVAILABLE);
        }
    }

    @Test
    void anAllocatedVehicleIsNeverEligible() {
        assertThat(vehicle(UUID.randomUUID(), VehicleState.AVAILABLE, true).eligibleForAllocation())
                .isFalse();
    }

    private static Vehicle vehicle(UUID organization, VehicleState state, boolean active) {
        return new Vehicle(
                UUID.randomUUID(),
                "eligibility-1",
                VehicleType.ELECTRIC_BIKE,
                state,
                active,
                Map.of("model", "M"),
                organization,
                null,
                null,
                0L);
    }
}
