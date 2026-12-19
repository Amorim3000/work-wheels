package pt.ua.workwheels.billing.domain;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ReleaseSettlementTest {
    @Test
    void recordsAPreviouslyAuthorizedHoldAsSucceededAfterCancel() {
        assertEquals(
                new ReleaseSettlement("SUCCEEDED", "SUCCEEDED"),
                ReleaseSettlement.fromProviderStatusBeforeCancel("requires_capture"));
    }

    @Test
    void recordsAnUnconfirmedIntentAsClosedWithACompletedRelease() {
        assertEquals(
                new ReleaseSettlement("CLOSED", "SUCCEEDED"),
                ReleaseSettlement.fromProviderStatusBeforeCancel("requires_payment_method"));
    }

    @Test
    void alreadyCanceledIntentHasNoFundsToRelease() {
        assertEquals(
                new ReleaseSettlement("CLOSED", "CLOSED"),
                ReleaseSettlement.fromProviderStatusBeforeCancel("canceled"));
    }

    @Test
    void unknownProviderStateStaysRetryableInsteadOfInventingASettlement() {
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseSettlement.fromProviderStatusBeforeCancel("processing"));
    }
}
