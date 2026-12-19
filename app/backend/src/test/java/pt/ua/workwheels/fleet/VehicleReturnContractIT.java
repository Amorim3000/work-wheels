package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.ReturnResult.Outcome;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-88 T010/T011: every outcome of {@code VehicleHubs.parkAtReturn} against PostgreSQL, as planned
 * in contracts/fleet-park-at-return.md: state table, repeat, precondition refusals (relocation
 * marker included), tenant isolation, history entry, untouched {@code active} flag, and the blocker
 * callback read once and only after the preconditions.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class VehicleReturnContractIT {
    @Autowired private VehicleHubs vehicles;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private HubFixtures fixtures;
    private UUID organization;
    private UUID otherOrganization;
    private UUID hub;

    enum Setup {
        IN_USE_IN_TRIP,
        MAINTENANCE_IN_TRIP,
        AVAILABLE_ALREADY_HERE,
        MAINTENANCE_ALREADY_HERE,
        IN_USE_AT_ANOTHER_HUB,
        AVAILABLE_AT_ANOTHER_HUB,
        RESERVED_HERE,
        RETIRED_IN_TRIP,
        RELOCATING,
        UNKNOWN_VEHICLE,
        VEHICLE_OF_ANOTHER_ORGANIZATION
    }

    enum Target {
        OWN_HUB_WITH_SPACE,
        OWN_FULL_HUB,
        HUB_OF_ANOTHER_ORGANIZATION,
        UNKNOWN_HUB
    }

    /** Setup, target, blocked, outcome, state after, at the target after, history rows, reads. */
    static Stream<Arguments> table() {
        return Stream.of(
                row(
                        Setup.IN_USE_IN_TRIP,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.PARKED,
                        "AVAILABLE",
                        true,
                        1,
                        1),
                row(
                        Setup.IN_USE_IN_TRIP,
                        Target.OWN_HUB_WITH_SPACE,
                        true,
                        Outcome.PARKED_IN_MAINTENANCE,
                        "MAINTENANCE",
                        true,
                        1,
                        1),
                row(
                        Setup.MAINTENANCE_IN_TRIP,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.PARKED_IN_MAINTENANCE,
                        "MAINTENANCE",
                        true,
                        0,
                        1),
                row(
                        Setup.AVAILABLE_ALREADY_HERE,
                        Target.OWN_HUB_WITH_SPACE,
                        true,
                        Outcome.PARKED,
                        "AVAILABLE",
                        true,
                        0,
                        0),
                row(
                        Setup.MAINTENANCE_ALREADY_HERE,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.PARKED_IN_MAINTENANCE,
                        "MAINTENANCE",
                        true,
                        0,
                        0),
                row(
                        Setup.IN_USE_IN_TRIP,
                        Target.OWN_FULL_HUB,
                        false,
                        Outcome.HUB_FULL,
                        "IN_USE",
                        false,
                        0,
                        1),
                row(
                        Setup.IN_USE_IN_TRIP,
                        Target.HUB_OF_ANOTHER_ORGANIZATION,
                        false,
                        Outcome.HUB_NOT_FOUND,
                        "IN_USE",
                        false,
                        0,
                        0),
                row(
                        Setup.IN_USE_IN_TRIP,
                        Target.UNKNOWN_HUB,
                        false,
                        Outcome.HUB_NOT_FOUND,
                        "IN_USE",
                        false,
                        0,
                        0),
                row(
                        Setup.IN_USE_AT_ANOTHER_HUB,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_PLACEABLE,
                        "IN_USE",
                        false,
                        0,
                        0),
                row(
                        Setup.AVAILABLE_AT_ANOTHER_HUB,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_PLACEABLE,
                        "AVAILABLE",
                        false,
                        0,
                        0),
                row(
                        Setup.RESERVED_HERE,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_PLACEABLE,
                        "RESERVED",
                        true,
                        0,
                        0),
                row(
                        Setup.RETIRED_IN_TRIP,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_PLACEABLE,
                        "RETIRED",
                        false,
                        0,
                        0),
                row(
                        Setup.RELOCATING,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_PLACEABLE,
                        "IN_USE",
                        false,
                        0,
                        0),
                row(
                        Setup.UNKNOWN_VEHICLE,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_FOUND,
                        null,
                        false,
                        0,
                        0),
                row(
                        Setup.VEHICLE_OF_ANOTHER_ORGANIZATION,
                        Target.OWN_HUB_WITH_SPACE,
                        false,
                        Outcome.VEHICLE_NOT_FOUND,
                        "IN_USE",
                        false,
                        0,
                        0));
    }

    private static Arguments row(
            Setup setup,
            Target target,
            boolean blocked,
            Outcome outcome,
            String stateAfter,
            boolean atTargetAfter,
            int historyRows,
            int blockerReads) {
        return Arguments.of(
                setup,
                target,
                blocked,
                outcome,
                stateAfter,
                atTargetAfter,
                historyRows,
                blockerReads);
    }

    @BeforeEach
    void organizations() {
        fixtures = new HubFixtures(jdbc, tx);
        organization = fixtures.clientOrganization("WW-88 return contract");
        otherOrganization = fixtures.clientOrganization("WW-88 return contract, other");
        hub = fixtures.hub(organization, "Return here", 10);
    }

    @ParameterizedTest(name = "{0} to {1}, blocked={2} -> {3}")
    @MethodSource("table")
    void parkAtReturnFollowsTheContractTable(
            Setup setup,
            Target target,
            boolean blocked,
            Outcome expected,
            String stateAfter,
            boolean atTargetAfter,
            int historyRows,
            int blockerReads) {
        UUID vehicle = vehicle(setup);
        UUID targetHub = hub(target);
        String[] before = row(vehicle);
        int occupancyBefore = targetHub == null ? 0 : occupancy(targetHub);
        AtomicInteger reads = new AtomicInteger();

        ReturnResult result =
                fixtures.in(
                        TenantContext.Scope.of(organization),
                        () ->
                                vehicles.parkAtReturn(
                                        vehicle,
                                        targetHub == null ? UUID.randomUUID() : targetHub,
                                        () -> {
                                            reads.incrementAndGet();
                                            return blocked;
                                        }));

        assertThat(result.outcome()).isEqualTo(expected);
        assertThat(reads.get()).as("blocker reads").isEqualTo(blockerReads);
        String[] after = row(vehicle);
        assertThat(after == null ? null : after[0]).as("state").isEqualTo(stateAfter);
        assertThat(history(vehicle)).as("history rows").isEqualTo(historyRows);
        if (after == null) return;
        assertThat(after[3]).as("active flag untouched").isEqualTo(before[3]);
        boolean written =
                historyRows > 0
                        || (expected == Outcome.PARKED_IN_MAINTENANCE
                                && !atTarget(before, targetHub));
        if (written) {
            assertThat(after[1]).isEqualTo(targetHub.toString());
            assertThat(result.resultingState()).isEqualTo(stateAfter);
            assertThat(occupancy(targetHub)).isEqualTo(occupancyBefore + 1);
            assertThat(Long.parseLong(after[2])).isGreaterThan(Long.parseLong(before[2]));
        } else {
            assertThat(after).as("nothing changed").containsExactly(before);
            if (targetHub != null) assertThat(occupancy(targetHub)).isEqualTo(occupancyBefore);
        }
        assertThat(atTarget(after, targetHub)).as("at the target hub").isEqualTo(atTargetAfter);
        if (historyRows == 1)
            assertThat(lastHistory(vehicle))
                    .containsExactly("TRIP_ENDED", before[0], stateAfter, "SYSTEM");
    }

    private UUID vehicle(Setup setup) {
        UUID elsewhere = fixtures.hub(organization, "Elsewhere", 10);
        return switch (setup) {
            case IN_USE_IN_TRIP -> fixtures.vehicle(organization, "IN_USE", true, null);
            case MAINTENANCE_IN_TRIP -> fixtures.vehicle(organization, "MAINTENANCE", true, null);
            case AVAILABLE_ALREADY_HERE -> fixtures.vehicle(organization, "AVAILABLE", true, hub);
            case MAINTENANCE_ALREADY_HERE ->
                    fixtures.vehicle(organization, "MAINTENANCE", true, hub);
            case IN_USE_AT_ANOTHER_HUB -> fixtures.vehicle(organization, "IN_USE", true, elsewhere);
            case AVAILABLE_AT_ANOTHER_HUB ->
                    fixtures.vehicle(organization, "AVAILABLE", true, elsewhere);
            case RESERVED_HERE -> fixtures.vehicle(organization, "RESERVED", true, hub);
            case RETIRED_IN_TRIP -> fixtures.vehicle(organization, "RETIRED", false, null);
            case RELOCATING -> {
                UUID id = fixtures.vehicle(organization, "IN_USE", true, null);
                fixtures.system(() ->
                        jdbc.sql("UPDATE vehicle SET relocating_to_hub_id=? WHERE id=?")
                                .params(elsewhere, id)
                                .update());
                yield id;
            }
            case UNKNOWN_VEHICLE -> UUID.randomUUID();
            case VEHICLE_OF_ANOTHER_ORGANIZATION ->
                    fixtures.vehicle(otherOrganization, "IN_USE", true, null);
        };
    }

    private UUID hub(Target target) {
        return switch (target) {
            case OWN_HUB_WITH_SPACE -> hub;
            case OWN_FULL_HUB -> {
                UUID full = fixtures.hub(organization, "Full", 1);
                fixtures.vehicle(organization, "AVAILABLE", true, full);
                yield full;
            }
            case HUB_OF_ANOTHER_ORGANIZATION -> fixtures.hub(otherOrganization, "Theirs", 10);
            case UNKNOWN_HUB -> null;
        };
    }

    private static boolean atTarget(String[] row, UUID targetHub) {
        return row != null && targetHub != null && targetHub.toString().equals(row[1]);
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

    private int occupancy(UUID targetHub) {
        return fixtures.occupancy(targetHub);
    }

    private int history(UUID vehicle) {
        Integer count =
                fixtures.system(() ->
                        jdbc.sql(
                                        "SELECT count(*)::int FROM vehicle_lifecycle_change WHERE vehicle_id=? AND cause='TRIP_ENDED'")
                                .param(vehicle)
                                .query(Integer.class)
                                .single());
        return count == null ? -1 : count;
    }

    private List<String> lastHistory(UUID vehicle) {
        return fixtures.system(() ->
                jdbc.sql(
                                "SELECT cause, from_state, to_state, actor_kind FROM vehicle_lifecycle_change WHERE vehicle_id=? AND cause='TRIP_ENDED'")
                        .param(vehicle)
                        .query((rs, n) ->
                                List.of(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getString(4)))
                        .single());
    }
}
