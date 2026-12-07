package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * WW-26 read model (FR-O3 monitoring, FR-O5), independent of the database. The expected numbers are
 * counted by hand from the fixture below, never computed with the code under test.
 */
class FleetOverviewTest {
    private static final List<String> STATES =
            List.of("AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE", "RETIRED");
    private static final List<String> TYPES = List.of("ELECTRIC_BIKE", "CARGO_BIKE");
    private static final UUID HOSPITAL = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID UNIVERSITY = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final UUID EMPTY_CLIENT =
            UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID OPERATOR = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
    private static final List<Client> CLIENTS =
            List.of(
                    new Client(EMPTY_CLIENT, "Clinica Vazia"),
                    new Client(HOSPITAL, "Hospital da Ria"),
                    new Client(UNIVERSITY, "Universidade de Aveiro"));

    private static VehicleFacts v(String type, String state, boolean active, UUID organization) {
        return new VehicleFacts(type, state, active, organization);
    }

    /**
     * Every lifecycle state, both values of the active flag, both types, two clients, unallocated
     * vehicles and one vehicle of a non-client organization.
     *
     * <pre>
     * Hospital:    AVAILABLE e-bike active, RESERVED e-bike active, IN_USE cargo inactive,
     *              MAINTENANCE e-bike inactive, RETIRED cargo inactive           (5, 1 available)
     * University:  MAINTENANCE cargo active, RETIRED e-bike inactive              (2, 0 available)
     * Unallocated: AVAILABLE e-bike inactive, AVAILABLE cargo inactive, IN_USE e-bike active (3)
     * Operator:    RESERVED e-bike active                                         (1)
     * </pre>
     */
    private static List<VehicleFacts> fixture() {
        return List.of(
                v("ELECTRIC_BIKE", "AVAILABLE", true, HOSPITAL),
                v("ELECTRIC_BIKE", "RESERVED", true, HOSPITAL),
                v("CARGO_BIKE", "IN_USE", false, HOSPITAL),
                v("ELECTRIC_BIKE", "MAINTENANCE", false, HOSPITAL),
                v("CARGO_BIKE", "RETIRED", false, HOSPITAL),
                v("CARGO_BIKE", "MAINTENANCE", true, UNIVERSITY),
                v("ELECTRIC_BIKE", "RETIRED", false, UNIVERSITY),
                v("ELECTRIC_BIKE", "AVAILABLE", false, null),
                v("CARGO_BIKE", "AVAILABLE", false, null),
                v("ELECTRIC_BIKE", "IN_USE", true, null),
                v("ELECTRIC_BIKE", "RESERVED", true, OPERATOR));
    }

    private static FleetOverview overview(DashboardFilter filter) {
        return overview(fixture(), filter, ShortagePolicy.defaults());
    }

    private static FleetOverview overview(
            List<VehicleFacts> vehicles, DashboardFilter filter, ShortagePolicy policy) {
        return FleetOverview.of(STATES, TYPES, vehicles, CLIENTS, filter, policy);
    }

    private static ClientCount row(FleetOverview overview, UUID client) {
        return overview.clients().stream()
                .filter(c -> c.clientId().equals(client))
                .findFirst()
                .orElseThrow();
    }

    // --- AC1: each vehicle once, in one lifecycle state; active flag apart ---

    @Test
    void frO3Ac1EachVehicleIsCountedInExactlyOneLifecycleState() {
        FleetOverview overview = overview(DashboardFilter.none());

        assertThat(overview.total()).isEqualTo(11);
        assertThat(overview.byState())
                .containsExactly(
                        Map.entry("AVAILABLE", 3L),
                        Map.entry("RESERVED", 2L),
                        Map.entry("IN_USE", 2L),
                        Map.entry("MAINTENANCE", 2L),
                        Map.entry("RETIRED", 2L));
        assertThat(overview.byState().values().stream().mapToLong(Long::longValue).sum())
                .isEqualTo(overview.total());
    }

    @Test
    void frO3Ac1AllFiveStatesAreListedInTheFleetOrderEvenWhenZero() {
        FleetOverview overview =
                overview(
                        List.of(v("ELECTRIC_BIKE", "AVAILABLE", false, null)),
                        DashboardFilter.none(),
                        ShortagePolicy.defaults());

        assertThat(overview.byState().keySet()).containsExactlyElementsOf(STATES);
        assertThat(overview.byState())
                .containsEntry("AVAILABLE", 1L)
                .containsEntry("RESERVED", 0L)
                .containsEntry("IN_USE", 0L)
                .containsEntry("MAINTENANCE", 0L)
                .containsEntry("RETIRED", 0L);
    }

