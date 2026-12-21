package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.booking.api.TransitionOutcome;
import pt.ua.workwheels.booking.api.TripFacts;
import pt.ua.workwheels.booking.api.TripHistoryPage;
import pt.ua.workwheels.booking.api.TripLifecycle;
import pt.ua.workwheels.booking.api.TripReads;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;

/**
 * WW-88 T042 and WW-87 T034 on PostgreSQL: the hooks WW-118 calls (markOverdue, closeAfterRecovery)
 * racing a return, their tenant scope, and the owner's trip history pages.
 */
class TripLifecycleIT extends TripITSupport {
    @Autowired private TripLifecycle lifecycle;
    @Autowired private TripReads reads;
    @Autowired private TicketService tickets;

    @Test
    void aReturnRacingTheOverdueJobCompletesTheTripOnceWithOneRelease() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<TransitionOutcome> seen = new ArrayList<>();
        try {
            for (int run = 0; run < 8; run++) {
                String subject = employee();
                UUID booking = booking(subject, vehicleAtHub(80));
                String trip = started(booking, subject);
                overtime(trip);
                CyclicBarrier together = new CyclicBarrier(2);

                Future<Answer> ended =
                        pool.submit(() -> {
                            together.await(5, TimeUnit.SECONDS);
                            return end(trip, hub, subject);
                        });
                Future<TransitionOutcome> marked =
                        pool.submit(() -> {
                            together.await(5, TimeUnit.SECONDS);
                            return markOverdue(org.id(), trip);
                        });

                Answer answer = ended.get(30, TimeUnit.SECONDS);
                TransitionOutcome outcome = marked.get(30, TimeUnit.SECONDS);
                seen.add(outcome);
                assertThat(answer.status()).as("run %s: %s", run, answer.body()).isEqualTo(200);
                assertThat(outcome)
                        .as("run %s", run)
                        .isIn(TransitionOutcome.TRANSITIONED, TransitionOutcome.NOT_ACTIVE);
                assertThat(one("SELECT status FROM trip WHERE id=?::uuid", trip))
                        .isEqualTo("COMPLETED");
                assertThat(ledger(booking))
                        .as("run %s: one hold, one release and one overtime charge (WW-118)", run)
                        .containsExactly(
                                "DEPOSIT_HOLD:SUCCEEDED",
                                "DEPOSIT_RELEASE:PENDING",
                                "OVERTIME:PENDING");
                assertThat(
                                one(
                                        "SELECT state || ':' || current_hub_id FROM vehicle v JOIN trip t ON t.vehicle_id=v.id WHERE t.id=?::uuid",
                                        trip))
                        .isEqualTo("AVAILABLE:" + hub);
                assertThat(markOverdue(org.id(), trip)).isEqualTo(TransitionOutcome.NOT_ACTIVE);
            }
        } finally {
            pool.shutdownNow();
        }
        settleReleases();
        // Both orders are legal; the run only has to show that neither breaks the trip.
        assertThat(seen).hasSize(8);
    }

    /**
     * T032: a return (booking, trip, vehicle, hub) racing a blocking ticket (advisory lock,
     * vehicle, ticket) on the same vehicle. Neither waits forever, and whichever wins, BR18 holds:
     * a vehicle with an open blocking ticket is never left AVAILABLE.
     */
    @Test
    void aReturnRacingABlockingTicketNeverLeavesTheVehicleAvailable() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int run = 0; run < 8; run++) {
                String subject = employee();
                UUID bike = vehicleAtHub(80);
                String trip = started(booking(subject, bike), subject);
                CyclicBarrier together = new CyclicBarrier(2);

                Future<Answer> ended =
                        pool.submit(() -> {
                            together.await(5, TimeUnit.SECONDS);
                            return end(trip, hub, subject);
                        });
                Future<?> ticket =
                        pool.submit(() -> {
                            together.await(5, TimeUnit.SECONDS);
                            return TenantContext.system(() ->
                                    tickets.open(
                                            new OpenTicketCommand(
                                                    bike,
                                                    "REPAIR",
                                                    "P1",
                                                    true,
                                                    "BRAKES",
                                                    "Synthetic brake fault",
                                                    "ines.duarte")));
                        });

                Answer answer = ended.get(30, TimeUnit.SECONDS);
                ticket.get(30, TimeUnit.SECONDS);
                assertThat(answer.status()).as("run %s: %s", run, answer.body()).isEqualTo(200);
                assertThat(
                                one(
                                        "SELECT state || ':' || current_hub_id FROM vehicle WHERE id=?",
                                        bike))
                        .as("run %s", run)
                        .isEqualTo("MAINTENANCE:" + hub);
                assertThat(
                                one(
                                        "SELECT count(*)::text FROM maintenance_ticket WHERE vehicle_id=? AND blocking AND status <> 'RESOLVED'",
                                        bike))
                        .isEqualTo("1");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anOverdueTripIsReturnedNormallyAndCannotThenBeClosedAsRecovered() {
        UUID booking = booking(employee, vehicle);
        String trip = started(booking, employee);
        overtime(trip);

        assertThat(markOverdue(org.id(), trip)).isEqualTo(TransitionOutcome.TRANSITIONED);
        assertThat(markOverdue(org.id(), trip)).isEqualTo(TransitionOutcome.UNCHANGED);
        Answer returned = end(trip, hub, employee);

        assertThat(returned.status()).as(returned.body()).isEqualTo(200);
        assertThat(returned.read("$.status")).isEqualTo("COMPLETED");
        assertThat(closeAfterRecovery(org.id(), trip)).isEqualTo(TransitionOutcome.NOT_ACTIVE);
        assertThat(ledger(booking))
                // WW-118: the return was 30 minutes late, so it also records its overtime charge.
                .containsExactly(
                        "DEPOSIT_HOLD:SUCCEEDED", "DEPOSIT_RELEASE:PENDING", "OVERTIME:PENDING");
        settleReleases();
    }

    @Test
    void theHooksSeeOnlyTripsOfTheirOrganization() {
        UUID booking = booking(employee, vehicle);
        String trip = started(booking, employee);
        overtime(trip);
        OrganizationFixtures.Org other = organizations.client("Trips elsewhere");

        assertThat(markOverdue(other.id(), trip)).isEqualTo(TransitionOutcome.NOT_ACTIVE);
        assertThat(one("SELECT status FROM trip WHERE id=?::uuid", trip)).isEqualTo("IN_PROGRESS");
        assertThat(markOverdue(org.id(), trip)).isEqualTo(TransitionOutcome.TRANSITIONED);
        assertThat(closeAfterRecovery(other.id(), trip)).isEqualTo(TransitionOutcome.NOT_ACTIVE);
        assertThat(one("SELECT status FROM trip WHERE id=?::uuid", trip)).isEqualTo("OVERDUE");
        assertThat(closeAfterRecovery(org.id(), trip)).isEqualTo(TransitionOutcome.TRANSITIONED);
        assertThat(closeAfterRecovery(org.id(), trip)).isEqualTo(TransitionOutcome.UNCHANGED);
        assertThat(one("SELECT status FROM trip WHERE id=?::uuid", trip)).isEqualTo("RECOVERED");
        // WW-118 FR-006 (Francisco, point 3): the closing instant is the trip's actual end.
        assertThat(one("SELECT (actual_end IS NOT NULL)::text FROM trip WHERE id=?::uuid", trip))
                .isEqualTo("true");
    }

    /** The read WW-31 uses for BOOKING_IN_PROGRESS: only product trips, only in their tenant. */
    @Test
    void productTripStatusOfABookingFollowsTheTripAndHidesAttempts() {
        UUID booking = booking(employee, vehicle);
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_BEFORE);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        assertThat(statusOf(org.id(), booking)).as("an open attempt is not a trip").isEmpty();

        String trip = started(booking, employee);
        assertThat(statusOf(org.id(), booking)).contains("IN_PROGRESS");
        assertThat(statusOf(organizations.client("Elsewhere").id(), booking)).isEmpty();
        overtime(trip);
        markOverdue(org.id(), trip);
        assertThat(statusOf(org.id(), booking)).contains("OVERDUE");
        assertThat(end(trip, hub, employee).status()).isEqualTo(200);
        assertThat(statusOf(org.id(), booking)).contains("COMPLETED");
        assertThat(statusOf(org.id(), UUID.randomUUID())).isEmpty();
    }

    private java.util.Optional<String> statusOf(UUID organization, UUID booking) {
        return TenantContext.call(
                TenantContext.Scope.of(organization),
                () -> reads.productTripStatusOfBooking(booking));
    }

    @Test
    void historyPagesWalkEveryOwnTripOnceEvenWhenStartsTie() {
        List<String> mine = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String trip = started(booking(employee, vehicleAtHub(80)), employee);
            assertThat(end(trip, hub, employee).status()).isEqualTo(200);
            mine.add(trip);
        }
        String someoneElse = employee();
        String theirs = started(booking(someoneElse, vehicleAtHub(80)), someoneElse);
        // Three trips share one start: only the id orders them, the cursor must not skip or repeat.
        Instant tie = Instant.parse("2026-12-01T09:00:00Z");
        organizations.system(() ->
                jdbc.sql("UPDATE trip SET actual_start=? WHERE id IN (?::uuid, ?::uuid, ?::uuid)")
                        .params(Timestamp.from(tie), mine.get(0), mine.get(2), mine.get(4))
                        .update());

        List<TripFacts> all = new ArrayList<>();
        List<Boolean> more = new ArrayList<>();
        TripHistoryPage page = history(employee, null, null);
        while (true) {
            all.addAll(page.items());
            more.add(page.hasMore());
            if (!page.hasMore()) break;
            TripFacts last = page.items().getLast();
            page = history(employee, last.actualStart(), last.id());
        }

        List<String> walked = all.stream().map(t -> t.id().toString()).toList();
        assertThat(walked).containsExactlyInAnyOrderElementsOf(mine).doesNotContain(theirs);
        assertThat(walked).doesNotHaveDuplicates();
        assertThat(more).containsExactly(true, true, false);
        assertThat(all).allMatch(t -> t.subject().equals(employee));
        for (int i = 1; i < all.size(); i++) {
            TripFacts previous = all.get(i - 1);
            TripFacts current = all.get(i);
            assertThat(
                            previous.actualStart().isAfter(current.actualStart())
                                    || (previous.actualStart().equals(current.actualStart())
                                            && previous.id()
                                                            .toString()
                                                            .compareTo(current.id().toString())
                                                    > 0))
                    // PostgreSQL orders uuid by unsigned bytes, as their hex text does (not
                    // UUID.compareTo).
                    .as("newest first, then by id")
                    .isTrue();
        }
    }

    private String started(UUID booking, String subject) {
        Answer started = start(booking, subject);
        assertThat(started.status()).as(started.body()).isEqualTo(201);
        return started.read("$.id");
    }

    /** The trip is past its return-by time, which is what makes WW-118's job pick it. */
    private void overtime(String trip) {
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET planned_end=now() - interval '30 minutes' WHERE id=?::uuid")
                        .param(trip)
                        .update());
    }

    private TransitionOutcome markOverdue(UUID organization, String trip) {
        return TenantContext.call(
                TenantContext.Scope.of(organization),
                () -> tx.execute(status -> lifecycle.markOverdue(UUID.fromString(trip))));
    }

    private TransitionOutcome closeAfterRecovery(UUID organization, String trip) {
        return TenantContext.call(
                TenantContext.Scope.of(organization),
                () ->
                        tx.execute(status ->
                                lifecycle.closeAfterRecovery(
                                        UUID.fromString(trip), Instant.now())));
    }

    private TripHistoryPage history(String subject, Instant cursorStart, UUID cursorId) {
        return TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () -> reads.historyOf(subject, cursorStart, cursorId, 2));
    }
}
