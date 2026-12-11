package pt.ua.workwheels.maintenance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * WW-34 (US14 AC2 and AC5): the technician's order is total and does not depend on storage order.
 */
class TicketOrderTest {
    private static final Instant T0 = Instant.parse("2026-12-07T09:00:00Z");
    private static final SlaPolicy SLA = SlaPolicy.defaults();

    private static Ticket ticket(String priority, Instant createdAt) {
        return Ticket.open(
                UUID.randomUUID(),
                null,
                "REPAIR",
                priority,
                true,
                "BRAKES",
                "d",
                "ines.duarte",
                createdAt,
                SLA);
    }

    @Test
    void aMoreUrgentPriorityComesFirstEvenWithALaterDeadlineThanALessUrgentOne() {
        Ticket p3 = ticket("P3", T0);
        Ticket p1 =
                ticket(
                        "P1",
                        T0.plus(
                                Duration.ofHours(
                                        70))); // deadline T0+74 h, after the P3 deadline T0+72 h
        Ticket p2 = ticket("P2", T0);

        List<Ticket> sorted = sorted(p3, p2, p1);

        assertThat(sorted)
                .extracting(Ticket::priority)
                .containsExactly(Priority.P1, Priority.P2, Priority.P3);
    }

    @Test
    void withinOnePriorityTheEarlierDeadlineComesFirst() {
        Ticket later = ticket("P2", T0.plus(Duration.ofHours(2)));
        Ticket earlier = ticket("P2", T0);

        assertThat(sorted(later, earlier)).containsExactly(earlier, later);
    }

    @Test
    void aTieOnPriorityAndDeadlineIsBrokenByCreationTimeThenById() {
        // Same priority and deadline, different creation time; ids are fixed so that the id order
        // is the
        // opposite of the creation order and the test cannot pass by chance.
        UUID smallId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID mediumId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID largeId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        Ticket base = ticket("P1", T0);
        Ticket earliest = withIdAndCreatedAt(base, largeId, T0);
        Ticket middleA = withIdAndCreatedAt(base, mediumId, T0.plus(Duration.ofMinutes(5)));
        Ticket middleB = withIdAndCreatedAt(base, smallId, T0.plus(Duration.ofMinutes(5)));

        assertThat(sorted(middleA, middleB, earliest)).containsExactly(earliest, middleB, middleA);
        assertThat(sorted(earliest, middleA, middleB)).containsExactly(earliest, middleB, middleA);
    }

    @Test
    void theOrderIsTheSameForEveryShuffleOfTheInput() {
        List<Ticket> tickets = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            tickets.add(
                    ticket(new String[] {"P1", "P2", "P3"}[i % 3], T0.plusSeconds(i % 4 * 60L)));
        }
        List<Ticket> expected = sorted(tickets.toArray(new Ticket[0]));

        for (int seed = 0; seed < 25; seed++) {
            List<Ticket> shuffled = new ArrayList<>(tickets);
            Collections.shuffle(shuffled, new Random(seed));
            assertThat(sorted(shuffled.toArray(new Ticket[0]))).isEqualTo(expected);
        }
    }

    private static List<Ticket> sorted(Ticket... tickets) {
        List<Ticket> list = new ArrayList<>(List.of(tickets));
        list.sort(TicketOrder.forTechnician());
        return list;
    }

    /**
     * A ticket with the same priority and deadline as {@code base} but another id and creation
     * time.
     */
    private static Ticket withIdAndCreatedAt(Ticket base, UUID id, Instant createdAt) {
        return new Ticket(
                id,
                base.vehicleId(),
                base.organizationId(),
                base.kind(),
                base.priority(),
                base.blocking(),
                base.faultCategory(),
                base.description(),
                base.status(),
                base.assigneeSubject(),
                createdAt,
                base.deadline(),
                base.createdBy(),
                0L);
    }
}
