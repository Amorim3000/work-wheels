package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import pt.ua.workwheels.booking.application.OverdueJob;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;

/**
 * Review of 20 Dec (#181): the user returns an overdue vehicle while the job is opening its
 * recovery ticket. The return must never leave an unresolved blocking ticket behind.
 */
class OverdueTicketRaceIT extends TripITSupport {
    @Autowired OverdueJob job;
    @MockitoSpyBean MaintenanceApi maintenance;

    @Test
    void aReturnRacingTheRecoveryTicketLeavesNoBlockingTicket() throws Exception {
        STRIPE.delay(0);
        String subject = employee();
        UUID bookedVehicle = vehicleAtHub(80);
        Answer started = start(booking(subject, bookedVehicle), subject);
        assertThat(started.status()).as(started.body()).isEqualTo(201);
        String trip = started.read("$.id");
        CLOCK.advance(Duration.ofMinutes(29 + 40));

        // Just before the ticket opens, the user returns the vehicle from another thread. With the
        // trip locked by the job the return waits; without the lock it completes first.
        AtomicReference<CompletableFuture<Answer>> returned = new AtomicReference<>();
        doAnswer(
                        invocation -> {
                            CompletableFuture<Answer> back =
                                    CompletableFuture.supplyAsync(
                                            () -> end(trip, otherHub, subject));
                            returned.set(back);
                            try {
                                back.get(3, TimeUnit.SECONDS);
                            } catch (TimeoutException waitsForTheJob) {
                                // expected with the lock: the return goes on after this transaction
                            }
                            return invocation.callRealMethod();
                        })
                .when(maintenance)
                .openRecoveryTicket(any(), any());

        job.runOnce();
        assertThat(returned.get()).as("the job tried to open the ticket").isNotNull();
        Answer back = returned.get().get(30, TimeUnit.SECONDS);
        assertThat(back.status()).as(back.body()).isEqualTo(200);

        assertThat(one("SELECT status FROM trip WHERE id=?::uuid", trip)).isEqualTo("COMPLETED");
        assertThat(
                        one(
                                "SELECT count(*)::text FROM maintenance_ticket WHERE trip_id=?::uuid AND kind='RECOVERY' AND status<>'RESOLVED'",
                                trip))
                .as("no unresolved recovery ticket after the return")
                .isEqualTo("0");
    }
}
