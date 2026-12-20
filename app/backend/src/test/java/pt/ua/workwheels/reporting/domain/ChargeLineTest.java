package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import pt.ua.workwheels.reporting.domain.ChargeLine.Kind;

/** WW-89 SC-005 and spec US2: the charge lines of one finished trip. */
class ChargeLineTest {
    @Test
    void aTripWithNeitherOperationReadsNoCharge() {
        assertThat(ChargeLine.of(null, null, null, false, "EUR", "Logistics")).isEmpty();
    }

    @Test
    void overtimeIsOneLineNamingTheDepartmentBilledAndItsPaymentState() {
        // PO, W89-F-05 (20 Dec): the amount due, distinguishing paid, in progress and failed.
        assertThat(ChargeLine.of(400L, "PAID", null, false, "EUR", "Logistics"))
                .containsExactly(new ChargeLine(Kind.OVERTIME_PAID, 400, "EUR", "Logistics"));
        assertThat(ChargeLine.of(400L, "PROCESSING", null, false, "EUR", "Logistics"))
                .containsExactly(new ChargeLine(Kind.OVERTIME_PROCESSING, 400, "EUR", "Logistics"));
        assertThat(ChargeLine.of(400L, "FAILED", null, false, "EUR", "Logistics"))
                .containsExactly(new ChargeLine(Kind.OVERTIME_FAILED, 400, "EUR", "Logistics"));
    }

    @Test
    void aConfirmedCaptureIsKeptAndShownNextToOvertime() {
        assertThat(ChargeLine.of(400L, "PAID", 1000L, true, "EUR", "Logistics"))
                .containsExactly(
                        new ChargeLine(Kind.OVERTIME_PAID, 400, "EUR", "Logistics"),
                        new ChargeLine(Kind.DEPOSIT_KEPT, 1000, "EUR", "Logistics"));
    }

    @Test
    void anUnconfirmedCaptureIsNeverShownAsKept() {
        assertThat(ChargeLine.of(null, null, 1000L, false, "EUR", "Logistics"))
                .extracting(ChargeLine::kind)
                .containsExactly(Kind.DEPOSIT_CAPTURE_IN_PROGRESS);
    }

    @Test
    void aZeroAmountIsNotACharge() {
        assertThat(ChargeLine.of(0L, "PAID", 0L, true, "EUR", "Logistics")).isEmpty();
    }
}