    @Test
    void frO3Ac1ActiveAndInactiveAreCountedApartFromTheStatesAndAddUpToTheTotal() {
        FleetOverview overview = overview(DashboardFilter.none());

        assertThat(overview.active()).isEqualTo(5);
        assertThat(overview.inactive()).isEqualTo(6);
        assertThat(overview.active() + overview.inactive()).isEqualTo(overview.total());
        assertThat(overview.byState()).doesNotContainKeys("INACTIVE", "ACTIVE");
    }

    @Test
    void frO5CountsPerTypeListEveryTypeAndAddUpToTheTotal() {
        FleetOverview overview = overview(DashboardFilter.none());

        assertThat(overview.byType())
                .containsExactly(Map.entry("ELECTRIC_BIKE", 7L), Map.entry("CARGO_BIKE", 4L));
    }

    @Test
    void anEmptyFleetHasRealZerosAndEveryClientIsShort() {
        FleetOverview overview =
                overview(List.of(), DashboardFilter.none(), ShortagePolicy.defaults());

        assertThat(overview.total()).isZero();
        assertThat(overview.byState().values()).containsOnly(0L);
        assertThat(overview.unallocated()).isZero();
        assertThat(overview.clients()).allMatch(ClientCount::shortage);
        assertThat(overview.shortages()).isEqualTo(3);
    }

    // --- AC2: client and type filters ---

    @Test
    void ac2AClientFilterCountsOnlyThatClientsVehicles() {
        FleetOverview overview = overview(new DashboardFilter(HOSPITAL, null));

        assertThat(overview.total()).isEqualTo(5);
        assertThat(overview.byState())
                .containsExactly(
                        Map.entry("AVAILABLE", 1L),
                        Map.entry("RESERVED", 1L),
                        Map.entry("IN_USE", 1L),
                        Map.entry("MAINTENANCE", 1L),
                        Map.entry("RETIRED", 1L));
        assertThat(overview.active()).isEqualTo(2);
        assertThat(overview.inactive()).isEqualTo(3);
        assertThat(overview.byType())
                .containsExactly(Map.entry("ELECTRIC_BIKE", 3L), Map.entry("CARGO_BIKE", 2L));
        assertThat(overview.clients()).extracting(ClientCount::clientId).containsExactly(HOSPITAL);
    }

    @Test
    void ac2AClientFilterExcludesUnallocatedVehiclesAndSaysSoInsteadOfZero() {
        FleetOverview overview = overview(new DashboardFilter(UNIVERSITY, null));

        assertThat(overview.total()).isEqualTo(2);
        assertThat(overview.unallocated()).as("excluded, not 0").isNull();
        assertThat(overview.otherOrganizations()).as("excluded, not 0").isNull();
    }

    @Test
    void ac2ATypeFilterCountsOnlyMatchingVehiclesInEveryGroup() {
        FleetOverview overview = overview(new DashboardFilter(null, "CARGO_BIKE"));

        assertThat(overview.total()).isEqualTo(4);
        assertThat(overview.byState())
                .containsExactly(
                        Map.entry("AVAILABLE", 1L),
                        Map.entry("RESERVED", 0L),
                        Map.entry("IN_USE", 1L),
                        Map.entry("MAINTENANCE", 1L),
                        Map.entry("RETIRED", 1L));
        assertThat(overview.active()).isEqualTo(1);
        assertThat(overview.inactive()).isEqualTo(3);
        assertThat(overview.byType())
                .containsExactly(Map.entry("ELECTRIC_BIKE", 0L), Map.entry("CARGO_BIKE", 4L));
        assertThat(overview.unallocated()).isEqualTo(1);
        assertThat(row(overview, HOSPITAL).total()).isEqualTo(2);
        assertThat(row(overview, UNIVERSITY).total()).isEqualTo(1);
    }

