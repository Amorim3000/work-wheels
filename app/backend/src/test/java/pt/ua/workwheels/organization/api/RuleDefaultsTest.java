package pt.ua.workwheels.organization.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T004 / SC-003: {@link RuleDefaults} equals the Organisation-scope rows of Table 3.1, read from
 * the product baseline itself, so a change in either is caught.
 */
class RuleDefaultsTest {
    private static String baseline;

    @BeforeAll
    static void readBaseline() throws IOException {
        Path path = Path.of("../../doc/content/requirements/product-baseline.md");
        assertThat(path).as("product baseline next to the backend").exists();
        baseline = Files.readString(path);
    }

    /** The first number in the Value column of the Table 3.1 row whose parameter starts so. */
    private static String value(String parameter) {
        Matcher row =
                Pattern.compile(
                                "^\\| " + Pattern.quote(parameter) + "[^|]*\\| ([^|]+)\\|",
                                Pattern.MULTILINE)
                        .matcher(baseline);
        assertThat(row.find()).as("Table 3.1 row %s", parameter).isTrue();
        Matcher number = Pattern.compile("\\d+(\\.\\d+)?").matcher(row.group(1));
        assertThat(number.find()).as("number in row %s", parameter).isTrue();
        return number.group();
    }

    @Test
    void theFourEditableRulesStartAtTable31() {
        assertThat(RuleDefaults.MAX_DURATION)
                .isEqualTo(Duration.ofMinutes(Long.parseLong(value("Maximum duration (BR3)"))));
        assertThat(RuleDefaults.MIN_BATTERY_PERCENT)
                .isEqualTo(Integer.parseInt(value("Minimum battery (BR4)")));
        assertThat(RuleDefaults.TURNAROUND)
                .isEqualTo(Duration.ofMinutes(Long.parseLong(value("Turnaround (BR22)"))));
        assertThat(RuleDefaults.NO_SHOW)
                .isEqualTo(Duration.ofMinutes(Long.parseLong(value("No-show (BR21)"))));
    }

    @Test
    void theOtherOrganisationScopeValuesKeepTheirOfficialDefaults() {
        assertThat(RuleDefaults.DEPOSIT_CENTS)
                .isEqualTo(Long.parseLong(value("Deposit (BR12)")) * 100);
        assertThat(RuleDefaults.DEPOSIT_CURRENCY).isEqualTo("EUR");
        assertThat(RuleDefaults.BOOKING_HORIZON)
                .isEqualTo(Duration.ofDays(Long.parseLong(value("Booking horizon (BR26)"))));
        assertThat(RuleDefaults.OVERTIME_GRACE)
                .isEqualTo(Duration.ofMinutes(Long.parseLong(value("Overtime grace (BR13)"))));
        assertThat(RuleDefaults.OVERTIME_RATE_CENTS_PER_15_MIN)
                .isEqualTo(Long.parseLong(value("Overtime rate (BR13)")) * 100);
        assertThat(RuleDefaults.OVERDUE_FACTOR)
                .isEqualTo(Integer.parseInt(value("Overdue factor (BR25)").replace("F = ", "")));
        assertThat(RuleDefaults.HUB_MARGIN_DEFAULT)
                .isEqualByComparingTo(new BigDecimal(value("Hub margin (BR23)")));
    }

    @Test
    void theDefaultRulesOfAnOrganizationCarryEveryEditableValueAtVersionZero() {
        var id = java.util.UUID.randomUUID();
        UseRules rules = RuleDefaults.rulesFor(id);
        assertThat(rules.organizationId()).isEqualTo(id);
        assertThat(rules.version()).isZero();
        assertThat(rules.maxDuration()).isEqualTo(RuleDefaults.MAX_DURATION);
        assertThat(rules.minBatteryPercent()).isEqualTo(RuleDefaults.MIN_BATTERY_PERCENT);
        assertThat(rules.turnaround()).isEqualTo(RuleDefaults.TURNAROUND);
        assertThat(rules.noShow()).isEqualTo(RuleDefaults.NO_SHOW);
        assertThat(rules.depositAmountCents()).isEqualTo(RuleDefaults.DEPOSIT_CENTS);
        assertThat(rules.depositCurrency()).isEqualTo(RuleDefaults.DEPOSIT_CURRENCY);
    }
}
