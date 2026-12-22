package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** WW-31: the syntax of a change and the reschedule transition. */
@org.junit.jupiter.api.Tag("REQ_WW-31")
class BookingChangeDomainTest {
    private static final Instant NOW = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant START = NOW.plus(Duration.ofHours(5));

    @Test
    void parsesEachFieldOnItsOwn() {
        assertThat(BookingRequestPolicy.parseChange("2026-12-14T16:00:00+02:00", null, NOW))
                .isEqualTo(new BookingRequestPolicy.Change(START, null));
        assertThat(BookingRequestPolicy.parseChange(null, new BigDecimal("90.0"), NOW))
                .isEqualTo(new BookingRequestPolicy.Change(null, Duration.ofMinutes(90)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"now", "2026-12-14T09:00:00Z", "2027-01-13T09:00:01Z", "2026-12-15T14:00"})
    void refusesAStartThatIsNotAFutureInstantInsideTheHorizon(String start) {
        assertThatThrownBy(() -> BookingRequestPolicy.parseChange(start, null, NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "3000000000"})
    void refusesADurationThatIsNotAPositiveWholeNumber(String minutes) {
        assertThatThrownBy(
                        () -> BookingRequestPolicy.parseChange(null, new BigDecimal(minutes), NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class);
    }

    @Test
    void rescheduleKeepsIdentityAndCountsOneVersion() {
        Booking before = confirmed();
        UUID vehicle = UUID.randomUUID();
        BookingInterval usage = new BookingInterval(START, START.plus(Duration.ofMinutes(30)));

        Booking after =
                before.reschedule(
                        vehicle,
                        "BIKE-2",
                        usage,
                        usage.end().plusSeconds(600),
                        START.plusSeconds(900),
                        new Booking.Terms(7, 60, 25, 15, 100, "EUR"));

        assertThat(after)
                .usingRecursiveComparison()
                .comparingOnlyFields(
                        "id",
                        "subject",
                        "departmentId",
                        "hubId",
                        "vehicleType",
                        "status",
                        "createdAt")
                .isEqualTo(before);
        assertThat(after.vehicleId()).isEqualTo(vehicle);
        assertThat(after.quotaEnd()).isEqualTo(usage.end());
        assertThat(after.rulesVersion()).isEqualTo(7);
        assertThat(after.version()).isEqualTo(before.version() + 1);
        assertThatThrownBy(() ->
                        after.cancel(NOW, CancelReason.USER)
                                .reschedule(
                                        vehicle,
                                        "BIKE-2",
                                        usage,
                                        usage.end(),
                                        START,
                                        new Booking.Terms(7, 60, 25, 15, 100, "EUR")))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Booking confirmed() {
        Instant end = START.plus(Duration.ofHours(1));
        return new Booking(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "s",
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                "BIKE-1",
                "ELECTRIC_BIKE",
                BookingStatus.CONFIRMED,
                null,
                START,
                end,
                end,
                end,
                START.plusSeconds(900),
                0,
                120,
                20,
                15,
                2500,
                "EUR",
                null,
                null,
                NOW,
                null,
                0);
    }
}
