package pt.ua.workwheels.fleet.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Pure domain rules (no Spring). Expected values are written from the contract, not derived from
 * the code.
 */
class VehicleTest {
    private static final Map<String, String> MODEL = Map.of("model", "Test-E1");

    private static Vehicle vehicle(VehicleState state, VehicleType type) {
        return new Vehicle(
                UUID.randomUUID(),
                "WW-U-1",
                type,
                state,
                true,
                MODEL,
                UUID.randomUUID(),
                null,
                null,
                3L);
    }

    private static java.util.List<String> fieldsOf(Throwable t) {
        return ((VehicleValidationException) t).fields().stream().map(FieldError::field).toList();
    }

    @Test
    void tripStartLeavesHubAndMarksVehicleInUseWithoutChangingActivation() {
        UUID hub = UUID.randomUUID();
        Vehicle atHub =
                new Vehicle(
                        UUID.randomUUID(),
                        "WW-T-1",
                        VehicleType.ELECTRIC_BIKE,
                        VehicleState.RESERVED,
                        true,
                        MODEL,
                        UUID.randomUUID(),
                        hub,
                        null,
                        3L);

        Vehicle inUse = atHub.leaveHubForTrip();

        assertThat(inUse.state()).isEqualTo(VehicleState.IN_USE);
        assertThat(inUse.currentHubId()).isNull();
        assertThat(inUse.active()).isTrue();
        assertThat(atHub.reserve()).isSameAs(atHub);
        assertThat(inUse.releaseReservation()).isSameAs(inUse);
    }

    @Test
    void tripCanStartFromAvailableWhenWindowClockHasNotReservedItYet() {
        UUID hub = UUID.randomUUID();
        Vehicle atHub =
                new Vehicle(
                        UUID.randomUUID(),
                        "WW-T-2",
                        VehicleType.ELECTRIC_BIKE,
                        VehicleState.AVAILABLE,
                        true,
                        MODEL,
                        UUID.randomUUID(),
                        hub,
                        null,
                        3L);

        Vehicle inUse = atHub.leaveHubForTrip();

        assertThat(inUse.state()).isEqualTo(VehicleState.IN_USE);
        assertThat(inUse.currentHubId()).isNull();
        assertThat(inUse.active()).isTrue();
    }

    @Test
    void registeredVehicleIsAvailableUnallocatedWithGivenData() {
        Vehicle v = Vehicle.register("WW-U-1", "CARGO_BIKE", Map.of("model", "M", "colour", "red"));

        assertThat(v.state()).isEqualTo(VehicleState.AVAILABLE);
        assertThat(v.active())
                .as("ADR 0013: new vehicles are inactive, independent of state")
                .isFalse();
        assertThat(v.type()).isEqualTo(VehicleType.CARGO_BIKE);
        assertThat(v.organizationId()).isNull();
        assertThat(v.attributes())
                .containsOnly(Map.entry("model", "M"), Map.entry("colour", "red"));
        assertThat(v.id()).isNotNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ab", "-leading", ".dot", "has space", "semi;colon", "ünï"})
    void invalidIdentifierIsRejectedOnField(String identifier) {
        assertThatThrownBy(() -> Vehicle.register(identifier, "ELECTRIC_BIKE", MODEL))
                .isInstanceOf(VehicleValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("identifier"));
    }

    @Test
    void identifierLengthBoundaries() {
        assertThat(Vehicle.register("abc", "ELECTRIC_BIKE", MODEL).identifier()).isEqualTo("abc");
        assertThat(Vehicle.register("a".repeat(64), "ELECTRIC_BIKE", MODEL).identifier())
                .hasSize(64);
        assertThatThrownBy(() -> Vehicle.register("a".repeat(65), "ELECTRIC_BIKE", MODEL))
                .isInstanceOf(VehicleValidationException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"HOVERBOARD", "electric_bike", "ELECTRIC_BIKE "})
    void invalidTypeIsRejectedOnField(String type) {
        assertThatThrownBy(() -> Vehicle.register("WW-U-1", type, MODEL))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("type"));
    }

    @Test
    void missingOrBlankModelIsRejected() {
        assertThatThrownBy(() -> Vehicle.register("WW-U-1", "ELECTRIC_BIKE", null))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.model"));
        assertThatThrownBy(
                        () -> Vehicle.register("WW-U-1", "ELECTRIC_BIKE", Map.of("colour", "red")))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.model"));
        assertThatThrownBy(() -> Vehicle.register("WW-U-1", "ELECTRIC_BIKE", Map.of("model", "  ")))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.model"));
        assertThatThrownBy(() ->
                        Vehicle.register(
                                "WW-U-1", "ELECTRIC_BIKE", Map.of("model", "m".repeat(81))))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.model"));
        assertThat(
                        Vehicle.register("WW-U-1", "ELECTRIC_BIKE", Map.of("model", "m".repeat(80)))
                                .attributes())
                .hasSize(1);
    }

