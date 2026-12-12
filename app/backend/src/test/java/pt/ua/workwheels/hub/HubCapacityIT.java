package pt.ua.workwheels.hub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.ACCEPTED;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.ACCEPTED_WITH_MARGIN_WARNING;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.BELOW_ALLOCATED_FLEET;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.HUB_FULL;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.HUB_NOT_FOUND;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.RULE_ABOVE_PHYSICAL;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * The capacity contract against real PostgreSQL as the application role (no BYPASSRLS): BR11, BR23
 * with the Product Specification oracles, the count F (XD-02), effective capacity (XD-03), the
 * transaction and scope contract (FR-013) and tenant isolation of hubs (AC5, I-1, I-3, I-6).
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class HubCapacityIT {
    @Autowired private HubCapacity capacity;
    @Autowired private HubOccupancy occupancy;
    @Autowired private Hubs hubs;
    @Autowired private VehicleHubs vehicleHubs;
    @Autowired private JdbcClient jdbc;
    @Autowired private pt.ua.workwheels.organization.application.HubService hubService;
    @Autowired private TransactionTemplate tx;
    private HubFixtures fx;

    @BeforeEach
    void fixtures() {
        fx = new HubFixtures(jdbc, tx);
    }

    private CapacityDecision op(java.util.function.Supplier<CapacityDecision> call) {
        return fx.system(call);
    }

    @Test
    void theApplicationRoleIsSubjectToRowLevelSecurity() {
        assertThat(
                        jdbc.sql(
                                        "SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user")
                                .query(Boolean.class)
                                .single())
                .isFalse();
    }

    // ---- BR23 (AC3), Product Specification §3.2.4: F = 60, A = 0.75 --------------------------

    @ParameterizedTest(name = "South 50 -> {0}: {1}, stored {2}")
    @CsvSource({
        "40, ACCEPTED, 40",
        "39, ACCEPTED_WITH_MARGIN_WARNING, 39",
        "30, ACCEPTED_WITH_MARGIN_WARNING, 30",
        "20, ACCEPTED_WITH_MARGIN_WARNING, 20",
        "19, BELOW_ALLOCATED_FLEET, 50"
    })
    void physicalChangeAgainstSixtyAllocatedVehicles(int capacity, Outcome expected, int stored) {
        UUID org = fx.clientOrganization("Client A");
        fx.hub(org, "North", 40);
        UUID south = fx.hub(org, "South", 50);
        fx.vehicles(60, org, null);

        CapacityDecision d = op(() -> this.capacity.changePhysicalCapacity(south, capacity));

        assertThat(d.outcome()).isEqualTo(expected);
        assertThat(d.allocatedVehicles()).isEqualTo(60);
        assertThat(d.sumEffectiveCapacity()).isEqualTo(40L + capacity);
        assertThat(fx.physical(south)).isEqualTo(stored);
        fx.assertInvariants(org);
    }

    @Test
    void everyAllocatedVehicleCountsWhateverItsStateOrActiveFlag() {
        UUID org = fx.clientOrganization("Client A");
        fx.hub(org, "North", 40);
        UUID south = fx.hub(org, "South", 50);
        // 50 AVAILABLE + 3 MAINTENANCE + 2 IN_USE + 2 RESERVED + 1 RETIRED + 2 inactive = 60
        fx.vehicles(50, org, null);
        for (int i = 0; i < 3; i++) fx.vehicle(org, "MAINTENANCE", true, null);
        for (int i = 0; i < 2; i++) fx.vehicle(org, "IN_USE", true, null);
        for (int i = 0; i < 2; i++) fx.vehicle(org, "RESERVED", true, null);
        fx.vehicle(org, "RETIRED", false, null);
        for (int i = 0; i < 2; i++) fx.vehicle(org, "AVAILABLE", false, null);
        fx.vehicle(null, "AVAILABLE", true, null); // unallocated: not counted

        assertThat(fx.system(() -> occupancy.vehiclesAllocatedTo(org))).isEqualTo(60);
        assertThat(op(() -> capacity.changePhysicalCapacity(south, 19)).outcome())
                .isEqualTo(BELOW_ALLOCATED_FLEET);
        assertThat(fx.physical(south)).isEqualTo(50);
    }

    @Test
    void registrationIsBr23LiterallyWhileXd04IsPending() {
        UUID org = fx.clientOrganization("Client A");
        fx.vehicles(48, org, null);

        assertThat(op(() -> capacity.admitHubRegistration(org, 30)).outcome())
                .isEqualTo(BELOW_ALLOCATED_FLEET);
        CapacityDecision covering = op(() -> capacity.admitHubRegistration(org, 48));
        assertThat(covering.outcome()).isEqualTo(ACCEPTED_WITH_MARGIN_WARNING);
        assertThat(covering.sumEffectiveCapacity()).isEqualTo(48);
        assertThat(covering.allocatedVehicles()).isEqualTo(48);
        assertThat(fx.hubCount(org)).as("admit only decides").isZero();
    }

    @Test
    void allocationAdmissionReportsFBeforeTheChange() {
        UUID org = fx.clientOrganization("Client A");
        fx.hub(org, "North", 60);
        fx.vehicles(60, org, null);

        CapacityDecision d = op(() -> capacity.admitAllocation(org, 1));

        assertThat(d.outcome()).isEqualTo(BELOW_ALLOCATED_FLEET);
        assertThat(d.allocatedVehicles()).isEqualTo(60);
        assertThat(op(() -> capacity.admitAllocation(org, 0)).outcome())
                .isEqualTo(ACCEPTED_WITH_MARGIN_WARNING);
    }

    // ---- BR11 and effective capacity (AC2, FR-005, FR-007, FR-007a) --------------------------

    @Test
    void aHubAdmitsAVehicleOnlyWhileItsEffectiveCapacityHasRoom() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 5);
        fx.vehicles(4, org, north);
        assertThat(op(() -> capacity.admitVehicle(north, org)).outcome()).isEqualTo(ACCEPTED);
        fx.vehicles(1, org, north);
        assertThat(op(() -> capacity.admitVehicle(north, org)).outcome()).isEqualTo(HUB_FULL);

        UUID ruled = fx.hub(org, "Ruled", 10, 5);
        fx.vehicles(5, org, ruled);
        assertThat(op(() -> capacity.admitVehicle(ruled, org)).outcome()).isEqualTo(HUB_FULL);
        assertThat(op(() -> capacity.admitVehicle(north, UUID.randomUUID())).outcome())
                .as("a hub of another organization than the vehicle's")
                .isEqualTo(HUB_NOT_FOUND);
    }

    @Test
    void occupancyCountsEveryStateAndNeverAVehicleInATrip() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 10);
        fx.vehicle(org, "AVAILABLE", true, north);
        fx.vehicle(org, "MAINTENANCE", true, north);
        fx.vehicle(org, "RESERVED", true, north);
        fx.vehicle(org, "RETIRED", false, north);
        fx.vehicle(org, "IN_USE", true, null);

        assertThat(fx.system(() -> occupancy.vehiclesAt(List.of(north)))).containsEntry(north, 4);
        assertThat(fx.system(() -> hubs.find(north)).orElseThrow().currentCount()).isEqualTo(4);
    }

    @ParameterizedTest(name = "North 20 with 15 parked -> {0}: {1}")
    @CsvSource({"15, ACCEPTED, 15", "14, BELOW_HUB_OCCUPANCY, 20", "10, BELOW_HUB_OCCUPANCY, 20"})
    void aDecreaseNeverGoesBelowTheVehiclesAtTheHub(int capacity, Outcome expected, int stored) {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 20);
        fx.hub(org, "South", 40);
        fx.vehicles(15, org, north);

        assertThat(op(() -> this.capacity.changePhysicalCapacity(north, capacity)).outcome())
                .isEqualTo(expected);
        assertThat(fx.physical(north)).isEqualTo(stored);
    }

    @ParameterizedTest(name = "physical 20, rule 15 -> {0}: {1}")
    @CsvSource({"15, ACCEPTED, 15", "14, BELOW_RULE_CAPACITY, 20", "25, ACCEPTED, 25"})
    void physicalNeverGoesBelowTheRuleAndNeverEditsIt(int capacity, Outcome expected, int stored) {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 20, 15);

        assertThat(op(() -> this.capacity.changePhysicalCapacity(north, capacity)).outcome())
                .isEqualTo(expected);
        assertThat(fx.physical(north)).isEqualTo(stored);
        assertThat(fx.rule(north)).isEqualTo(15);
    }

    @Test
    void ruleCapacityIsCheckedAgainstPhysicalAndTheDatabaseIsOnlyABackstop() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 20);

        assertThat(op(() -> capacity.changeRuleCapacity(north, 21)).outcome())
                .isEqualTo(RULE_ABOVE_PHYSICAL);
        assertThat(fx.rule(north)).isNull();
        assertThat(op(() -> capacity.changeRuleCapacity(north, 20)).outcome()).isEqualTo(ACCEPTED);
        assertThat(fx.rule(north)).isEqualTo(20);
        assertThat(op(() -> capacity.changeRuleCapacity(north, null)).outcome())
                .isEqualTo(ACCEPTED);
        assertThat(fx.rule(north)).isNull();
        assertThatThrownBy(() -> fx.setRule(north, 21))
                .hasMessageContaining("ck_hub_rule_capacity");
    }

    @Test
    void anAcceptedChangeIncrementsTheVersionByOne() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 20);
        long before = fx.version(north);

        op(() -> capacity.changePhysicalCapacity(north, 22));

        assertThat(fx.version(north)).isEqualTo(before + 1);
    }

    // ---- transaction and scope contract (FR-013, T016) -------------------------------------

    @Test
    void everyCapacityMethodRequiresTheCallersTransaction() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 20);
        List<Runnable> calls =
                List.of(
                        () -> capacity.admitVehicle(north, org),
                        () -> capacity.admitAllocation(org, 1),
                        () -> capacity.admitHubRegistration(org, 1),
                        () -> capacity.changePhysicalCapacity(north, 5),
                        () -> capacity.changeRuleCapacity(north, 5),
                        () -> occupancy.vehiclesAllocatedTo(org),
                        () -> vehicleHubs.placeFromOperatorLocation(UUID.randomUUID(), north));
        for (Runnable call : calls) {
            assertThatThrownBy(() ->
                            TenantContext.system(() -> {
                                call.run();
                                return null;
                            }))
                    .isInstanceOf(IllegalTransactionStateException.class);
        }
        assertThat(fx.physical(north)).isEqualTo(20);
        assertThat(fx.rule(north)).isNull();
    }

    @Test
    void aCapacityCheckWithoutAnyScopeFailsInsteadOfCountingNothing() {
        UUID org = fx.clientOrganization("Client A");
        assertThatThrownBy(() -> tx.execute(s -> capacity.admitAllocation(org, 1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aRefusalFollowedByTheCallersExceptionRollsBackEverything() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 20);

        assertThatThrownBy(() ->
                        fx.system(() -> {
                            capacity.changePhysicalCapacity(north, 25);
                            throw new IllegalStateException("caller fails after the write");
                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(fx.physical(north)).isEqualTo(20);
    }

    // ---- tenant isolation (AC5, I-1, I-3, I-6) ------------------------------------------------

    @Test
    void underAnotherOrganizationsScopeAHubIsIndistinguishableFromARandomId() {
        UUID a = fx.clientOrganization("Client A");
        UUID b = fx.clientOrganization("Client B");
        UUID north = fx.hub(a, "North", 10);
        fx.vehicles(3, a, north);
        UUID harbour = fx.hub(b, "Harbour", 8);
        UUID vehicleB = fx.vehicle(b, "AVAILABLE", true, null);
        Scope scopeB = Scope.of(b);

        for (UUID id : List.of(north, UUID.randomUUID())) {
            assertThat(fx.in(scopeB, () -> hubs.find(id))).isEmpty();
            assertThat(fx.in(scopeB, () -> capacity.admitVehicle(id, b)).outcome())
                    .isEqualTo(HUB_NOT_FOUND);
            assertThat(fx.in(scopeB, () -> capacity.changePhysicalCapacity(id, 20)).outcome())
                    .isEqualTo(HUB_NOT_FOUND);
            assertThat(fx.in(scopeB, () -> capacity.changeRuleCapacity(id, 5)).outcome())
                    .isEqualTo(HUB_NOT_FOUND);
            assertThat(fx.in(scopeB, () -> occupancy.vehiclesAt(List.of(id))))
                    .doesNotContainKey(id);
            assertThat(
                            fx.in(scopeB, () -> vehicleHubs.placeFromOperatorLocation(vehicleB, id))
                                    .outcome())
                    .isEqualTo(PlacementResult.Outcome.HUB_NOT_FOUND);
        }
        assertThat(fx.in(scopeB, () -> capacity.admitAllocation(a, 1)).outcome())
                .as("an organization outside a client scope is not found")
                .isEqualTo(HUB_NOT_FOUND);
        assertThat(fx.in(scopeB, () -> hubs.list(null)))
                .extracting(h -> h.id())
                .contains(harbour)
                .doesNotContain(north);
        assertThat(fx.in(scopeB, () -> hubs.list(a))).isEmpty();
        assertThat(fx.physical(north)).isEqualTo(10);
        assertThat(fx.rule(north)).isNull();
        assertThat(fx.occupancy(north)).isEqualTo(3);
    }

    @Test
    void rowLevelSecurityFiltersHubsForEveryScope() {
        UUID a = fx.clientOrganization("Client A");
        UUID b = fx.clientOrganization("Client B");
        UUID north = fx.hub(a, "North", 10);
        UUID harbour = fx.hub(b, "Harbour", 8);
        String count = "SELECT count(*) FROM hub WHERE id IN (?, ?)";

        Long unscoped =
                tx.execute(s -> jdbc.sql(count).params(north, harbour).query(Long.class).single());
        assertThat(unscoped).as("no scope: nothing").isZero();
        assertThat(
                        fx.in(
                                Scope.of(a),
                                () ->
                                        jdbc.sql(count)
                                                .params(north, harbour)
                                                .query(Long.class)
                                                .single()))
                .isEqualTo(1);
        assertThat(
                        fx.system(() ->
                                jdbc.sql(count).params(north, harbour).query(Long.class).single()))
                .isEqualTo(2);
        assertThatThrownBy(() ->
                        fx.in(
                                Scope.of(b),
                                () ->
                                        jdbc.sql(
                                                        "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity)"
                                                                + " VALUES (?, ?, 'Sneaky', 'x', 0, 0, 1)")
                                                .params(UUID.randomUUID(), a)
                                                .update()))
                .rootCause()
                .hasMessageContaining("row-level security");
        assertThat(
                        fx.in(
                                Scope.of(a),
                                () ->
                                        jdbc.sql(count)
                                                .params(north, harbour)
                                                .query(Long.class)
                                                .single()))
                .as("a finished transaction leaves no scope on the pooled connection")
                .isEqualTo(1);
    }

    @Test
    void theDatabaseRefusesAVehicleAtAHubOfAnotherOrganizationOrWithoutAllocation() {
        UUID a = fx.clientOrganization("Client A");
        UUID b = fx.clientOrganization("Client B");
        UUID north = fx.hub(a, "North", 10);
        UUID vehicleB = fx.vehicle(b, "AVAILABLE", true, null);
        UUID unallocated = fx.vehicle(null, "AVAILABLE", true, null);

        assertThatThrownBy(() ->
                        fx.system(() ->
                                jdbc.sql("UPDATE vehicle SET current_hub_id = ? WHERE id = ?")
                                        .params(north, vehicleB)
                                        .update()))
                .hasMessageContaining("fk_vehicle_current_hub");
        assertThatThrownBy(() ->
                        fx.system(() ->
                                jdbc.sql("UPDATE vehicle SET current_hub_id = ? WHERE id = ?")
                                        .params(north, unallocated)
                                        .update()))
                .hasMessageContaining("ck_vehicle_hub_requires_allocation");
    }

    // ---- FR-021: the current-hub read other modules use (T036) ---------------------------------

    @Test
    void placementReadGivesTheHubAndItsNameOrNoHub() {
        UUID org = fx.clientOrganization("Client A");
        UUID north = fx.hub(org, "North", 10);
        UUID parked = fx.vehicle(org, "AVAILABLE", true, north);
        UUID loose = fx.vehicle(org, "AVAILABLE", true, null);

        var atHub = fx.system(() -> tx.execute(s -> vehicleHubs.placement(parked))).orElseThrow();
        assertThat(atHub.vehicleId()).isEqualTo(parked);
        assertThat(atHub.organizationId()).isEqualTo(org);
        assertThat(atHub.currentHubId()).isEqualTo(north);
        assertThat(atHub.currentHubName()).isEqualTo("North");

        var noHub = fx.system(() -> tx.execute(s -> vehicleHubs.placement(loose))).orElseThrow();
        assertThat(noHub.currentHubId()).isNull();
        assertThat(noHub.currentHubName()).isNull();

        java.util.Optional<pt.ua.workwheels.fleet.api.VehiclePlacement> unknown =
                fx.system(() -> tx.execute(s -> vehicleHubs.placement(UUID.randomUUID())));
        assertThat(unknown).isEmpty();
    }

    @Test
    void placementReadOfAnotherOrganizationsVehicleIsNotVisible() {
        UUID a = fx.clientOrganization("Client A");
        UUID b = fx.clientOrganization("Client B");
        UUID parked = fx.vehicle(b, "AVAILABLE", true, fx.hub(b, "North", 10));

        java.util.Optional<pt.ua.workwheels.fleet.api.VehiclePlacement> seen =
                fx.in(
                        pt.ua.workwheels.organization.api.TenantContext.Scope.of(a),
                        () -> tx.execute(s -> vehicleHubs.placement(parked)));
        assertThat(seen).isEmpty();
    }

    @Test
    void registeringUnderAClientScopeForAnotherOrganizationLooksLikeAnUnknownId() {
        UUID a = fx.clientOrganization("Client A");
        UUID b = fx.clientOrganization("Client B");
        java.util.function.Function<UUID, Throwable> attempt =
                target ->
                        org.assertj.core.api.Assertions.catchThrowable(() ->
                                fx.in(
                                        pt.ua.workwheels.organization.api.TenantContext.Scope.of(a),
                                        () ->
                                                tx.execute(s ->
                                                        hubService.register(
                                                                target.toString(),
                                                                "North",
                                                                "Gate",
                                                                java.math.BigDecimal.ONE,
                                                                java.math.BigDecimal.ONE,
                                                                java.math.BigDecimal.TEN))));
        Throwable foreign = attempt.apply(b);
        Throwable unknown = attempt.apply(UUID.randomUUID());
        assertThat(foreign)
                .isInstanceOf(pt.ua.workwheels.organization.domain.HubValidationException.class);
        assertThat(unknown)
                .isInstanceOf(pt.ua.workwheels.organization.domain.HubValidationException.class);
        assertThat(((pt.ua.workwheels.organization.domain.HubValidationException) foreign).fields())
                .isEqualTo(
                        ((pt.ua.workwheels.organization.domain.HubValidationException) unknown)
                                .fields())
                .extracting(f -> f.field())
                .containsExactly("organizationId");
        assertThat(fx.hubCount(b)).isZero();
    }

    // ---- FR-018: what other modules read about a hub --------------------------------------------

    @Test
    void hubViewsCarryNameCoordinatesCapacityAndFreePlacesOrderedByName() {
        UUID org = fx.clientOrganization("Client A");
        UUID south = fx.hub(org, "South", 10, 6);
        UUID north = fx.hub(org, "North", 4);
        fx.vehicles(2, org, south);

        java.util.List<pt.ua.workwheels.organization.api.HubView> listed =
                fx.system(() -> tx.execute(s -> hubs.list(org)));
        assertThat(listed)
                .extracting(pt.ua.workwheels.organization.api.HubView::name)
                .containsExactly("North", "South");
        var s = listed.get(1);
        assertThat(s.id()).isEqualTo(south);
        assertThat(s.organizationId()).isEqualTo(org);
        assertThat(s.latitude()).isNotNull();
        assertThat(s.longitude()).isNotNull();
        assertThat(s.effectiveCapacity()).isEqualTo(6);
        assertThat(s.currentCount()).isEqualTo(2);
        assertThat(s.freePlaces()).isEqualTo(4);
        assertThat(listed.get(0).id()).isEqualTo(north);
        assertThat(listed.get(0).freePlaces()).isEqualTo(4);
    }
}
