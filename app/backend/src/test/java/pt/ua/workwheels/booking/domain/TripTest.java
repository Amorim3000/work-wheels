package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TripTest {
    private static final Instant REQUESTED = Instant.parse("2026-12-16T10:00:00Z");
    private final Trip starting =
            Trip.starting(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    "employee-1",
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    REQUESTED);

    @Test
    void activationRequiresConfirmedDepositAndKeepsPlannedEnd() {
        assertThatThrownBy(() ->
                        starting.activate(
                                REQUESTED, REQUESTED.plusSeconds(3600), UUID.randomUUID(), false))
                .isInstanceOf(IllegalStateException.class);
        var active =
                starting.activate(
                        REQUESTED.plusSeconds(30),
                        REQUESTED.plusSeconds(3600),
                        UUID.randomUUID(),
                        true);
        assertThat(active.status()).isEqualTo(TripStatus.IN_PROGRESS);
        assertThat(active.actualStart()).isEqualTo(REQUESTED.plusSeconds(30));
        assertThat(active.plannedEnd()).isEqualTo(REQUESTED.plusSeconds(3600));
        assertThat(active.version()).isEqualTo(starting.version() + 1);
        assertThat(active.isProductTrip()).isTrue();
    }

    @Test
    void endRecordsActualHubAndOverdueOrigin() {
        var active =
                starting.activate(REQUESTED, REQUESTED.plusSeconds(3600), UUID.randomUUID(), true);
        var overdue =
                new Trip(
                        active.id(),
                        active.organizationId(),
                        active.bookingId(),
                        active.subject(),
                        active.departmentId(),
                        active.vehicleId(),
                        active.vehicleSwapped(),
                        TripStatus.OVERDUE,
                        active.startRequestedAt(),
                        active.actualStart(),
                        active.plannedEnd(),
                        active.startHubId(),
                        null,
                        null,
                        null,
                        false,
                        false,
                        null,
                        active.version());
        var ended = overdue.endAt(REQUESTED.plusSeconds(4000), UUID.randomUUID());
        assertThat(ended.status()).isEqualTo(TripStatus.COMPLETED);
        assertThat(ended.wasOverdue()).isTrue();
        assertThat(ended.actualEnd()).isEqualTo(REQUESTED.plusSeconds(4000));
        assertThat(ended.version()).isEqualTo(overdue.version() + 1);
        assertThat(ended.isActive()).isFalse();
        assertThatThrownBy(() -> overdue.endAt(REQUESTED.minusSeconds(1), UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fullHubExtensionIsOnlyRecordedOnceAndStartFailureIsTerminal() {
        var active =
                starting.activate(REQUESTED, REQUESTED.plusSeconds(3600), UUID.randomUUID(), true);
        var extended = active.extendAtFullHub(REQUESTED.plusSeconds(3000));
        assertThat(extended.version()).isEqualTo(active.version() + 1);
        assertThat(extended.fullHubExtensionAt()).isEqualTo(REQUESTED.plusSeconds(3000));
        assertThat(extended.wasOverdue()).isFalse();
        assertThat(extended.extendAtFullHub(REQUESTED.plusSeconds(3100))).isSameAs(extended);
        assertThatThrownBy(() -> starting.failStart("PAYMENT_REFUSED").extendAtFullHub(REQUESTED))
                .isInstanceOf(IllegalStateException.class);
        var failed = starting.failStart("PAYMENT_REFUSED");
        assertThat(failed.isProductTrip()).isFalse();
        assertThatThrownBy(() ->
                        failed.activate(
                                REQUESTED, REQUESTED.plusSeconds(3600), UUID.randomUUID(), true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void overdueAndRecoveryTransitionsAreIdempotentAndKeepProductVisibility() {
        var active =
                starting.activate(REQUESTED, REQUESTED.plusSeconds(3600), UUID.randomUUID(), true);
        var overdue = active.markOverdue();
        assertThat(overdue.status()).isEqualTo(TripStatus.OVERDUE);
        assertThat(overdue.version()).isEqualTo(active.version() + 1);
        assertThat(overdue.markOverdue()).isSameAs(overdue);
        var recovered = overdue.closeAfterRecovery(REQUESTED.plusSeconds(9000));
        assertThat(recovered.status()).isEqualTo(TripStatus.RECOVERED);
        assertThat(recovered.actualEnd()).isEqualTo(REQUESTED.plusSeconds(9000));
        assertThat(recovered.version()).isEqualTo(overdue.version() + 1);
        assertThat(recovered.isProductTrip()).isTrue();
        assertThat(recovered.closeAfterRecovery(REQUESTED.plusSeconds(9999))).isSameAs(recovered);
    }

    @Test
    void startingAttemptCanRecordAnEquivalentVehicleBeforeTheHoldExists() {
        UUID replacement = UUID.randomUUID();
        assertThat(starting.replaceVehicleBeforeActivation(starting.vehicleId()))
                .isSameAs(starting);
        Trip swapped = starting.replaceVehicleBeforeActivation(replacement);
        assertThat(swapped.vehicleId()).isEqualTo(replacement);
        assertThat(swapped.vehicleSwapped()).isTrue();
        assertThat(swapped.status()).isEqualTo(TripStatus.STARTING);
        assertThat(swapped.version()).isEqualTo(starting.version() + 1);
        var active =
                swapped.activate(REQUESTED, REQUESTED.plusSeconds(3600), UUID.randomUUID(), true);
        assertThat(active.vehicleSwapped()).isTrue();
        var ended = active.endAt(REQUESTED.plusSeconds(1800), UUID.randomUUID());
        assertThat(ended.vehicleSwapped()).isTrue();
        assertThat(ended.wasOverdue()).isFalse();
        assertThat(ended.version()).isEqualTo(active.version() + 1);
    }
}
