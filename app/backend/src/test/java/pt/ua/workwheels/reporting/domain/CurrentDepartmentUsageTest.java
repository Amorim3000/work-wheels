package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Spec FR-005 and FR-007, with the figures of examples E1, E3, E4 and E5. */
class CurrentDepartmentUsageTest {
    @ParameterizedTest(name = "usage {0} of quota {1}: {2}, {3} %")
    @CsvSource({
        "2, 3, BELOW, 66.7",
        "3, 3, FULL, 100.0",
        "4, 3, OVER, 133.3",
        "0, 5, BELOW, 0.0",
        "4, 4, FULL, 100.0",
        "0, 0, NO_CAPACITY,",
        "2, 0, OVER,",
    })
    void stateAndPercentage(int usage, int quota, QuotaState state, BigDecimal percentage) {
        CurrentDepartmentUsage row =
                new CurrentDepartmentUsage(UUID.randomUUID(), "Radiology", usage, quota, quota);

        assertThat(row.state()).isEqualTo(state);
        assertThat(row.percentage()).isEqualTo(percentage);
    }
}
