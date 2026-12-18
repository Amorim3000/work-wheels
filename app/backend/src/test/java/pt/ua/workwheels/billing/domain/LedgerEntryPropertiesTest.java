package pt.ua.workwheels.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class LedgerEntryPropertiesTest {
    enum Event {
        CREATE_INTENT,
        REQUEST_CONFIRMATION,
        SUCCEED,
        FAIL,
        CLOSE
    }

    @Provide
    Arbitrary<List<Event>> eventSequences() {
        return Arbitraries.of(Event.values()).list().ofMaxSize(60);
    }

    @Property(tries = 250)
    void eventSequencesNeverLoseTheFrozenIdentityOrSucceedWithoutAProviderIntent(
            @ForAll("eventSequences") List<Event> events) {
        UUID tripId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        LedgerEntry entry =
                LedgerEntry.pending(
                        rowId,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        tripId,
                        EntryKind.DEPOSIT_HOLD,
                        2500,
                        "EUR",
                        "pm_test");
        String frozenKey = entry.idempotencyKey();

        for (int i = 0; i < events.size(); i++) {
            Instant at = Instant.parse("2026-12-17T10:00:00Z").plusSeconds(i);
            try {
                entry =
                        switch (events.get(i)) {
                            case CREATE_INTENT ->
                                    entry.providerIntentCreated("pi_test", "requires_confirmation");
                            case REQUEST_CONFIRMATION -> entry.confirmationRequested(at);
                            case SUCCEED -> entry.succeed("requires_capture", at);
                            case FAIL -> entry.fail("requires_payment_method", at);
                            case CLOSE -> entry.close("canceled", at);
                        };
            } catch (IllegalStateException terminalOrMissingIntent) {
                // The event is not legal from this current state; rejected events leave the row
                // intact.
            }

            assertThat(entry.id()).isEqualTo(rowId);
            assertThat(entry.tripId()).isEqualTo(tripId);
            assertThat(entry.kind()).isEqualTo(EntryKind.DEPOSIT_HOLD);
            assertThat(entry.idempotencyKey()).isEqualTo(frozenKey);
            assertThat(entry.amountCents()).isEqualTo(2500);
            if (entry.status() == EntryStatus.SUCCEEDED) {
                assertThat(entry.providerRef()).isNotBlank();
            }
        }
    }
}
