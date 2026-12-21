package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.PersonBookingsPort;

/**
 * Regressions of the two defects of the WW-87/88 batch cancel: whose reservation, and lock order.
 */
@org.junit.jupiter.api.Tag("REQ_WW-31")
class BatchCancellationIT extends TripITSupport {
    @Autowired private PersonBookingsPort port;

    private String state(UUID v) {
        return organizations.system(() ->
                jdbc.sql("SELECT state FROM vehicle WHERE id=?")
                        .param(v)
                        .query(String.class)
                        .single());
    }

    @Test
    void batchCancelKeepsAnotherPersonsOpenReservation() {
        String colleague = employee();
        booking(colleague, vehicle);
        booking(employee, vehicle, CLOCK.instant().plusSeconds(86_400));
        organizations.system(() ->
                jdbc.sql("UPDATE vehicle SET state='RESERVED' WHERE id=?").param(vehicle).update());

        Integer cancelled = organizations.system(() -> port.cancelBookingsWithoutTrip(employee));

        assertThat(cancelled).isEqualTo(1);
        assertThat(state(vehicle)).isEqualTo("RESERVED");
    }

    @Test
    void batchCancelDoesNotDeadlockWithAscendingVehicleLocks() throws Exception {
        List<UUID> v = new ArrayList<>(List.of(vehicle, vehicleAtHub(80)));
        v.sort((a, b) -> a.toString().compareTo(b.toString()));
        UUID low = v.get(0);
        UUID high = v.get(1);
        // booking ids ascend in the opposite order of the vehicle ids
        move(booking(employee, high, CLOCK.instant().plusSeconds(86_400)), 1);
        move(booking(employee, low, CLOCK.instant().plusSeconds(172_800)), 2);

        CompletableFuture<Integer> batch = new CompletableFuture<>();
        Throwable creator = null;
        try {
            organizations.system(() -> {
                lock(low);
                new Thread(
                                () -> {
                                    try {
                                        batch.complete(
                                                organizations.system(() ->
                                                        port.cancelBookingsWithoutTrip(employee)));
                                    } catch (Throwable t) {
                                        batch.completeExceptionally(t);
                                    }
                                })
                        .start();
                awaitSomeoneWaitingForALock(); // the batch now holds `high` and waits for `low`
                lock(high);
                return 0;
            });
        } catch (Throwable t) {
            creator = t;
        }
        Throwable batchFailure = batch.handle((r, t) -> t).get(30, TimeUnit.SECONDS);
        assertThat(creator).as("creator-side lock sequence").isNull();
        assertThat(batchFailure).as("batch cancel").isNull();
    }

    private void move(UUID id, int n) {
        organizations.system(() ->
                jdbc.sql("UPDATE booking SET id=? WHERE id=?").params(new UUID(n, 0), id).update());
    }

    private void lock(UUID v) {
        jdbc.sql("SELECT id FROM vehicle WHERE id=? FOR NO KEY UPDATE")
                .param(v)
                .query(UUID.class)
                .single();
    }

    /** Polls instead of sleeping a fixed time: on a slow machine a fixed wait could end before the batch reached the lock. */
    private void awaitSomeoneWaitingForALock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (waitingForALock() == 0) {
            assertThat(System.nanoTime()).as("the batch never waited").isLessThan(deadline);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private long waitingForALock() {
        return jdbc.sql(
                        "SELECT count(*) FROM pg_stat_activity"
                                + " WHERE datname = current_database() AND wait_event_type = 'Lock'")
                .query(Long.class)
                .single();
    }
}
