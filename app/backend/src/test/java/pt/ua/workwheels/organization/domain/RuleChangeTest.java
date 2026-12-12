package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T016. FR-007 technical domain only (Engineering recommendation): whole minutes, maximum duration
 * ≥ 1, turnaround ≥ 0, no-show ≥ 1, minimum battery 0..100. The product limits (XD-21,
 * RQ-01..RQ-04) are pending with the PO, so no boundary here is a product limit. Rows from the
 * "Technical domain of the four rules" outline of test-design/WW-23.feature.
 */
class RuleChangeTest {
    private static BigDecimal d(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private static RuleChange.Values change(
            String max, String battery, String turn, String noShow) {
        return RuleChange.of(d(max), d(battery), d(turn), d(noShow));
    }

    @Test
    void validValuesAreReturnedAsWholeNumbers() {
        RuleChange.Values v = change("90", "25", "5", "20");
        assertThat(v.maxDurationMinutes()).isEqualTo(90);
        assertThat(v.minBatteryPercent()).isEqualTo(25);
        assertThat(v.turnaroundMinutes()).isEqualTo(5);
        assertThat(v.noShowMinutes()).isEqualTo(20);
    }

    @ParameterizedTest
    @CsvSource({
        "maxDurationMinutes, 1, true",
        "maxDurationMinutes, 0, false",
        "maxDurationMinutes, 1.5, false",
        "minBatteryPercent, 0, true",
        "minBatteryPercent, 100, true",
        "minBatteryPercent, -1, false",
        "minBatteryPercent, 101, false",
        "turnaroundMinutes, 0, true",
        "turnaroundMinutes, -1, false",
        "noShowMinutes, 1, true",
        "noShowMinutes, 0, false",
        "noShowMinutes, 2147483648, false"
    })
    void technicalDomainOfEachRule(String field, String value, boolean accepted) {
        String max = field.equals("maxDurationMinutes") ? value : "120";
        String battery = field.equals("minBatteryPercent") ? value : "20";
        String turn = field.equals("turnaroundMinutes") ? value : "10";
        String noShow = field.equals("noShowMinutes") ? value : "15";
        if (accepted) {
            assertThat(change(max, battery, turn, noShow))
                    .isEqualTo(
                            new RuleChange.Values(
                                    Integer.parseInt(max),
                                    Integer.parseInt(battery),
                                    Integer.parseInt(turn),
                                    Integer.parseInt(noShow)));
        } else {
            assertThatThrownBy(() -> change(max, battery, turn, noShow))
                    .isInstanceOfSatisfying(
                            UseRulesValidationException.class,
                            e ->
                                    assertThat(e.fields())
                                            .extracting(FieldError::field)
                                            .containsExactly(field));
        }
    }

    @Test
    void everyInvalidOrMissingFieldIsReportedAtOnce() {
        assertThatThrownBy(() -> change(null, "101", "-1", "0"))
                .isInstanceOfSatisfying(
                        UseRulesValidationException.class,
                        e ->
                                assertThat(e.fields())
                                        .extracting(FieldError::field)
                                        .containsExactly(
                                                "maxDurationMinutes",
                                                "minBatteryPercent",
                                                "turnaroundMinutes",
                                                "noShowMinutes"));
    }
}
