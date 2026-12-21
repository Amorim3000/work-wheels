package pt.ua.workwheels.booking.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.api.TransitionOutcome;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;

class TripQueryServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-01T10:00:00Z");

    @Test
    void overdueAndRecoveryTransitionsAreIdempotentAndCompletedFactsStayReadable() {
        TripStore store = mock(TripStore.class);
        Trip inProgress = activeTrip();
        AtomicReference<Trip> current = new AtomicReference<>(inProgress);
        when(store.lockByIdForUpdate(inProgress.id()))
                .thenAnswer(call -> Optional.of(current.get()));
        doAnswer(
                        call -> {
                            current.set(call.getArgument(0));
                            return null;
                        })
                .when(store)
                .update(any());
        TripQueryService service =
                new TripQueryService(store, Clock.fixed(NOW, ZoneOffset.UTC), null);

        assertEquals(TransitionOutcome.TRANSITIONED, service.markOverdue(inProgress.id()));
        assertEquals(TripStatus.OVERDUE, current.get().status());
        assertEquals(TransitionOutcome.UNCHANGED, service.markOverdue(inProgress.id()));
        assertEquals(
                TransitionOutcome.TRANSITIONED, service.closeAfterRecovery(inProgress.id(), NOW));
        assertEquals(TripStatus.RECOVERED, current.get().status());
        assertEquals(TransitionOutcome.UNCHANGED, service.closeAfterRecovery(inProgress.id(), NOW));
        verify(store, times(2)).update(any());
    }

    @Test
    void completedReadUsesRequestedOrganizationAndHalfOpenStartInclusiveEndExclusiveWindow() {
        TripStore store = mock(TripStore.class);
        Trip completed = activeTrip().endAt(NOW.minusSeconds(1), UUID.randomUUID());
        UUID organization = completed.organizationId();
        Instant from = NOW.minusSeconds(60), to = NOW;
        when(store.completedBetween(organization, from, to)).thenReturn(List.of(completed));
        TripQueryService service =
                new TripQueryService(store, Clock.fixed(NOW, ZoneOffset.UTC), null);

        var facts = service.between(organization, from, to);

        assertEquals(1, facts.size());
        assertEquals(completed.id(), facts.getFirst().tripId());
        assertEquals(completed.departmentId(), facts.getFirst().departmentId());
        verify(store).completedBetween(organization, from, to);
    }

    @Test
    void historyUsesAnExtraRowToReportMoreAndRejectsOutOfRangePageSizes() {
        TripStore store = mock(TripStore.class);
        Trip trip = activeTrip();
        when(store.history("subject", null, null, 3)).thenReturn(List.of(trip, trip, trip));
        TripQueryService service =
                new TripQueryService(store, Clock.fixed(NOW, ZoneOffset.UTC), null);

        var page = service.historyOf("subject", null, null, 2);

        assertEquals(2, page.items().size());
        assertTrue(page.hasMore());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.historyOf("subject", null, null, 101));
    }

    private static Trip activeTrip() {
        Instant start = NOW.minusSeconds(600);
        return Trip.starting(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "subject",
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        start.minusSeconds(1))
                .activate(start, NOW.plusSeconds(600), UUID.randomUUID(), true);
    }
}