    @Test
    void ac2BothFiltersCountOnlyVehiclesMatchingBoth() {
        FleetOverview overview = overview(new DashboardFilter(HOSPITAL, "ELECTRIC_BIKE"));

        assertThat(overview.total()).isEqualTo(3);
        assertThat(overview.byState())
                .containsEntry("AVAILABLE", 1L)
                .containsEntry("RESERVED", 1L)
                .containsEntry("IN_USE", 0L)
                .containsEntry("MAINTENANCE", 1L)
                .containsEntry("RETIRED", 0L);
    }

    @Test
    void w26D6WithoutAClientFilterUnallocatedVehiclesAreCountedAndHaveTheirOwnCount() {
        FleetOverview overview = overview(DashboardFilter.none());

        assertThat(overview.unallocated()).isEqualTo(3);
        assertThat(overview.otherOrganizations()).isEqualTo(1);
        long clientTotals = overview.clients().stream().mapToLong(ClientCount::total).sum();
        assertThat(clientTotals + overview.unallocated() + overview.otherOrganizations())
                .isEqualTo(overview.total());
    }

    @Test
    void withoutAClientFilterEveryClientHasARowInDirectoryOrder() {
        FleetOverview overview = overview(DashboardFilter.none());

        assertThat(overview.clients())
                .extracting(ClientCount::name)
                .containsExactly("Clinica Vazia", "Hospital da Ria", "Universidade de Aveiro");
        assertThat(row(overview, EMPTY_CLIENT).total()).isZero();
    }

    // --- AC3: shortage ---

    @Test
    void ac3AClientWithoutAnAvailableVehicleIsAShortageAndOneWithAnAvailableVehicleIsNot() {
        FleetOverview overview = overview(DashboardFilter.none());

        assertThat(row(overview, HOSPITAL).available()).isEqualTo(1);
        assertThat(row(overview, HOSPITAL).shortage()).isFalse();
        // Maintenance and retired vehicles are not available.
        assertThat(row(overview, UNIVERSITY).available()).isZero();
        assertThat(row(overview, UNIVERSITY).shortage()).isTrue();
        // A client with no vehicle at all has no available vehicle either.
        assertThat(row(overview, EMPTY_CLIENT).shortage()).isTrue();
        assertThat(overview.shortages()).isEqualTo(2);
    }

    @Test
    void ac3TheShortageFollowsTheTypeFilter() {
        // Hospital's only available vehicle is an e-bike: short of cargo bikes, not of e-bikes.
        assertThat(row(overview(new DashboardFilter(null, "CARGO_BIKE")), HOSPITAL).shortage())
                .isTrue();
        assertThat(row(overview(new DashboardFilter(null, "ELECTRIC_BIKE")), HOSPITAL).shortage())
                .isFalse();
    }

    @Test
    void ac3UnallocatedVehiclesNeverMakeAShortageOrRemoveOne() {
        List<VehicleFacts> vehicles = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            vehicles.add(v("ELECTRIC_BIKE", "AVAILABLE", true, null));
        }

        FleetOverview overview =
                overview(vehicles, DashboardFilter.none(), ShortagePolicy.defaults());

        assertThat(overview.clients()).allMatch(ClientCount::shortage);
    }

    @Test
    void w26D3AHigherThresholdMakesAClientWithOneAvailableVehicleShort() {
        FleetOverview overview =
                overview(fixture(), DashboardFilter.none(), new ShortagePolicy(1, false));

        assertThat(row(overview, HOSPITAL).shortage()).isTrue();
        assertThat(overview.shortages()).isEqualTo(3);
    }

    @Test
    void w26D4WhenAvailableRequiresActiveAnInactiveAvailableVehicleDoesNotCount() {
        List<VehicleFacts> vehicles =
                List.of(
                        v("ELECTRIC_BIKE", "AVAILABLE", false, HOSPITAL),
                        v("ELECTRIC_BIKE", "AVAILABLE", true, UNIVERSITY));

        FleetOverview lenient =
                overview(vehicles, DashboardFilter.none(), new ShortagePolicy(0, false));
        FleetOverview strict =
                overview(vehicles, DashboardFilter.none(), new ShortagePolicy(0, true));

        assertThat(row(lenient, HOSPITAL).shortage()).isFalse();
        assertThat(row(strict, HOSPITAL).available()).isZero();
        assertThat(row(strict, HOSPITAL).shortage()).isTrue();
        assertThat(row(strict, UNIVERSITY).shortage()).isFalse();
        // The state counts are unchanged by the shortage policy.
        assertThat(strict.byState()).isEqualTo(lenient.byState());
    }
}
