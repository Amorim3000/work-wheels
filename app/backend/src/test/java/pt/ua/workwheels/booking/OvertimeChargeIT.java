package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.support.StripeStub;

/**
 * WW-118 slice 1 (US1, US2.1, FR-002): a late return records one OVERTIME operation in the end
 * transaction and the reconciler charges it once, whatever the provider does. Bookings of the
 * support class last 30 minutes and start 60 s before the test clock, so the planned end is E = now
 * + 29 min and the overdue threshold T = E + 30 min. Oracle values need the independent review of
 * T004 (D16).
 */
class OvertimeChargeIT extends TripITSupport {
    private record Trip(UUID booking, String id) {}

    /** Starts a trip of a new employee on a new bike, then moves the clock to E + {@code late}. */
    private Trip lateBy(Duration late, String subject) {
        UUID bike = vehicleAtHub(80);
        UUID booking = booking(subject, bike);
        Answer started = start(booking, subject);
        assertThat(started.status()).as(started.body()).isEqualTo(201);
        Duration toPlannedEnd = Duration.ofMinutes(29);
        CLOCK.advance(toPlannedEnd.plus(late));
        return new Trip(booking, started.read("$.id"));
    }

    private Answer endIt(Trip trip, String subject) {
        Answer ended = end(trip.id(), otherHub, subject);
        assertThat(ended.status()).as(ended.body()).isEqualTo(200);
        return ended;
    }

    private List<Map<String, Object>> overtime(Trip trip) {
        return rows(
                "SELECT amount_cents, status, idempotency_key, provider_ref FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                trip.id());
    }

    private void reconcile(int times) {
        for (int i = 0; i < times; i++) reconciler.runOnce();
    }

    @Test
    void twentySixMinutesLateIsTwoBlocksRecordedOnceAndChargedOnce() {
        Trip trip = lateBy(Duration.ofMinutes(26), employee);
        endIt(trip, employee);

        assertThat(overtime(trip))
                .singleElement()
                .satisfies(row -> {
                    assertThat(((Number) row.get("amount_cents")).longValue()).isEqualTo(400);
                    assertThat(row.get("status")).isEqualTo("PENDING");
                    assertThat(row.get("idempotency_key"))
                            .isEqualTo("trip:" + trip.id() + ":OVERTIME");
                });

        reconcile(3);
        assertThat(overtime(trip))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.get("status")).isEqualTo("SUCCEEDED");
                    assertThat(row.get("provider_ref")).isNotNull();
                });
        // The hold and the overtime charge: two intents for this trip, never a second charge.
        assertThat(STRIPE.intentsPerTrip()).containsEntry(trip.id(), 2);
    }

    @Test
    void endingWithinTheGraceRecordsNoOvertime() {
        Trip trip = lateBy(Duration.ofMinutes(10), employee);
        endIt(trip, employee);
        reconcile(2);
        assertThat(overtime(trip)).isEmpty();
        assertThat(ledger(trip.booking())).noneMatch(l -> l.startsWith("OVERTIME"));
    }

    @Test
    void ninetyMinutesLateIsCappedAtTheOverdueThreshold() {
        // US2.1: 30-minute booking, C = T = E + 30 min: 20 minutes after the grace = 2 blocks, not
        // 6.
        Trip trip = lateBy(Duration.ofMinutes(90), employee);
        endIt(trip, employee);
        assertThat(overtime(trip))
                .singleElement()
                .satisfies(row ->
                        assertThat(((Number) row.get("amount_cents")).longValue()).isEqualTo(400));
    }

    @Test
    void aLostCreateAnswerAndALostConfirmAnswerStillChargeOnce() {
        Trip first = lateBy(Duration.ofMinutes(11), employee);
        endIt(first, employee);
        STRIPE.failNext(StripeStub.Operation.CREATE, StripeStub.Fault.RESET_AFTER);
        reconcile(1);
        STRIPE.failNext(StripeStub.Operation.CONFIRM, StripeStub.Fault.ERROR_AFTER);
        reconcile(4);

        assertThat(overtime(first))
                .singleElement()
                .satisfies(row -> {
                    assertThat(((Number) row.get("amount_cents")).longValue()).isEqualTo(200);
                    assertThat(row.get("status")).isEqualTo("SUCCEEDED");
                });
        assertThat(STRIPE.intentsPerTrip()).containsEntry(first.id(), 2);
    }

    @Test
    void aDeclinedChargeIsRecordedAsFailedAndNotRetried() {
        Trip trip = lateBy(Duration.ofMinutes(30), employee);
        endIt(trip, employee);
        STRIPE.declining(true);
        reconcile(3);
        assertThat(overtime(trip))
                .singleElement()
                .satisfies(row -> assertThat(row.get("status")).isEqualTo("FAILED"));
        long confirmations = STRIPE.calls(StripeStub.Operation.CONFIRM);
        reconcile(2);
        assertThat(STRIPE.calls(StripeStub.Operation.CONFIRM)).isEqualTo(confirmations);
    }
}
