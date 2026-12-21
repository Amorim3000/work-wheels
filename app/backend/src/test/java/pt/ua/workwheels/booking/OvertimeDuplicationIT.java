package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Function;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import pt.ua.workwheels.booking.application.OverdueJob;
import pt.ua.workwheels.booking.support.PaymentOracles;
import pt.ua.workwheels.booking.support.PaymentOracles.LedgerRow;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.StripeStub.Call;
import pt.ua.workwheels.support.StripeStub.Entry;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-118 T040, SLO7 for the new payments: at least 100 forced provider faults over the overtime
 * charge (create, confirm, retrieve) and the deposit capture, with the reconciler retrying, never
 * charge a trip twice or capture a deposit twice. Half of the trips are returned late (US1), half
 * are closed by the operator after recovery (US3). The protocol follows PaymentDuplicationIT; the
 * oracle values need the independent test design of T004 (D16).
 */
class OvertimeDuplicationIT extends TripITSupport {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID FLEET_OPERATIONS =
            UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
    private static final int RETURNED = 20;
    private static final int RECOVERED = 20;
    private static final List<Fault> F1_TO_F8 =
            List.of(
                    Fault.DELAY_AFTER,
                    Fault.DELAY_BEFORE,
                    Fault.RESET_AFTER,
                    Fault.RESET_BEFORE,
                    Fault.ERROR_AFTER,
                    Fault.ERROR_BEFORE,
                    Fault.CONFLICT,
                    Fault.RATE_LIMIT);

    @Autowired OverdueJob job;

    private record Started(String id, String subject) {}

    /** Each scheduled fault once, in seeded order, as the calls arrive; cancels are left alone. */
    private static Function<Call, Fault> schedule(long seed) {
        Map<Operation, ConcurrentLinkedQueue<Integer>> plan = new EnumMap<>(Operation.class);
        Random random = new Random(seed);
        plan.put(Operation.CREATE, queue(random, 5, 20));
        plan.put(Operation.CONFIRM, queue(random, 6, 20));
        plan.put(Operation.CAPTURE, queue(random, 4, 10));
        plan.put(Operation.RETRIEVE, queue(random, 2, 10));
        return call -> {
            ConcurrentLinkedQueue<Integer> calls = plan.get(call.operation());
            Integer next = calls == null ? null : calls.poll();
            return next == null || next < 0 ? null : F1_TO_F8.get(next);
        };
    }

    private static ConcurrentLinkedQueue<Integer> queue(Random random, int each, int normal) {
        List<Integer> calls = new ArrayList<>(Collections.nCopies(normal, -1));
        for (int i = 0; i < each; i++)
            for (int fault = 0; fault < F1_TO_F8.size(); fault++) calls.add(fault);
        Collections.shuffle(calls, random);
        return new ConcurrentLinkedQueue<>(calls);
    }

    private Started started() {
        String subject = employee();
        UUID booking = booking(subject, vehicleAtHub(80));
        Answer answer = start(booking, subject);
        assertThat(answer.status()).as(answer.body()).isEqualTo(201);
        return new Started(answer.read("$.id"), subject);
    }

