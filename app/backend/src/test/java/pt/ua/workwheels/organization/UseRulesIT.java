package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.RuleDefaults;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.application.HubRuleCapacityService;
import pt.ua.workwheels.organization.application.UseRulesService;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;
import pt.ua.workwheels.organization.domain.HubNotFoundException;
import pt.ua.workwheels.organization.domain.QuotaAboveAllocationException;
import pt.ua.workwheels.organization.domain.UseRulesNotFoundException;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;
import pt.ua.workwheels.organization.domain.UseRulesVersionConflictException;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-23 on real PostgreSQL as the application role (no superuser, no BYPASSRLS): the published
 * contract (T003, T009b, FR-019/FR-020), the quota, rules, restriction and rule-capacity
 * operations, and tenant isolation I-1..I-6 of test-design/concurrency-and-isolation.md. Expected
 * values come from the spec and the test design (BR2, BR11, BR23, Table 3.1), not from the code.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class UseRulesIT {
    private static final BigDecimal ONE = BigDecimal.ONE;

    @Autowired private UseRulesService service;
    @Autowired private UseRulesApi api;
    @Autowired private DepartmentQuotaQuery quotaQuery;
    @Autowired private HubRuleCapacityService ruleCapacity;
    @Autowired private Organizations organizations;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    private HubFixtures fx;
    private UUID a;
    private UUID b;
    private UUID adminA;
    private UUID generalA;
    private UUID adminB;

    @BeforeEach
    void fixtures() {
        fx = new HubFixtures(jdbc, tx);
        a = clientWithRules("Client A");
        b = clientWithRules("Client B");
        generalA = department(a, "General", true, 0);
        adminA = department(a, "Administration", false, 2);
        adminB = department(b, "Administration", false, 0);
    }

    // ---- fixtures -----------------------------------------------------------------------------

    private UUID clientWithRules(String label) {
        UUID org = fx.clientOrganization(label);
        fx.system(() -> {
            service.ensureDefaultRules(org);
            return null;
        });
        return org;
    }

    private UUID department(UUID org, String name, boolean isDefault, int quota) {
        UUID id = UUID.randomUUID();
        fx.system(() ->
                jdbc.sql(
                                "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, ?, ?)")
                        .params(id, org, name, isDefault, quota)
                        .update());
        return id;
    }

    private <T> T as(UUID org, java.util.function.Supplier<T> work) {
        return TenantContext.call(Scope.of(org), work);
    }

    private int storedQuota(UUID department) {
        return fx.system(() ->
                jdbc.sql("SELECT quota FROM department WHERE id = ?")
                        .param(department)
                        .query(Integer.class)
                        .single());
    }

    private long count(String sql, Object... params) {
        return fx.system(() -> jdbc.sql(sql).params(params).query(Long.class).single());
    }

    // ---- environment --------------------------------------------------------------------------

    @Test
    void theHubMarginInUseDefaultsToTheSameValueAsRuleDefaults() {
        // RuleDefaults.HUB_MARGIN_DEFAULT is checked against Table 3.1; the value applied is the
        // V12 column default of organization.hub_margin. Both must stay equal.
        String columnDefault =
                jdbc.sql(
                                "SELECT column_default FROM information_schema.columns WHERE table_name = 'organization' AND column_name = 'hub_margin'")
                        .query(String.class)
                        .single();
        assertThat(new BigDecimal(columnDefault.replaceAll("[^0-9.]", "")))
                .isEqualByComparingTo(RuleDefaults.HUB_MARGIN_DEFAULT);
    }

    @Test
    void theApplicationRoleIsSubjectToRowLevelSecurity() {
        assertThat(
                        fx.system(() ->
                                jdbc.sql(
                                                "SELECT rolsuper::text || rolbypassrls::text FROM pg_roles WHERE rolname = current_user")
                                        .query(String.class)
                                        .single()))
                .isEqualTo("falsefalse");
    }

    // ---- AC2 rules ----------------------------------------------------------------------------

    @Test
    void aNewClientOrganizationReadsTheTable31DefaultsAndItsGeneralDepartmentStartsAtQuotaZero() {
        // T009, FR-003 (Reviewer decision XD-07; consequence Pending PO approval): General is
        // created when F = 0.
        var created =
                TenantContext.system(
                        () -> organizations.createClient("Clinica " + UUID.randomUUID()));
        UseRules rules = as(created.id(), () -> api.rulesFor(created.id())).orElseThrow();
        assertThat(rules).isEqualTo(RuleDefaults.rulesFor(created.id()));
        assertThat(rules.depositAmountCents()).isEqualTo(1000);
        DepartmentQuota general =
                as(created.id(), () -> quotaQuery.quotaOf(created.defaultDepartmentId()))
                        .orElseThrow();
        assertThat(general.configuredQuota()).isZero();
        fx.vehicles(10, created.id(), null);
        DepartmentQuota after =
                as(created.id(), () -> quotaQuery.quotaOf(created.defaultDepartmentId()))
                        .orElseThrow();
        assertThat(after.configuredQuota()).isZero();
        assertThat(after.allocatedVehicles()).isEqualTo(10);
        assertThat(after.effectiveQuota()).isZero();
    }

    @Test
    void aRuleChangeStoresTheValuesAndIncreasesTheVersionOnce() {
        UseRules changed =
                as(
                        a,
                        () ->
                                service.changeRules(
                                        a,
                                        new BigDecimal(90),
                                        new BigDecimal(25),
                                        new BigDecimal(5),
                                        new BigDecimal(20),
                                        0L,
                                        "rui.tavares"));
        assertThat(changed.version()).isEqualTo(1);
        assertThat(changed.maxDuration().toMinutes()).isEqualTo(90);
        UseRules read = as(a, () -> api.rulesFor(a)).orElseThrow();
        assertThat(read).isEqualTo(changed);
        assertThat(
                        fx.system(() ->
                                jdbc.sql(
                                                "SELECT updated_by FROM use_rules WHERE organization_id = ?")
                                        .param(a)
                                        .query(String.class)
                                        .single()))
                .isEqualTo("rui.tavares");
    }

    @Test
    void aStaleVersionIsRefusedAndRepeatingTheStoredValuesIsAnswered() {
        as(
                a,
                () ->
                        service.changeRules(
                                a,
                                new BigDecimal(90),
                                new BigDecimal(20),
                                new BigDecimal(10),
                                new BigDecimal(15),
                                0L,
                                "x"));
        assertThatThrownBy(() ->
                        as(
                                a,
                                () ->
                                        service.changeRules(
                                                a,
                                                new BigDecimal(60),
                                                new BigDecimal(20),
                                                new BigDecimal(10),
                                                new BigDecimal(15),
                                                0L,
                                                "x")))
                .isInstanceOf(UseRulesVersionConflictException.class);
        // XD-14: the same values again (here with the old version) return the current state.
        UseRules same =
                as(
                        a,
                        () ->
                                service.changeRules(
                                        a,
                                        new BigDecimal(90),
                                        new BigDecimal(20),
                                        new BigDecimal(10),
                                        new BigDecimal(15),
                                        0L,
                                        "x"));
        assertThat(same.version()).isEqualTo(1);
        assertThat(same.maxDuration().toMinutes()).isEqualTo(90);
    }

    @Test
    void anInvalidRuleChangesNothing() {
        assertThatThrownBy(() ->
                        as(
                                a,
                                () ->
                                        service.changeRules(
                                                a,
                                                new BigDecimal(90),
                                                new BigDecimal(101),
                                                new BigDecimal(10),
                                                new BigDecimal(15),
                                                0L,
                                                "x")))
                .isInstanceOf(UseRulesValidationException.class);
        assertThat(as(a, () -> api.rulesFor(a)).orElseThrow()).isEqualTo(RuleDefaults.rulesFor(a));
    }

    @Test
    void anObjectReadBeforeAChangeKeepsItsValues() {
        UseRules before = as(a, () -> api.rulesFor(a)).orElseThrow();
        as(
                a,
                () ->
                        service.changeRules(
                                a,
                                new BigDecimal(30),
                                new BigDecimal(20),
                                new BigDecimal(10),
                                new BigDecimal(15),
                                0L,
                                "x"));
        assertThat(before.maxDuration()).isEqualTo(RuleDefaults.MAX_DURATION);
    }

    // ---- AC1 quota ----------------------------------------------------------------------------

    @Test
    void aQuotaUpToTheAllocatedVehiclesIsStoredAndAboveIsRefusedNamingF() {
        fx.vehicles(3, a, null);
        assertThat(as(a, () -> service.changeQuota(adminA, new BigDecimal(3))).configuredQuota())
                .isEqualTo(3);
        assertThat(as(a, () -> service.changeQuota(adminA, BigDecimal.ZERO)).configuredQuota())
                .isZero();
        assertThatThrownBy(() -> as(a, () -> service.changeQuota(adminA, new BigDecimal(4))))
                .isInstanceOfSatisfying(
                        QuotaAboveAllocationException.class,
                        e -> assertThat(e.allocatedVehicles()).isEqualTo(3));
        assertThat(storedQuota(adminA)).isZero();
    }

    @Test
    void everyAllocatedVehicleCountsInFWhateverItsStateOrActiveFlagButNeverAnotherOrganizations() {
        // XD-02 and I-6: F under A's scope equals A's vehicles only, complete under RLS.
        fx.vehicle(a, "AVAILABLE", false, null);
        fx.vehicle(a, "MAINTENANCE", true, null);
        fx.vehicle(a, "RETIRED", false, null);
        fx.vehicles(4, b, null);
        fx.vehicle(null, "AVAILABLE", true, null);
        DepartmentQuota q = as(a, () -> service.changeQuota(adminA, new BigDecimal(3)));
        assertThat(q.allocatedVehicles()).isEqualTo(3);
        assertThatThrownBy(() -> as(a, () -> service.changeQuota(adminA, new BigDecimal(4))))
                .isInstanceOf(QuotaAboveAllocationException.class);
    }

    @Test
    void theEffectiveQuotaFollowsFWhileTheConfiguredValueIsKept() {
        // XD-07 (Pending PO approval): F changes are fixtures; deallocation is WW-91's.
        List<UUID> vehicles = fx.vehicles(10, a, null);
        as(a, () -> service.changeQuota(adminA, new BigDecimal(8)));
        fx.system(() ->
                jdbc.sql("UPDATE vehicle SET organization_id = NULL WHERE id IN (?, ?, ?, ?)")
                        .params(vehicles.get(0), vehicles.get(1), vehicles.get(2), vehicles.get(3))
                        .update());
        DepartmentQuota low = as(a, () -> quotaQuery.quotaOf(adminA)).orElseThrow();
        assertThat(List.of(low.configuredQuota(), low.allocatedVehicles(), low.effectiveQuota()))
                .containsExactly(8, 6, 6);
        fx.vehicles(3, a, null);
        DepartmentQuota high = as(a, () -> quotaQuery.quotaOf(adminA)).orElseThrow();
        assertThat(List.of(high.configuredQuota(), high.allocatedVehicles(), high.effectiveQuota()))
                .containsExactly(8, 9, 8);
    }

    @Test
    void theSumOfDepartmentQuotasMayExceedF() {
        fx.vehicles(10, a, null);
        as(a, () -> service.changeQuota(generalA, BigDecimal.TEN));
        as(a, () -> service.changeQuota(adminA, BigDecimal.TEN));
        assertThat(storedQuota(generalA) + storedQuota(adminA)).isEqualTo(20);
    }

    @Test
    void lockQuotaNeedsTheCallersTransaction() {
        assertThatThrownBy(() -> as(a, () -> api.lockQuota(adminA)))
                .isInstanceOf(IllegalTransactionStateException.class);
        DepartmentQuota locked = fx.in(Scope.of(a), () -> api.lockQuota(adminA));
        assertThat(locked.configuredQuota()).isEqualTo(2);
    }

    // ---- AC3 vehicle types --------------------------------------------------------------------

    @Test
    void restrictionsResolveToTheAllowedTypesPerDepartment() {
        assertThat(as(a, () -> api.eligibleTypes(adminA)))
                .containsExactlyInAnyOrder("ELECTRIC_BIKE", "CARGO_BIKE");
        as(a, () -> service.changeRestrictions(adminA, List.of("CARGO_BIKE")));
        assertThat(as(a, () -> api.eligibleTypes(adminA))).containsExactly("ELECTRIC_BIKE");
        assertThat(as(a, () -> api.eligibleTypes(generalA)))
                .containsExactlyInAnyOrder("ELECTRIC_BIKE", "CARGO_BIKE");
        as(a, () -> service.changeRestrictions(adminA, List.of("CARGO_BIKE", "ELECTRIC_BIKE")));
        assertThat(as(a, () -> api.eligibleTypes(adminA))).isEmpty();
        as(a, () -> service.changeRestrictions(adminA, List.of()));
        assertThat(as(a, () -> api.eligibleTypes(adminA))).hasSize(2);
    }

    @Test
    void anUnknownTypeIsRefusedAndTheRestrictionsStay() {
        as(a, () -> service.changeRestrictions(adminA, List.of("CARGO_BIKE")));
        assertThatThrownBy(() ->
                        as(
                                a,
                                () ->
                                        service.changeRestrictions(
                                                adminA, List.of("CARGO_BIKE", "HOVERBOARD"))))
                .isInstanceOf(UseRulesValidationException.class);
        assertThat(as(a, () -> service.vehicleTypes(adminA)).restricted())
                .containsExactly("CARGO_BIKE");
    }

    // ---- AC4 hub rule capacity (through WW-105's contract) ------------------------------------

    @Test
    void ruleCapacityGoesThroughWw105AndMapsEveryOutcome() {
        UUID north = fx.hub(a, "North", 50);
        UUID south = fx.hub(a, "South", 40);
        fx.vehicles(60, a, null);
        // §3.2.4: C = 80 no warning, 79 / 60 warning, 59 refused.
        assertThat(
                        as(a, () -> ruleCapacity.change(south, false, new BigDecimal(30)))
                                .decision()
                                .marginWarning())
                .isFalse();
        assertThat(
                        as(a, () -> ruleCapacity.change(south, false, new BigDecimal(29)))
                                .decision()
                                .marginWarning())
                .isTrue();
        assertThat(
                        as(a, () -> ruleCapacity.change(south, false, BigDecimal.TEN))
                                .decision()
                                .marginWarning())
                .isTrue();
        assertThatThrownBy(() -> as(a, () -> ruleCapacity.change(south, false, new BigDecimal(9))))
                .isInstanceOfSatisfying(
                        HubCapacityRefusedException.class,
                        e ->
                                assertThat(e.decision().outcome().name())
                                        .isEqualTo("BELOW_ALLOCATED_FLEET"));
        assertThat(fx.rule(south)).isEqualTo(10);
        assertThatThrownBy(() -> as(a, () -> ruleCapacity.change(north, false, new BigDecimal(51))))
                .isInstanceOfSatisfying(
                        HubCapacityRefusedException.class,
                        e ->
                                assertThat(e.decision().outcome().name())
                                        .isEqualTo("RULE_ABOVE_PHYSICAL"));
        assertThat(
                        as(a, () -> ruleCapacity.change(south, true, null))
                                .hub()
                                .hub()
                                .effectiveCapacity())
                .isEqualTo(40);
        assertThat(fx.rule(south)).isNull();
    }

    @Test
    void ruleCapacityBelowTheParkedVehiclesIsRefusedAndZeroOnlyOnAnEmptyHub() {
        UUID north = fx.hub(a, "North", 10);
        UUID south = fx.hub(a, "South", 40);
        fx.vehicles(5, a, north);
        assertThatThrownBy(() -> as(a, () -> ruleCapacity.change(north, false, new BigDecimal(4))))
                .isInstanceOfSatisfying(
                        HubCapacityRefusedException.class,
                        e ->
                                assertThat(e.decision().outcome().name())
                                        .isEqualTo("BELOW_HUB_OCCUPANCY"));
        assertThat(
                        as(a, () -> ruleCapacity.change(north, false, new BigDecimal(5)))
                                .hub()
                                .hub()
                                .ruleCapacity())
                .isEqualTo(5);
        assertThat(
                        as(a, () -> ruleCapacity.change(south, false, BigDecimal.ZERO))
                                .hub()
                                .hub()
                                .effectiveCapacity())
                .isZero();
    }

    @Test
    void aNegativeOrFractionalRuleCapacityIsAFieldError() {
        UUID north = fx.hub(a, "North", 10);
        assertThatThrownBy(() -> as(a, () -> ruleCapacity.change(north, false, new BigDecimal(-1))))
                .isInstanceOf(UseRulesValidationException.class);
        assertThatThrownBy(
                        () -> as(a, () -> ruleCapacity.change(north, false, new BigDecimal("1.5"))))
                .isInstanceOf(UseRulesValidationException.class);
        assertThat(fx.rule(north)).isNull();
    }

    @Test
    void aRefusalInsideACallersTransactionWritesNothing() {
        // The refusal throws, so a caller that wrote before it is rolled back as well.
        UUID north = fx.hub(a, "North", 10);
        fx.vehicles(10, a, null);
        assertThatThrownBy(() ->
                        fx.in(
                                Scope.of(a),
                                () -> {
                                    service.changeQuota(adminA, ONE);
                                    return ruleCapacity.change(north, false, new BigDecimal(9));
                                }))
                .isInstanceOf(HubCapacityRefusedException.class);
        assertThat(storedQuota(adminA)).isEqualTo(2);
        assertThat(fx.rule(north)).isNull();
    }

    // ---- isolation I-1..I-5 -------------------------------------------------------------------

    @Test
    void underAnotherOrganizationsScopeEverythingOfAIsUnknown() {
        // I-3, compared with a random id; eligibleTypes fails closed (finding F-01).
        UUID random = UUID.randomUUID();
        as(a, () -> service.changeRestrictions(adminA, List.of("CARGO_BIKE")));
        assertThat(as(b, () -> api.rulesFor(a))).isEmpty();
        assertThat(as(b, () -> api.rulesFor(random))).isEmpty();
        assertThat(as(b, () -> quotaQuery.quotaOf(adminA))).isEmpty();
        assertThatThrownBy(() -> as(b, () -> api.eligibleTypes(adminA)))
                .isInstanceOf(DepartmentNotFoundException.class);
        assertThatThrownBy(() -> as(b, () -> api.eligibleTypes(random)))
                .isInstanceOf(DepartmentNotFoundException.class);
        assertThatThrownBy(() -> fx.in(Scope.of(b), () -> api.lockQuota(adminA)))
                .isInstanceOf(DepartmentNotFoundException.class);
        assertThatThrownBy(() -> as(b, () -> service.changeQuota(adminA, BigDecimal.ZERO)))
                .isInstanceOf(DepartmentNotFoundException.class);
        assertThatThrownBy(() -> as(b, () -> service.changeRestrictions(adminA, List.of())))
                .isInstanceOf(DepartmentNotFoundException.class);
        assertThatThrownBy(() ->
                        as(
                                b,
                                () ->
                                        service.changeRules(
                                                a,
                                                new BigDecimal(90),
                                                new BigDecimal(20),
                                                new BigDecimal(10),
                                                new BigDecimal(15),
                                                0L,
                                                "x")))
                .isInstanceOf(UseRulesNotFoundException.class);
        UUID hubA = fx.hub(a, "North", 10);
        assertThatThrownBy(() -> as(b, () -> ruleCapacity.change(hubA, false, ONE)))
                .isInstanceOf(HubNotFoundException.class);
        assertThat(storedQuota(adminA)).isEqualTo(2);
        assertThat(fx.rule(hubA)).isNull();
        assertThat(
                        count(
                                "SELECT count(*) FROM department_vehicle_type_restriction WHERE department_id = ?",
                                adminA))
                .isEqualTo(1);
    }

    @Test
    void withoutAnyScopeNothingIsVisibleAndEligibilityFailsClosed() {
        assertThat(api.rulesFor(a)).isEmpty();
        assertThat(quotaQuery.quotaOf(adminA)).isEmpty();
        assertThatThrownBy(() -> api.eligibleTypes(adminA))
                .isInstanceOf(DepartmentNotFoundException.class);
    }

    @Test
    void rowLevelSecurityFiltersTheNewTablesForEveryScope() {
        // I-1: unfiltered SELECTs; the explicit filters of the service are not involved.
        as(a, () -> service.changeRestrictions(adminA, List.of("CARGO_BIKE")));
        as(b, () -> service.changeRestrictions(adminB, List.of("ELECTRIC_BIKE")));
        String rules = "SELECT count(*) FROM use_rules WHERE organization_id IN (?, ?)";
        String restrictions =
                "SELECT count(*) FROM department_vehicle_type_restriction WHERE organization_id IN (?, ?)";
        assertThat(
                        fx.in(
                                Scope.of(a),
                                () -> jdbc.sql(rules).params(a, b).query(Long.class).single()))
                .isEqualTo(1);
        assertThat(
                        fx.in(
                                Scope.of(a),
                                () ->
                                        jdbc.sql(restrictions)
                                                .params(a, b)
                                                .query(Long.class)
                                                .single()))
                .isEqualTo(1);
        assertThat(fx.system(() -> jdbc.sql(rules).params(a, b).query(Long.class).single()))
                .isEqualTo(2);
        Long unscoped = tx.execute(s -> jdbc.sql(rules).params(a, b).query(Long.class).single());
        assertThat(unscoped).as("no scope: no rows").isZero();
        // WITH CHECK: scope B cannot write a row of A.
        assertThatThrownBy(() ->
                        fx.in(
                                Scope.of(b),
                                () ->
                                        jdbc.sql(
                                                        "INSERT INTO department_vehicle_type_restriction VALUES (?, ?, 'CARGO_BIKE')")
                                                .params(generalA, a)
                                                .update()))
                .rootCause()
                .hasMessageContaining("row-level security");
        // I-5 / F-02: a row claiming A for B's department is refused by the composite key.
        assertThatThrownBy(() ->
                        fx.in(
                                Scope.of(a),
                                () ->
                                        jdbc.sql(
                                                        "INSERT INTO department_vehicle_type_restriction VALUES (?, ?, 'CARGO_BIKE')")
                                                .params(adminB, a)
                                                .update()))
                .hasMessageContaining("fk_restriction_department");
    }

    @Test
    void theOperatorScopeSeesEveryOrganizationThroughThePublishedContract() {
        assertThat(TenantContext.system(() -> api.rulesFor(a))).isPresent();
        assertThat(TenantContext.system(() -> api.eligibleTypes(adminB))).hasSize(2);
        assertThat(TenantContext.system(() -> api.rulesFor(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void allQuotasOfAnOrganizationMatchTheSingleReadsAndStayInsideTheTenant() {
        fx.vehicle(a, "AVAILABLE", true, null);

        var all = as(a, () -> quotaQuery.quotasOf(a));

        assertThat(all)
                .containsExactlyInAnyOrder(
                        as(a, () -> quotaQuery.quotaOf(generalA)).orElseThrow(),
                        as(a, () -> quotaQuery.quotaOf(adminA)).orElseThrow());
        assertThat(as(b, () -> quotaQuery.quotasOf(a))).isEmpty();
        assertThat(quotaQuery.quotasOf(a)).isEmpty();
    }
}
