package pt.ua.workwheels.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LedgerEntryTest {
    private final UUID tripId = UUID.randomUUID();
    private final LedgerEntry pending =
            LedgerEntry.pending(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    tripId,
                    EntryKind.DEPOSIT_HOLD,
                    1000,
                    "EUR",
                    "pm_card_visa");

    @Test
    void keyAndProviderReferenceAreFrozenBeforeConfirmationAndSuccess() {
        var created = pending.providerIntentCreated("pi_test_1", "requires_confirmation");
        var requested = created.confirmationRequested(Instant.parse("2026-12-16T10:00:00Z"));
        var succeeded =
                requested.succeed("requires_capture", Instant.parse("2026-12-16T10:00:01Z"));

        assertThat(pending.idempotencyKey()).isEqualTo("trip:" + tripId + ":DEPOSIT_HOLD");
        assertThat(succeeded.status()).isEqualTo(EntryStatus.SUCCEEDED);
        assertThat(succeeded.providerRef()).isEqualTo("pi_test_1");
        assertThat(succeeded.confirmRequestedAt()).isNotNull();
        assertThatThrownBy(() -> succeeded.fail("canceled", Instant.now()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void confirmationAndSuccessWithoutProviderIntentAreRejected() {
        assertThatThrownBy(() -> pending.confirmationRequested(Instant.now()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> pending.succeed("requires_capture", Instant.now()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() ->
                        new LedgerEntry(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                tripId,
                                EntryKind.DEPOSIT_HOLD,
                                "trip:" + tripId + ":DEPOSIT_HOLD",
                                1000,
                                "EUR",
                                "pm_card_visa",
                                EntryStatus.SUCCEEDED,
                                null,
                                "requires_capture",
                                null,
                                Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keyAndFrozenAmountAreRequired() {
        assertThat(pending.amountCents()).isEqualTo(1000);
        assertThatThrownBy(() ->
                        new LedgerEntry(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                tripId,
                                EntryKind.DEPOSIT_HOLD,
                                "other",
                                1000,
                                "EUR",
                                "pm_card_visa",
                                EntryStatus.PENDING,
                                null,
                                null,
                                null,
                                null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
