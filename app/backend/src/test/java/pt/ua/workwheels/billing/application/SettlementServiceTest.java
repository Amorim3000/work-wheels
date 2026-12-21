package pt.ua.workwheels.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.billing.api.TripEndFacts;

class SettlementServiceTest {
    @Test
    void nothingHeldIsCountedAsASettlementAnomaly() {
        Deposits deposits = mock(Deposits.class);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        TripEndFacts facts =
                new TripEndFacts(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Instant.parse("2026-12-17T10:00:00Z"),
                        Instant.parse("2026-12-17T09:30:00Z"),
                        60,
                        null,
                        false,
                        null);
        when(deposits.requestRelease(
                        facts.tripId(), pt.ua.workwheels.billing.api.ReleaseReason.TRIP_ENDED))
                .thenReturn(ReleaseOutcome.NOTHING_HELD);
        SettlementService service =
                new SettlementService(
                        deposits, meters, mock(OvertimeCharges.class), mock(DepositCaptures.class));

        assertThat(service.onTripEnded(facts)).isEqualTo(ReleaseOutcome.NOTHING_HELD);
        assertThat(meters.counter("workwheels.billing.release.nothing_held").count()).isEqualTo(1);
    }
}