    @Test
    void attributeKeyValueAndCountLimits() {
        assertThatThrownBy(() ->
                        Vehicle.register(
                                "WW-U-1", "ELECTRIC_BIKE", Map.of("model", "m", "Bad-Key", "x")))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.Bad-Key"));
        assertThatThrownBy(() ->
                        Vehicle.register(
                                "WW-U-1",
                                "ELECTRIC_BIKE",
                                Map.of("model", "m", "colour", "x".repeat(121))))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.colour"));
        Map<String, String> nullValue = new HashMap<>(MODEL);
        nullValue.put("colour", null);
        assertThatThrownBy(() -> Vehicle.register("WW-U-1", "ELECTRIC_BIKE", nullValue))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.colour"));

        Map<String, String> twenty =
                IntStream.range(0, 19).boxed().collect(Collectors.toMap(i -> "k" + i, i -> "v"));
        twenty.put("model", "m");
        assertThat(Vehicle.register("WW-U-1", "ELECTRIC_BIKE", twenty).attributes()).hasSize(20);
        twenty.put("extra", "v");
        assertThatThrownBy(() -> Vehicle.register("WW-U-1", "ELECTRIC_BIKE", twenty))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes"));
    }

    @Test
    void everyViolationIsReportedTogether() {
        assertThatThrownBy(() -> Vehicle.register("", "NOPE", Map.of()))
                .satisfies(e ->
                        assertThat(fieldsOf(e))
                                .containsExactlyInAnyOrder(
                                        "identifier", "type", "attributes.model"));
    }

    @ParameterizedTest
    @EnumSource(
            value = VehicleState.class,
            names = {"AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE"})
    void attributeEditKeepsStateOrganizationAndIdentityInEveryEditableState(VehicleState state) {
        Vehicle before = vehicle(state, VehicleType.ELECTRIC_BIKE);

        Vehicle after = before.edit("WW-U-1", "ELECTRIC_BIKE", Map.of("model", "Edited"), 3L);

        assertThat(after.attributes()).containsOnly(Map.entry("model", "Edited"));
        assertThat(after.state()).isEqualTo(state);
        assertThat(after.organizationId()).isEqualTo(before.organizationId());
        assertThat(after.id()).isEqualTo(before.id());
        assertThat(after.identifier()).isEqualTo("WW-U-1");
    }

    @Test
    void typeCanChangeOnlyWhileAvailable() {
        Vehicle available = vehicle(VehicleState.AVAILABLE, VehicleType.ELECTRIC_BIKE);
        assertThat(available.edit(null, "CARGO_BIKE", MODEL, 3L).type())
                .isEqualTo(VehicleType.CARGO_BIKE);

        for (VehicleState state :
                new VehicleState[] {
                    VehicleState.RESERVED, VehicleState.IN_USE, VehicleState.MAINTENANCE
                }) {
            Vehicle locked = vehicle(state, VehicleType.ELECTRIC_BIKE);
            assertThatThrownBy(() -> locked.edit(null, "CARGO_BIKE", MODEL, 3L))
                    .isInstanceOf(VehicleTypeLockedException.class);
        }
    }

    @Test
    void retiredVehicleCannotBeEdited() {
        assertThatThrownBy(() ->
                        vehicle(VehicleState.RETIRED, VehicleType.ELECTRIC_BIKE)
                                .edit(null, "ELECTRIC_BIKE", MODEL, 3L))
                .isInstanceOf(VehicleNotEditableException.class);
    }

