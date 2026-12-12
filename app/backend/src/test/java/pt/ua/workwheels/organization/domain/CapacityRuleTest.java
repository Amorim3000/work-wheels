package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.ACCEPTED;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.ACCEPTED_WITH_MARGIN_WARNING;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.BELOW_ALLOCATED_FLEET;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.BELOW_HUB_OCCUPANCY;
import static pt.ua.workwheels.organization.api.CapacityDecision.Outcome.BELOW_RULE_CAPACITY;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;

/**
 * BR11 and BR23 (WW-105, contracts/capacity-check.md §2). Oracles come from the Product
 * Specification §3.2.4 example (60 allocated vehicles, A = 0.75: 80 silent, 79/70/60 warning, 59
 * refused) and Jira AC2 (capacity 5 holding 5 refuses a sixth), never from the implementation.
 */
class CapacityRuleTest {
    private static final BigDecimal A = new BigDecimal("0.75");

    @ParameterizedTest(name = "F=60, C={0} -> {1}")
    @CsvSource({
        "80, ACCEPTED",
        "79, ACCEPTED_WITH_MARGIN_WARNING",
        "70, ACCEPTED_WITH_MARGIN_WARNING",
        "60, ACCEPTED_WITH_MARGIN_WARNING",
        "59, BELOW_ALLOCATED_FLEET"
    })
    void aggregateFollowsTheProductSpecificationExample(long c, Outcome expected) {
        assertThat(CapacityRule.aggregate(c, 60, A)).isEqualTo(expected);
    }

    @Test
    void aggregateUsesExactArithmetic() {
        // 0.80 x 75 = 60 exactly: no warning. In binary floating point 0.8 * 75 is
        // 60.00000000000001
        // or 59.99999999999999 depending on the expression, which would flip the outcome.
        assertThat(CapacityRule.aggregate(75, 60, new BigDecimal("0.80"))).isEqualTo(ACCEPTED);
        assertThat(CapacityRule.aggregate(74, 60, new BigDecimal("0.80")))
                .isEqualTo(ACCEPTED_WITH_MARGIN_WARNING);
        // 0.75 x 70 = 52.5 < 53
        assertThat(CapacityRule.aggregate(70, 53, A)).isEqualTo(ACCEPTED_WITH_MARGIN_WARNING);
        assertThat(CapacityRule.aggregate(70, 52, A)).isEqualTo(ACCEPTED);
    }

    @Test
    void anOrganizationWithoutVehiclesIsAlwaysAccepted() {
        assertThat(CapacityRule.aggregate(0, 0, A)).isEqualTo(ACCEPTED);
        assertThat(CapacityRule.aggregate(1, 0, A)).isEqualTo(ACCEPTED);
    }

    @Test
    void sumsBeyondTheIntRangeDoNotOverflow() {
        long c = 2L * Integer.MAX_VALUE;
        assertThat(CapacityRule.aggregate(c, Integer.MAX_VALUE, A)).isEqualTo(ACCEPTED);
    }

    @ParameterizedTest(name = "effective {0}, occupancy {1} -> {2}")
    @CsvSource({
        "5, 4, ACCEPTED",
        "5, 5, HUB_FULL",
        "5, 6, HUB_FULL",
        "1, 0, ACCEPTED",
        "0, 0, HUB_FULL"
    })
    void perHubAdmitsOnlyWhileAPlaceIsFree(int effective, long occupancy, Outcome expected) {
        assertThat(CapacityRule.perHub(occupancy, effective)).isEqualTo(expected);
    }

    // Physical capacity change: hub "South" 50 of 90 places, 60 allocated, none parked.
    @ParameterizedTest(name = "South 50 -> {0}: {1}")
    @CsvSource({
        "40, ACCEPTED",
        "39, ACCEPTED_WITH_MARGIN_WARNING",
        "30, ACCEPTED_WITH_MARGIN_WARNING",
        "20, ACCEPTED_WITH_MARGIN_WARNING",
        "19, BELOW_ALLOCATED_FLEET"
    })
    void physicalChangeAppliesBr23ToTheNewSum(int newPhysical, Outcome expected) {
        assertThat(CapacityRule.physicalCapacityChange(newPhysical, null, 0, 40, 60, A))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "physical 20 with 15 parked -> {0}: {1}")
    @CsvSource({"15, ACCEPTED", "14, BELOW_HUB_OCCUPANCY", "10, BELOW_HUB_OCCUPANCY"})
    void physicalChangeNeverGoesBelowTheVehiclesAtTheHub(int newPhysical, Outcome expected) {
        assertThat(CapacityRule.physicalCapacityChange(newPhysical, null, 15, 40, 15, A))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "physical 20, rule 15 -> {0}: {1}")
    @CsvSource({"15, ACCEPTED", "14, BELOW_RULE_CAPACITY", "25, ACCEPTED"})
    void physicalChangeNeverGoesBelowAnExplicitRule(int newPhysical, Outcome expected) {
        assertThat(CapacityRule.physicalCapacityChange(newPhysical, 15, 0, 0, 0, A))
                .isEqualTo(expected);
    }

    @Test
    void raisingPhysicalAboveARuleDoesNotChangeTheEffectiveCapacityForBr23() {
        // rule 15 stays the effective capacity: C = 15 + 0 others, F = 15 -> warning, not accepted
        // as if 25 places existed.
        assertThat(CapacityRule.physicalCapacityChange(25, 15, 0, 0, 15, A))
                .isEqualTo(ACCEPTED_WITH_MARGIN_WARNING);
    }

    @Test
    void occupancyIsCheckedBeforeBr23() {
        // F-05 / hubs-rest-api.md order: below occupancy wins over below fleet.
        assertThat(CapacityRule.physicalCapacityChange(10, null, 15, 0, 100, A))
                .isEqualTo(BELOW_HUB_OCCUPANCY);
    }

    @Test
    void ruleIsCheckedBeforeBr23() {
        assertThat(CapacityRule.physicalCapacityChange(14, 15, 0, 0, 100, A))
                .isEqualTo(BELOW_RULE_CAPACITY);
    }

    @ParameterizedTest(name = "physical 20, rule {0}: {1}")
    @CsvSource({"20, ACCEPTED", "21, RULE_ABOVE_PHYSICAL", "0, ACCEPTED"})
    void ruleCapacityNeverExceedsPhysical(int rule, Outcome expected) {
        assertThat(CapacityRule.ruleCapacityChange(rule, 20, 0, 100, 0, A)).isEqualTo(expected);
    }

    @Test
    void ruleCapacityNeverGoesBelowTheVehiclesAtTheHubAndKeepsBr23() {
        assertThat(CapacityRule.ruleCapacityChange(4, 20, 5, 100, 5, A))
                .isEqualTo(BELOW_HUB_OCCUPANCY);
        // empty hub, others 10, F = 12: rule 1 gives 11 < 12
        assertThat(CapacityRule.ruleCapacityChange(1, 20, 0, 10, 12, A))
                .isEqualTo(BELOW_ALLOCATED_FLEET);
        // clearing the rule restores the physical capacity as effective
        assertThat(CapacityRule.ruleCapacityChange(null, 20, 0, 10, 12, A)).isEqualTo(ACCEPTED);
    }

    @Test
    void invalidInputsAreProgrammingErrors() {
        assertThatThrownBy(() -> CapacityRule.physicalCapacityChange(0, null, 0, 0, 0, A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CapacityRule.ruleCapacityChange(-1, 20, 0, 0, 0, A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CapacityRule.aggregate(10, 5, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CapacityRule.aggregate(10, 5, new BigDecimal("1.01")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