    private int recover(String trip, String manager) throws Exception {
        return mvc.perform(
                        post("/api/v1/trips/{id}/recovery", trip)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"faultConfirmed\":false}")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + TestTokens.token(
                                                        manager, "work-wheels-fleet-manager")))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private boolean pending() {
        return !rows(
                        "SELECT 1 FROM ledger_entry WHERE organization_id=? AND status='PENDING' AND kind IN ('OVERTIME','DEPOSIT_CAPTURE','DEPOSIT_RELEASE')",
                        org.id())
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(longs = {118_400L, 118_401L})
    void forcedFaultsOverOvertimeAndCaptureNeverChargeTwice(long seed) throws Exception {
        List<Started> returned = new ArrayList<>();
        List<Started> recovered = new ArrayList<>();
        for (int i = 0; i < RETURNED; i++) returned.add(started());
        for (int i = 0; i < RECOVERED; i++) recovered.add(started());
        STRIPE.faults(schedule(seed));

        // E + 26 min: two blocks of overtime for each late return.
        CLOCK.advance(Duration.ofMinutes(29 + 26));
        for (Started trip : returned)
            assertThat(end(trip.id(), otherHub, trip.subject()).status()).isEqualTo(200);
        // E + 40 min: the others are overdue and closed by the operator, deposit captured.
        CLOCK.advance(Duration.ofMinutes(14));
        job.runOnce();
        String manager = organizations.member(OPERATOR, FLEET_OPERATIONS, Role.FLEET_MANAGER);
        for (Started trip : recovered) assertThat(recover(trip.id(), manager)).isEqualTo(200);

        int runs = 0;
        for (; runs < 400 && pending(); runs++) {
            CLOCK.advance(Duration.ofMinutes(1)); // past the 45 s lease of an interrupted attempt
            reconciler.runOnce();
        }
        // A create that ran but answered 500 is replayed for its key (W118-F-09) until the provider
        // prunes the key after about a day; the orphaned intent is never confirmed.
        for (int day = 0; day < 5 && pending(); day++) {
            CLOCK.advance(Duration.ofHours(25));
            STRIPE.forgetKeys();
            for (int i = 0; i < 100 && pending(); i++, runs++) {
                CLOCK.advance(Duration.ofMinutes(1));
                reconciler.runOnce();
            }
        }
        assertThat(
                        rows(
                                "SELECT trip_id, kind, status FROM ledger_entry WHERE organization_id=? AND status='PENDING'",
                                org.id()))
                .as("payments that never settled")
                .isEmpty();

        assertNoDuplicate();
        for (Started trip : returned) {
            assertThat(ledgerOf(trip)).contains("OVERTIME:SUCCEEDED", "DEPOSIT_RELEASE:SUCCEEDED");
            assertThat(STRIPE.chargesPerTrip()).containsEntry(trip.id(), 1);
        }
        for (Started trip : recovered) {
            assertThat(ledgerOf(trip))
                    .contains("OVERTIME:SUCCEEDED", "DEPOSIT_CAPTURE:SUCCEEDED")
                    .noneMatch(l -> l.startsWith("DEPOSIT_RELEASE"));
            assertThat(STRIPE.chargesPerTrip()).containsEntry(trip.id(), 1);
        }
        assertThat(STRIPE.depositsCaptured())
                .containsExactlyInAnyOrderElementsOf(recovered.stream().map(Started::id).toList());
        assertRunIsValid(seed, runs);
    }

    private List<String> ledgerOf(Started trip) {
        return rows("SELECT kind, status FROM ledger_entry WHERE trip_id=?::uuid", trip.id())
                .stream()
                .map(r -> r.get("kind") + ":" + r.get("status"))
                .toList();
    }

    /**
     * O-1 and O-2 of WW-87 for WW-118: one ledger row per kind, one confirmation per intent, one
     * charge and one capture per trip.
     */
    private void assertNoDuplicate() {
        List<LedgerRow> ledger =
                rows(
                                "SELECT trip_id::text AS trip, kind FROM ledger_entry WHERE organization_id=?",
                                org.id())
                        .stream()
                        .map(r -> new LedgerRow(r.get("trip").toString(), r.get("kind").toString()))
                        .toList();
        assertThat(PaymentOracles.duplicateEntries(ledger)).isEmpty();
        // An orphaned, never confirmed intent may exist (W118-F-09); money moves once per trip.
        assertThat(STRIPE.chargesPerTrip())
                .allSatisfy((trip, charges) -> assertThat(charges).as(trip).isEqualTo(1));
        assertThat(
                        PaymentOracles.duplicateOperations(
                                Map.of(),
                                STRIPE.confirmationsPerIntent(),
                                STRIPE.cancellationsPerIntent()))
                .isEmpty();
        Map<String, Integer> captures = new TreeMap<>();
        STRIPE.log().stream()
                .filter(e ->
                        e.call().operation() == Operation.CAPTURE
                                && e.executed()
                                && e.status() == 200)
                .forEach(e -> captures.merge(e.call().intent(), 1, Integer::sum));
        assertThat(captures).allSatisfy((intent, n) -> assertThat(n).as(intent).isEqualTo(1));
    }

    /** O-4: a run that did not deliver the protocol's faults and retries is invalid, not green. */
    private void assertRunIsValid(long seed, int runs) {
        List<Entry> faults = STRIPE.log().stream().filter(e -> e.fault() != null).toList();
        Map<Fault, Integer> delivered = new EnumMap<>(Fault.class);
        Map<Operation, Integer> perOperation = new EnumMap<>(Operation.class);
        for (Entry entry : faults) {
            delivered.merge(entry.fault(), 1, Integer::sum);
            perOperation.merge(entry.call().operation(), 1, Integer::sum);
        }
        long attempts =
                Long.parseLong(
                        String.valueOf(
                                one(
                                        "SELECT coalesce(sum(attempts),0) FROM ledger_entry WHERE organization_id=? AND kind IN ('OVERTIME','DEPOSIT_CAPTURE')",
                                        org.id())));
        long retries = attempts - 2L * RECOVERED - RETURNED;
        System.out.printf(
                "SLO7/WW-118 seed=%d faults=%d %s perOperation=%s reconcilerRuns=%d retries=%d%n",
                seed, faults.size(), delivered, perOperation, runs, retries);
        assertThat(faults).hasSizeGreaterThanOrEqualTo(100);
        assertThat(retries).isGreaterThanOrEqualTo(100);
        for (Operation operation : List.of(Operation.CREATE, Operation.CONFIRM, Operation.CAPTURE))
            assertThat(perOperation.getOrDefault(operation, 0))
                    .as("%s", operation)
                    .isGreaterThanOrEqualTo(10);
    }
}
