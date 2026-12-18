package pt.ua.workwheels.fleet.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The 30 cells of the lifecycle matrix, copied from specs/WW-91-vehicle-activation/data-model.md
 * (not from the code). SAME: idempotent no-op; REFUSED: lifecycle conflict; otherwise {@code
 * STATE/active} after the operation.
 */
class VehicleLifecycleTest {
    private static final UUID ORGANIZATION = UUID.randomUUID();

    private static Vehicle vehicle(VehicleState state, boolean active) {
        return new Vehicle(
                UUID.randomUUID(),
                "WW-L-1",
                VehicleType.ELECTRIC_BIKE,
                state,
                active,
                Map.of("model", "Urban"),
                ORGANIZATION,
                null,
                null,
                3L);
    }

    @ParameterizedTest(name = "{0} active={1}: activate {2}, deactivate {3}, retire {4}")
    @CsvSource({
        "AVAILABLE,   false, AVAILABLE/true,   SAME,               RETIRED/false",
        "AVAILABLE,   true,  SAME,             AVAILABLE/false,    RETIRED/false",
        "RESERVED,    false, RESERVED/true,    SAME,               REFUSED",
        "RESERVED,    true,  SAME,             RESERVED/false,     REFUSED",
        "IN_USE,      false, IN_USE/true,      SAME,               REFUSED",
        "IN_USE,      true,  SAME,             REFUSED,            REFUSED",
        "MAINTENANCE, false, MAINTENANCE/true, SAME,               RETIRED/false",
        "MAINTENANCE, true,  SAME,             MAINTENANCE/false,  RETIRED/false",
        "RETIRED,     false, REFUSED,          REFUSED,            REFUSED",
        "RETIRED,     true,  REFUSED,          REFUSED,            REFUSED"
    })
    void theLifecycleMatrix(
            VehicleState state, boolean active, String activate, String deactivate, String retire) {
        Vehicle v = vehicle(state, active);
        assertCell(v, activate, () -> v.activate(3L));
        assertCell(v, deactivate, () -> v.deactivate(3L));
        assertCell(v, retire, () -> v.retire(3L));
    }

    private static void assertCell(
            Vehicle before, String expected, java.util.function.Supplier<Vehicle> operation) {
        if (expected.equals("REFUSED")) {
            assertThatThrownBy(operation::get)
                    .isInstanceOfSatisfying(
                            VehicleLifecycleConflictException.class,
                            e -> {
                                assertThat(e.currentState()).isEqualTo(before.state());
                                assertThat(e.active()).isEqualTo(before.active());
                            });
            return;
        }
        Vehicle after = operation.get();
        if (expected.equals("SAME")) {
            assertThat(after).isSameAs(before);
            return;
        }
        assertThat(after.state() + "/" + after.active()).isEqualTo(expected);
        assertThat(after.organizationId()).isEqualTo(ORGANIZATION);
    }

    @Test
    void retirementKeepsTheAllocationAndTheHub() {
        UUID hub = UUID.randomUUID();
        Vehicle parked = vehicle(VehicleState.AVAILABLE, true).atHub(hub);

        Vehicle retired = parked.retire(3L);

        assertThat(retired.currentHubId()).isEqualTo(hub);
        assertThat(retired.organizationId()).isEqualTo(ORGANIZATION);
    }

    @Test
    void aStaleVersionIsAConflictEvenForARepeatButRetiredComesFirst() {
        assertThatThrownBy(() -> vehicle(VehicleState.AVAILABLE, true).activate(2L))
                .isInstanceOf(VehicleVersionConflictException.class);
        assertThatThrownBy(() -> vehicle(VehicleState.RETIRED, false).activate(2L))
                .isInstanceOf(VehicleLifecycleConflictException.class);
    }

    @Test
    void theVersionIsMandatory() {
        assertThatThrownBy(() -> vehicle(VehicleState.AVAILABLE, true).deactivate(null))
                .isInstanceOf(VehicleValidationException.class);
    }

    @Test
    void confirmingRemovalDeallocatesARetiredVehicleAndClearsItsHub() {
        Vehicle retired = vehicle(VehicleState.AVAILABLE, true).atHub(UUID.randomUUID()).retire(3L);

        Vehicle removed = retired.confirmRemoval(3L);

        assertThat(removed.organizationId()).isNull();
        assertThat(removed.currentHubId()).isNull();
        assertThat(removed.state()).isEqualTo(VehicleState.RETIRED);
        // A repeat writes nothing, whatever the version (contract order: no-op before state).
        assertThat(removed.confirmRemoval(1L)).isSameAs(removed);
    }

    @ParameterizedTest
    @CsvSource({"AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE"})
    void onlyARetiredVehicleCanBeConfirmedAsRemoved(VehicleState state) {
        assertThatThrownBy(() -> vehicle(state, false).confirmRemoval(3L))
                .isInstanceOf(VehicleLifecycleConflictException.class);
    }

    @Test
    void confirmingRemovalWithAStaleVersionIsAConflict() {
        Vehicle retired = vehicle(VehicleState.AVAILABLE, true).retire(3L);

        assertThatThrownBy(() -> retired.confirmRemoval(2L))
                .isInstanceOf(VehicleVersionConflictException.class);
    }
}
