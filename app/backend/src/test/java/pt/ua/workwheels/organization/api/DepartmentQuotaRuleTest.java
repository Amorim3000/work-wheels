package pt.ua.workwheels.organization.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** XD-07 (Reviewer decision): a department starts with quota = F, the organization's vehicles. */
class DepartmentQuotaRuleTest {
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 48, 75})
    void aNewDepartmentStartsWithTheOrganizationsAllocatedVehicles(int allocatedVehicles) {
        assertThat(DepartmentQuotaRule.initialQuota(allocatedVehicles))
                .isEqualTo(allocatedVehicles);
    }

    @Test
    void aNegativeCountIsAProgrammingError() {
        assertThatThrownBy(() -> DepartmentQuotaRule.initialQuota(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
