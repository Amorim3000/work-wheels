package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.maintenance.api.TicketSummary;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.application.TicketView;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;

/**
 * WW-26 ticket panel (FR-O5, Jira AC4), decisions W26-D1 and W26-D2: open = unresolved, unassigned
 * = status OPEN, near deadline = every unresolved ticket within the WW-116 time threshold, assigned
 * or not (Product Owner, PR #107, 2026-12-10). Tickets are written straight into the in-memory port
 * with fixed times, so the expected numbers do not depend on the opening code.
 */
class TicketSummaryTest {
    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final MembershipService memberships =
            new MembershipService() {
                @Override
                public List<Membership> findBySubject(String subject) {
                    return List.of();
                }

                @Override
                public Membership requireMembership(String subject, UUID organizationId) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public boolean isDeactivated(String subject) {
                    return false;
                }
            };

    /** No vehicle is known to this fake: the summary must not need one. */
    private TicketService service(double fraction) {
        return new TicketService(
                tickets,
                new FakeVehicles(),
                memberships,
                Clock.fixed(NOW, ZoneOffset.UTC),
                SlaPolicy.defaults(),
                fraction);
    }

    /** A P1 ticket (4 h window) created {@code ageMinutes} before NOW, in the given status. */
    private void p1(TicketStatus status, long ageMinutes) {
        Instant created = NOW.minus(Duration.ofMinutes(ageMinutes));
        tickets.insert(
                new Ticket(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        null,
                        TicketKind.REPAIR,
                        Priority.P1,
                        true,
                        "BRAKES",
                        "d",
                        status,
                        status == TicketStatus.OPEN ? null : "carlos.mendes",
                        created,
                        created.plus(Duration.ofHours(4)),
                        "ines.duarte",
                        0L));
    }

    @Test
    void anEmptyListGivesRealZeros() {
        assertThat(service(0.25).summary()).isEqualTo(new TicketSummary(0, 0, 0));
    }

    @Test
    void w26D2OpenCountsEveryUnresolvedTicketAndUnassignedOnlyStatusOpen() {
        p1(TicketStatus.OPEN, 10);
        p1(TicketStatus.OPEN, 20);
        p1(TicketStatus.ASSIGNED, 10);
        p1(TicketStatus.IN_PROGRESS, 10);
        p1(TicketStatus.RESOLVED, 10);

        TicketSummary summary = service(0.25).summary();

        assertThat(summary.open()).isEqualTo(4);
        assertThat(summary.unassigned()).isEqualTo(2);
    }

    @Test
    void w26D1NearDeadlineUsesTheWw116ThresholdBoundaryIncludedAndOverdueIncluded() {
        // 4 h window, 25%: near from 180 minutes of age on (1 h left).
        p1(TicketStatus.OPEN, 179); // 61 min left: not near
        p1(TicketStatus.OPEN, 180); // exactly 1 h left: near
        p1(TicketStatus.OPEN, 300); // overdue: near
        p1(TicketStatus.RESOLVED, 300); // resolved: not counted

        assertThat(service(0.25).summary().nearDeadline()).isEqualTo(2);
    }

    @Test
    void w26D1TheFractionIsTheWw116PropertyNotASecondRule() {
        p1(TicketStatus.OPEN, 100); // 140 min left, 58% of the window

        assertThat(service(0.25).summary().nearDeadline()).isZero();
        assertThat(service(0.6).summary().nearDeadline()).isEqualTo(1);
    }

    @Test
    void w26D1AssignedAndInProgressTicketsAtRiskAreCountedThoughTheListDoesNotHighlightThem() {
        p1(TicketStatus.OPEN, 10); // not near
        p1(TicketStatus.OPEN, 200); // near, unassigned
        p1(TicketStatus.ASSIGNED, 200); // near, assigned
        p1(TicketStatus.IN_PROGRESS, 260); // overdue, in progress
        p1(TicketStatus.ASSIGNED, 10); // assigned, not near

        TicketService service = service(0.25);
        List<TicketView> list = service.listUnresolved();

        assertThat(service.summary().nearDeadline()).isEqualTo(3);
        assertThat(list.stream().filter(TicketView::nearDeadline).count())
                .as("the list still highlights only unassigned tickets (WW-116 US3)")
                .isEqualTo(1);
        assertThat(service.summary().open()).isEqualTo(list.size());
    }
}
