package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-87 T020: state table of the start effects on PostgreSQL (contracts/fleet-vehicle-effects.md):
 * each real change writes one history row with its cause and a new version; every refusal or repeat
 * changes nothing; a vehicle in maintenance is never released to AVAILABLE.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class VehicleStartEffectsContractIT {
    @Autowired private VehicleHubs vehicles;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private HubFixtures fixtures;
    private UUID organization;
    private UUID otherOrganization;
    private UUID hub;

    enum Operation {
        RESERVE(VehicleHubs::reserve),
        RELEASE(VehicleHubs::releaseReservation),
        LEAVE(VehicleHubs::leaveHubForTrip);

        final BiFunction<VehicleHubs, UUID, ReservationOutcome> call;

        Operation(BiFunction<VehicleHubs, UUID, ReservationOutcome> call) {
            this.call = call;
        }
    }

    enum Setup {
        AVAILABLE_AT_HUB,
        RESERVED_AT_HUB,
        RESERVED_BUT_DEACTIVATED,
        MAINTENANCE_AT_HUB,
        IN_USE,
        INACTIVE_AVAILABLE,
        AVAILABLE_AT_OPERATOR,
        RELOCATING,
        UNKNOWN,
        OTHER_ORGANIZATION
    }

    /** Operation, setup, outcome, state after, still at the hub, history cause (null: none). */
    static Stream<Arguments> table() {
        return Stream.of(
                row(
                        Operation.RESERVE,
                        Setup.AVAILABLE_AT_HUB,
                        ReservationOutcome.APPLIED,
                        "RESERVED",
                        true,
                        "BOOKING_WINDOW_OPENED"),
                row(
                        Operation.RESERVE,
                        Setup.RESERVED_AT_HUB,
                        ReservationOutcome.UNCHANGED,
                        "RESERVED",
                        true,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.MAINTENANCE_AT_HUB,
                        ReservationOutcome.NOT_APPLICABLE,
                        "MAINTENANCE",
                        true,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.IN_USE,
                        ReservationOutcome.NOT_APPLICABLE,
                        "IN_USE",
                        false,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.INACTIVE_AVAILABLE,
                        ReservationOutcome.NOT_APPLICABLE,
                        "AVAILABLE",
                        true,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.AVAILABLE_AT_OPERATOR,
                        ReservationOutcome.NOT_APPLICABLE,
                        "AVAILABLE",
                        false,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.RELOCATING,
                        ReservationOutcome.NOT_APPLICABLE,
                        "AVAILABLE",
                        false,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.UNKNOWN,
                        ReservationOutcome.VEHICLE_NOT_FOUND,
                        null,
                        false,
                        null),
                row(
                        Operation.RESERVE,
                        Setup.OTHER_ORGANIZATION,
                        ReservationOutcome.VEHICLE_NOT_FOUND,
                        "AVAILABLE",
                        false,
                        null),
                row(
                        Operation.RELEASE,
                        Setup.RESERVED_AT_HUB,
                        ReservationOutcome.APPLIED,
                        "AVAILABLE",
                        true,
                        "BOOKING_RELEASED"),
                row(
                        Operation.RELEASE,
                        Setup.AVAILABLE_AT_HUB,
                        ReservationOutcome.APPLIED,
                        "AVAILABLE",
                        true,
                        null),
                row(
                        Operation.RELEASE,
                        Setup.MAINTENANCE_AT_HUB,
                        ReservationOutcome.NOT_APPLICABLE,
                        "MAINTENANCE",
                        true,
                        null),
                row(
                        Operation.RELEASE,
                        Setup.IN_USE,
                        ReservationOutcome.NOT_APPLICABLE,
                        "IN_USE",
                        false,
                        null),
                row(
                        Operation.RELEASE,
                        Setup.OTHER_ORGANIZATION,
                        ReservationOutcome.VEHICLE_NOT_FOUND,
                        "AVAILABLE",
                        false,
                        null),
                row(
                        Operation.LEAVE,
                        Setup.RESERVED_AT_HUB,
                        ReservationOutcome.APPLIED,
                        "IN_USE",
                        false,
                        "TRIP_STARTED"),
                row(
                        Operation.LEAVE,
                        Setup.RESERVED_BUT_DEACTIVATED,
                        ReservationOutcome.NOT_APPLICABLE,
                        "RESERVED",
                        true,
                        null),
                row(
                        Operation.LEAVE,
                        Setup.AVAILABLE_AT_HUB,
                        ReservationOutcome.NOT_APPLICABLE,
                        "AVAILABLE",
                        true,
                        null),
                row(
                        Operation.LEAVE,
                        Setup.IN_USE,
                        ReservationOutcome.NOT_APPLICABLE,
                        "IN_USE",
                        false,
                        null),
                row(
                        Operation.LEAVE,
                        Setup.MAINTENANCE_AT_HUB,
                        ReservationOutcome.NOT_APPLICABLE,
                        "MAINTENANCE",
                        true,
                        null),
                row(
                        Operation.LEAVE,
                        Setup.UNKNOWN,
                        ReservationOutcome.VEHICLE_NOT_FOUND,
                        null,
                        false,
                        null));
    }

    private static Arguments row(
            Operation operation,
            Setup setup,
            ReservationOutcome outcome,
            String stateAfter,
            boolean atHubAfter,
            String cause) {
        return Arguments.of(operation, setup, outcome, stateAfter, atHubAfter, cause);
    }

    @BeforeEach
    void organizations() {
        fixtures = new HubFixtures(jdbc, tx);
        organization = fixtures.clientOrganization("WW-87 start effects");
        otherOrganization = fixtures.clientOrganization("WW-87 start effects, other");
        hub = fixtures.hub(organization, "Start here", 10);
    }

    @ParameterizedTest(name = "{0} on {1} -> {2}")
    @MethodSource("table")
    void startEffectsFollowTheStateTable(
            Operation operation,
            Setup setup,
            ReservationOutcome expected,
            String stateAfter,
            boolean atHubAfter,
            String cause) {
        UUID vehicle = vehicle(setup);
        String[] before = row(vehicle);

        ReservationOutcome outcome =
                fixtures.in(
                        TenantContext.Scope.of(organization),
                        () -> operation.call.apply(vehicles, vehicle));

        assertThat(outcome).isEqualTo(expected);
        String[] after = row(vehicle);
        assertThat(after == null ? null : after[0]).as("state").isEqualTo(stateAfter);
        if (after == null) return;
        assertThat(hub.toString().equals(after[1])).as("at the hub").isEqualTo(atHubAfter);
        assertThat(after[3]).as("active flag untouched").isEqualTo(before[3]);
        List<List<String>> history = history(vehicle);
        if (cause == null) {
            assertThat(history).as("no history for a refusal or repeat").isEmpty();
            assertThat(after).as("nothing changed").containsExactly(before);
        } else {
            assertThat(history).containsExactly(List.of(cause, before[0], stateAfter, after[2]));
            assertThat(Long.parseLong(after[2])).isEqualTo(Long.parseLong(before[2]) + 1);
        }
    }

    private UUID vehicle(Setup setup) {
        return switch (setup) {
            case AVAILABLE_AT_HUB -> fixtures.vehicle(organization, "AVAILABLE", true, hub);
            case RESERVED_AT_HUB -> fixtures.vehicle(organization, "RESERVED", true, hub);
            case RESERVED_BUT_DEACTIVATED -> fixtures.vehicle(organization, "RESERVED", false, hub);
            case MAINTENANCE_AT_HUB -> fixtures.vehicle(organization, "MAINTENANCE", true, hub);
            case IN_USE -> fixtures.vehicle(organization, "IN_USE", true, null);
            case INACTIVE_AVAILABLE -> fixtures.vehicle(organization, "AVAILABLE", false, hub);
            case AVAILABLE_AT_OPERATOR -> fixtures.vehicle(organization, "AVAILABLE", true, null);
            case RELOCATING -> {
                UUID id = fixtures.vehicle(organization, "AVAILABLE", true, null);
                UUID destination = fixtures.hub(organization, "Destination", 10);
                fixtures.system(() ->
                        jdbc.sql("UPDATE vehicle SET relocating_to_hub_id=? WHERE id=?")
                                .params(destination, id)
                                .update());
                yield id;
            }
            case UNKNOWN -> UUID.randomUUID();
            case OTHER_ORGANIZATION -> fixtures.vehicle(otherOrganization, "AVAILABLE", true, null);
        };
    }

    /** state, current hub, version, active; null when the row does not exist. */
    private String[] row(UUID vehicle) {
        List<String[]> rows =
                fixtures.system(() ->
                        jdbc.sql(
                                        "SELECT state, current_hub_id::text, version::text, active::text FROM vehicle WHERE id=?")
                                .param(vehicle)
                                .query((rs, n) ->
                                        new String[] {
                                            rs.getString(1),
                                            rs.getString(2),
                                            rs.getString(3),
                                            rs.getString(4)
                                        })
                                .list());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** cause, from, to, version of each history row written by the operation. */
    private List<List<String>> history(UUID vehicle) {
        return fixtures.system(() ->
                jdbc.sql(
                                "SELECT cause, from_state, to_state, vehicle_version::text FROM vehicle_lifecycle_change WHERE vehicle_id=? AND cause NOT IN ('REGISTER','BASELINE','ALLOCATED') ORDER BY vehicle_version")
                        .param(vehicle)
                        .query((rs, n) ->
                                List.of(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getString(4)))
                        .list());
    }
}
