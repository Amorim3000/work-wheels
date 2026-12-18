package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookingTest {
    private static final Instant START = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant END = Instant.parse("2026-12-20T11:00:00Z");

    @Test
    void cancelConfirmedBookingSnapshotsReasonTimeAndVersion() {
        Booking booking = booking(BookingStatus.CONFIRMED, null, null, 3);
        Instant now = Instant.parse("2026-12-15T12:00:00Z");

        Booking cancelled = booking.cancel(now, CancelReason.PERSON_UNAVAILABLE);

        assertThat(cancelled.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo(CancelReason.PERSON_UNAVAILABLE);
        assertThat(cancelled.statusChangedAt()).isEqualTo(now);
        assertThat(cancelled.version()).isEqualTo(4);
        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void cancelRejectsTerminalBookingAndNullInputs() {
        Booking cancelled = booking(BookingStatus.CANCELLED, CancelReason.USER, START, 1);

        assertThatThrownBy(() -> cancelled.cancel(END, CancelReason.USER))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() ->
                        booking(BookingStatus.CONFIRMED, null, null, 0)
                                .cancel(null, CancelReason.USER))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () -> booking(BookingStatus.CONFIRMED, null, null, 0).cancel(START, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void swapConfirmedBookingKeepsItsStatusAndOtherSnapshots() {
        Booking booking = booking(BookingStatus.CONFIRMED, null, null, 7);
        UUID replacementId = UUID.randomUUID();

        Booking swapped = booking.swapVehicle(replacementId, "WW-NEW-1", "ELECTRIC_BIKE");

        assertThat(swapped.vehicleId()).isEqualTo(replacementId);
        assertThat(swapped.vehicleIdentifier()).isEqualTo("WW-NEW-1");
        assertThat(swapped.vehicleType()).isEqualTo("ELECTRIC_BIKE");
        assertThat(swapped.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(swapped.statusChangedAt()).isNull();
        assertThat(swapped.version()).isEqualTo(8);
        assertThat(swapped.startAt()).isEqualTo(START);
    }

    @Test
    void swapRejectsNonConfirmedBookingAndInvalidVehicle() {
        Booking started = booking(BookingStatus.STARTED, null, START, 0);

        assertThatThrownBy(() -> started.swapVehicle(UUID.randomUUID(), "WW-NEW-1", "CARGO_BIKE"))
                .isInstanceOf(IllegalStateException.class);
        Booking confirmed = booking(BookingStatus.CONFIRMED, null, null, 0);
        assertThatThrownBy(() -> confirmed.swapVehicle(null, "WW-NEW-1", "CARGO_BIKE"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> confirmed.swapVehicle(UUID.randomUUID(), " ", "CARGO_BIKE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> confirmed.swapVehicle(UUID.randomUUID(), "WW-NEW-1", "CARGO_BIKE"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Booking booking(
            BookingStatus status, CancelReason reason, Instant changedAt, long version) {
        return new Booking(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "subject",
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                "WW-OLD-1",
                "ELECTRIC_BIKE",
                status,
                reason,
                START,
                END,
                END,
                END,
                END,
                1,
                120,
                20,
                15,
                0,
                "EUR",
                null,
                null,
                START,
                changedAt,
                version);
    }
}