    @Test
    void identifierIsImmutableButMayBeOmittedOrRepeated() {
        Vehicle v = vehicle(VehicleState.AVAILABLE, VehicleType.ELECTRIC_BIKE);
        assertThatThrownBy(() -> v.edit("OTHER-ID", "ELECTRIC_BIKE", MODEL, 3L))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("identifier"));
        assertThat(v.edit(null, "ELECTRIC_BIKE", MODEL, 3L).identifier()).isEqualTo("WW-U-1");
        assertThat(v.edit("WW-U-1", "ELECTRIC_BIKE", MODEL, 3L).identifier()).isEqualTo("WW-U-1");
    }

    @Test
    void invalidEditIsRejectedBeforeStateRules() {
        assertThatThrownBy(() ->
                        vehicle(VehicleState.RETIRED, VehicleType.ELECTRIC_BIKE)
                                .edit(null, "HOVERBOARD", MODEL, 3L))
                .isInstanceOf(VehicleValidationException.class);
        assertThatThrownBy(() ->
                        vehicle(VehicleState.AVAILABLE, VehicleType.ELECTRIC_BIKE)
                                .edit(null, "CARGO_BIKE", Map.of(), 3L))
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("attributes.model"));
    }

    @Test
    void staleVersionIsRejectedAndMatchingVersionAccepted() {
        Vehicle v = vehicle(VehicleState.AVAILABLE, VehicleType.ELECTRIC_BIKE);
        assertThatThrownBy(() -> v.edit(null, "ELECTRIC_BIKE", MODEL, 2L))
                .isInstanceOf(VehicleVersionConflictException.class);
        assertThat(v.edit(null, "ELECTRIC_BIKE", MODEL, 3L)).isNotNull();
    }

    /**
     * Contract change (H13 PROPOSED): the version used to be optional; an absent one is now a field
     * error.
     */
    @Test
    void absentVersionIsAValidationErrorOnFieldVersion() {
        Vehicle v = vehicle(VehicleState.AVAILABLE, VehicleType.ELECTRIC_BIKE);
        assertThatThrownBy(() -> v.edit(null, "ELECTRIC_BIKE", MODEL, null))
                .isInstanceOf(VehicleValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("version"));
    }

    @ParameterizedTest
    @EnumSource(VehicleState.class)
    void editAndMaintenanceNeverChangeTheActiveFlag(VehicleState state) {
        for (boolean active : new boolean[] {true, false}) {
            Vehicle v =
                    new Vehicle(
                            UUID.randomUUID(),
                            "WW-U-1",
                            VehicleType.ELECTRIC_BIKE,
                            state,
                            active,
                            MODEL,
                            null,
                            null,
                            null,
                            3L);
            if (state != VehicleState.RETIRED) {
                assertThat(v.edit(null, "ELECTRIC_BIKE", Map.of("model", "New"), 3L).active())
                        .isEqualTo(active);
            }
            assertThat(v.markUnderMaintenance().active()).isEqualTo(active);
        }
    }

    @Test
    void identifierIsTrimmedAndComparedCaseInsensitivelyOnEdit() {
        assertThat(Vehicle.register("  WW-U-1 ", "ELECTRIC_BIKE", MODEL).identifier())
                .isEqualTo("WW-U-1");
        Vehicle v = vehicle(VehicleState.AVAILABLE, VehicleType.ELECTRIC_BIKE);
        assertThat(v.edit(" ww-u-1 ", "ELECTRIC_BIKE", MODEL, 3L).identifier()).isEqualTo("WW-U-1");
        assertThatThrownBy(() -> v.edit("WW-U-2", "ELECTRIC_BIKE", MODEL, 3L))
                .isInstanceOf(VehicleValidationException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "AVAILABLE,MAINTENANCE",
        "RESERVED,MAINTENANCE",
        "IN_USE,MAINTENANCE",
        "MAINTENANCE,MAINTENANCE",
        "RETIRED,RETIRED"
    })
    void markUnderMaintenanceIsIdempotentAndLeavesRetiredAlone(
            VehicleState from, VehicleState expected) {
        Vehicle once = vehicle(from, VehicleType.CARGO_BIKE).markUnderMaintenance();

        assertThat(once.state()).isEqualTo(expected);
        assertThat(once.markUnderMaintenance()).isEqualTo(once);
    }

    // --- WW-35 (BR18): leaving maintenance ---

    @ParameterizedTest
    @CsvSource({
        "MAINTENANCE,AVAILABLE",
        "AVAILABLE,AVAILABLE",
        "RESERVED,RESERVED",
        "IN_USE,IN_USE",
        "RETIRED,RETIRED"
    })
    void br18ReleaseMovesOnlyMaintenanceToAvailable(VehicleState from, VehicleState expected) {
        Vehicle before = vehicle(from, VehicleType.CARGO_BIKE);

        Vehicle after = before.releaseFromMaintenance();

        assertThat(after.state()).isEqualTo(expected);
        if (from != VehicleState.MAINTENANCE) {
            assertThat(after).as("nothing else to do: the same value").isSameAs(before);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void br18ReleaseNeverChangesTheActiveFlagSoAnInactiveVehicleStaysInactive(boolean active) {
        Vehicle inMaintenance =
                new Vehicle(
                        UUID.randomUUID(),
                        "WW-U-1",
                        VehicleType.ELECTRIC_BIKE,
                        VehicleState.MAINTENANCE,
                        active,
                        MODEL,
                        null,
                        null,
                        null,
                        3L);

        Vehicle released = inMaintenance.releaseFromMaintenance();

        assertThat(released.state()).isEqualTo(VehicleState.AVAILABLE);
        assertThat(released.active()).isEqualTo(active);
        assertThat(released.version()).isEqualTo(3L);
    }
}
