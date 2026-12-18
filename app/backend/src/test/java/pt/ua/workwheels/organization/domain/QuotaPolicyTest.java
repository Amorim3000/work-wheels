package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T010. Oracles: BR2 "quota at most the organization's allocated vehicles" (F accepted, F + 1
 * refused), XD-07 (0 accepted; effective = min(configured, F)), FR-002 (whole number ≥ 0). Values
 * from test-design/WW-23.feature, not from the code.
 */
class QuotaPolicyTest {
    @ParameterizedTest
    @CsvSource({"0, 3", "3, 3", "2, 3", "0, 0"})
    void aQuotaBetweenZeroAndTheAllocatedVehiclesIsAccepted(int quota, int allocated) {
        assertThat(QuotaPolicy.requireWithinAllocation(quota, allocated)).isEqualTo(quota);
    }

    @Test
    void oneAboveTheAllocatedVehiclesIsRefusedAndNamesTheCount() {
        assertThatThrownBy(() -> QuotaPolicy.requireWithinAllocation(4, 3))
                .isInstanceOfSatisfying(
                        QuotaAboveAllocationException.class,
                        e -> {
                            assertThat(e.allocatedVehicles()).isEqualTo(3);
                            assertThat(e.getMessage()).contains("3 allocated vehicles");
                        });
    }

    @Test
    void anOrganizationWithoutVehiclesAcceptsOnlyZero() {
        assertThat(QuotaPolicy.requireWithinAllocation(0, 0)).isZero();
        assertThatThrownBy(() -> QuotaPolicy.requireWithinAllocation(1, 0))
                .isInstanceOf(QuotaAboveAllocationException.class);
    }

    @ParameterizedTest
    @CsvSource({"8, 6, 6", "8, 8, 8", "8, 9, 8", "8, 10, 8", "0, 10, 0", "5, 0, 0"})
    void theEffectiveQuotaIsTheLowerOfConfiguredAndAllocated(
            int configured, int allocated, int effective) {
        assertThat(QuotaPolicy.effective(configured, allocated)).isEqualTo(effective);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "3", "2147483647"})
    void aWholeNumberAtLeastZeroIsAWellFormedQuota(String value) {
        assertThat(QuotaPolicy.parse(new BigDecimal(value))).isEqualTo(Integer.parseInt(value));
    }

    @Test
    void aWholeNumberWrittenWithAZeroFractionIsAccepted() {
        assertThat(QuotaPolicy.parse(new BigDecimal("3.0"))).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "1.5", "2147483648", "-0.5"})
    void anythingElseIsAFieldErrorOnQuota(String value) {
        assertThatThrownBy(() -> QuotaPolicy.parse(new BigDecimal(value)))
                .isInstanceOfSatisfying(
                        UseRulesValidationException.class,
                        e ->
                                assertThat(e.fields())
                                        .extracting(FieldError::field)
                                        .containsExactly("quota"));
    }

    @Test
    void aMissingQuotaIsAFieldErrorOnQuota() {
        assertThatThrownBy(() -> QuotaPolicy.parse(null))
                .isInstanceOfSatisfying(
                        UseRulesValidationException.class,
                        e ->
                                assertThat(e.fields())
                                        .extracting(FieldError::field)
                                        .containsExactly("quota"));
    }

    @Test
    void aNegativeAllocationIsAProgrammingError() {
        assertThatThrownBy(() -> QuotaPolicy.effective(1, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
