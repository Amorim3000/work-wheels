package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import pt.ua.workwheels.reporting.domain.ChargeLine.Kind;

/** WW-89 SC-005 and spec US2: the charge lines of one finished trip. */
class ChargeLineTest {
    @Test
    void aTripWithNeitherOperationReadsNoCharge() {
        assertThat(ChargeLine.of(null, null, false, "EUR", "Logistics")).isEmpty();
    }

    @Test
    void overtimeIsOneLineNamingTheDepartmentBilled() {
        assertThat(ChargeLine.of(400L, null, false, "EUR", "Logistics"))
                .containsExactly(new ChargeLine(Kind.OVERTIME, 400, "EUR", "Logistics"));
    }

    @Test
    void aConfirmedCaptureIsKeptAndShownNextToOvertime() {
        assertThat(ChargeLine.of(400L, 1000L, true, "EUR", "Logistics"))
                .containsExactly(
                        new ChargeLine(Kind.OVERTIME, 400, "EUR", "Logistics"),
                        new ChargeLine(Kind.DEPOSIT_KEPT, 1000, "EUR", "Logistics"));
    }

    @Test
    void anUnconfirmedCaptureIsNeverShownAsKept() {
        assertThat(ChargeLine.of(null, 1000L, false, "EUR", "Logistics"))
                .extracting(ChargeLine::kind)
                .containsExactly(Kind.DEPOSIT_CAPTURE_IN_PROGRESS);
    }

    @Test
    void aZeroAmountIsNotACharge() {
        assertThat(ChargeLine.of(0L, 0L, true, "EUR", "Logistics")).isEmpty();
    }
}
