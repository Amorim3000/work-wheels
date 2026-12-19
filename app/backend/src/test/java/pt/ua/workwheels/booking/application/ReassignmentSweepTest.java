package pt.ua.workwheels.booking.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ReassignmentSweepTest {
    @Test
    void cursorAdvancesAcrossBatchesSoAnUnassignableFirstPageCannotStarveLaterBookings() {
        BookingStore store = mock(BookingStore.class);
        BookingReassignment reassignment = mock(BookingReassignment.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(ignored -> new SimpleTransactionStatus());
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        Instant firstStart = now.plusSeconds(60);
        Instant secondStart = now.plusSeconds(120);
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        when(store.findWithdrawnConfirmedBookings(now, null, null))
                .thenReturn(
                        List.of(
                                new BookingStore.ReassignableBooking(
                                        firstId, organizationId, firstStart)));
        when(store.findWithdrawnConfirmedBookings(now, firstStart, firstId))
                .thenReturn(
                        List.of(
                                new BookingStore.ReassignableBooking(
                                        secondId, organizationId, secondStart)));
        when(store.findWithdrawnConfirmedBookings(now, secondStart, secondId))
                .thenReturn(List.of());

        new ReassignmentSweep(store, reassignment, Clock.fixed(now, ZoneOffset.UTC), transactions)
                .runOnce();

        verify(reassignment).reassignBooking(organizationId, firstId, now);
        verify(reassignment).reassignBooking(organizationId, secondId, now);
        verify(store).findWithdrawnConfirmedBookings(now, secondStart, secondId);
    }
}
