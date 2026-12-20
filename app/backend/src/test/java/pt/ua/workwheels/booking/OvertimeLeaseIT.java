package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;

/**
 * WW-118 review of 20 Dec (#181): an attempt that loses its lease while the provider creates the
 * overtime intent must not confirm it. Another attempt owns the row; the next one replays the same
 * idempotency key and charges once.
 */
class OvertimeLeaseIT extends TripITSupport {

    @Test
    void anAttemptThatLostItsLeaseDoesNotConfirmTheOvertime() throws Exception {
        STRIPE.delay(0);
        String subject = employee();
        Answer started = start(booking(subject, vehicleAtHub(80)), subject);
        assertThat(started.status()).as(started.body()).isEqualTo(201);
        String trip = started.read("$.id");
        CLOCK.advance(Duration.ofMinutes(29 + 26));
        assertThat(end(trip, otherHub, subject).status()).isEqualTo(200);

        long creates = STRIPE.calls(Operation.CREATE); // the deposit hold was one
        long confirms = STRIPE.calls(Operation.CONFIRM);
        STRIPE.holdNext(Operation.CREATE, Fault.HOLD_AFTER);
        CompletableFuture<Void> attempt = CompletableFuture.runAsync(reconciler::runOnce);
        // The held call is logged only when it answers; wait until it runs at the provider.
        for (int i = 0; i < 500 && !STRIPE.isBusy(); i++) Thread.sleep(10);
        assertThat(STRIPE.isBusy()).as("the overtime create reached the provider").isTrue();

        // The lease expires while the answer is held, and another attempt claims the row.
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_owner=gen_random_uuid(), lease_until=now() + interval '1 hour' WHERE trip_id=?::uuid AND kind='OVERTIME'")
                        .param(trip)
                        .update());
        STRIPE.releaseHeld();
        attempt.get(20, TimeUnit.SECONDS);
        assertThat(STRIPE.calls(Operation.CREATE)).isEqualTo(creates + 1);

        assertThat(STRIPE.calls(Operation.CONFIRM))
                .as("no confirm without the lease")
                .isEqualTo(confirms);
        assertThat(
                        one(
                                "SELECT status || ':' || coalesce(provider_ref, 'none') FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                                trip))
                .isEqualTo("PENDING:none");

        // The other attempt goes away; the next run replays the key and charges exactly once.
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_owner=NULL, lease_until=NULL WHERE trip_id=?::uuid AND kind='OVERTIME'")
                        .param(trip)
                        .update());
        reconciler.runOnce();
        assertThat(
                        one(
                                "SELECT status FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                                trip))
                .isEqualTo("SUCCEEDED");
        assertThat(STRIPE.chargesPerTrip().get(trip)).isEqualTo(1);
    }
}
