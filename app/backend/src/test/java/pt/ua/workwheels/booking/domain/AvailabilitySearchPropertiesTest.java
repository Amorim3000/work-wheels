package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

/** Property checks for the availability contract over the shared WW-30 domain evaluator. */
class AvailabilitySearchPropertiesTest {
    private static final UUID ORGANIZATION =
            UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HUB = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Property(tries = 1_000)
    void neverListsAVehicleWhoseTurnaroundBlockedIntervalOverlaps(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration,
            @ForAll @IntRange(min = -20_000, max = 20_000) int bookingStart,
            @ForAll @IntRange(min = 1, max = 3_600) int bookingDuration) {
        Instant start = Instant.ofEpochSecond(requestStart);
        BookingInterval request = new BookingInterval(start, start.plusSeconds(requestDuration));
        BookingInterval existing =
                new BookingInterval(
                        Instant.ofEpochSecond(bookingStart),
                        Instant.ofEpochSecond(bookingStart).plusSeconds(bookingDuration));
        Availability.VehicleFacts vehicle = vehicle(List.of(existing));
        Availability.AssignRequest command = request(request);

        boolean listed = !Availability.assign(command, List.of(vehicle)).ranked().isEmpty();
        assertThat(listed).isEqualTo(!request.overlaps(existing));
    }

    @Property(tries = 500)
    void translatingFutureRequestAndBookingsTogetherPreservesEligibility(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration,
            @ForAll @IntRange(min = -20_000, max = 20_000) int bookingStart,
            @ForAll @IntRange(min = 1, max = 3_600) int bookingDuration,
            @ForAll @IntRange(min = -20_000, max = 20_000) int shiftSeconds) {
        Instant start = Instant.ofEpochSecond(requestStart);
        Instant booked = Instant.ofEpochSecond(bookingStart);
        BookingInterval request = new BookingInterval(start, start.plusSeconds(requestDuration));
        BookingInterval existing = new BookingInterval(booked, booked.plusSeconds(bookingDuration));
        BookingInterval shiftedRequest =
                new BookingInterval(
                        request.start().plusSeconds(shiftSeconds),
                        request.end().plusSeconds(shiftSeconds));
        BookingInterval shiftedExisting =
                new BookingInterval(
                        existing.start().plusSeconds(shiftSeconds),
                        existing.end().plusSeconds(shiftSeconds));

        boolean before =
                !Availability.assign(request(request), List.of(vehicle(List.of(existing))))
                        .ranked()
                        .isEmpty();
        boolean after =
                !Availability.assign(
                                request(shiftedRequest), List.of(vehicle(List.of(shiftedExisting))))
                        .ranked()
                        .isEmpty();

        assertThat(after).isEqualTo(before);
    }

    @Property(tries = 500)
    void addingABlockingConfirmedIntervalNeverAddsAVehicle(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration,
            @ForAll @IntRange(min = -20_000, max = 20_000) int bookingStart,
            @ForAll @IntRange(min = 1, max = 3_600) int bookingDuration) {
        Instant start = Instant.ofEpochSecond(requestStart);
        BookingInterval request = new BookingInterval(start, start.plusSeconds(requestDuration));
        Instant booked = Instant.ofEpochSecond(bookingStart);
        BookingInterval added = new BookingInterval(booked, booked.plusSeconds(bookingDuration));
        var noBooking = Availability.assign(request(request), List.of(vehicle(List.of())));
        var withBooking = Availability.assign(request(request), List.of(vehicle(List.of(added))));

        assertThat(ids(noBooking)).containsAll(ids(withBooking));
    }

    @Property(tries = 500)
    void previousBookingIsFreeAtItsBlockedUntilBoundary(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = -600, max = 600) int previousEndOffset,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration) {
        Instant start = Instant.ofEpochSecond(requestStart);
        Instant previousEnd = start.plusSeconds(previousEndOffset);
        BookingInterval request = new BookingInterval(start, start.plusSeconds(requestDuration));
        BookingInterval previous = new BookingInterval(start.minusSeconds(3600), previousEnd);

        boolean listed =
                !Availability.assign(request(request), List.of(vehicle(List.of(previous))))
                        .ranked()
                        .isEmpty();

        assertThat(listed).isEqualTo(previousEndOffset <= 0);
    }

    @Property(tries = 500)
    void shrinkingDurationNeverMakesAnAvailableVehicleUnavailable(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestedDuration,
            @ForAll @IntRange(min = 1, max = 3_600) int shorterDuration,
            @ForAll @IntRange(min = -20_000, max = 20_000) int bookingStart,
            @ForAll @IntRange(min = 1, max = 3_600) int bookingDuration) {
        int longDuration = Math.max(requestedDuration, shorterDuration);
        int shortDuration = Math.min(requestedDuration, shorterDuration);
        Instant start = Instant.ofEpochSecond(requestStart);
        Instant booked = Instant.ofEpochSecond(bookingStart);
        BookingInterval existing = new BookingInterval(booked, booked.plusSeconds(bookingDuration));
        boolean longAvailable = listed(start, longDuration, existing);
        boolean shortAvailable = listed(start, shortDuration, existing);

        if (longAvailable) {
            assertThat(shortAvailable).isTrue();
        }
    }

    @Property(tries = 300)
    void addingForeignOrganizationVehiclesDoesNotChangeOwnResults(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration) {
        Instant start = Instant.ofEpochSecond(requestStart);
        BookingInterval interval = new BookingInterval(start, start.plusSeconds(requestDuration));
        var own = vehicle(List.of());
        var foreign =
                new Availability.VehicleFacts(
                        UUID.fromString("00000000-0000-0000-0000-000000000004"),
                        "WW-FOREIGN-JQWIK",
                        "ELECTRIC_BIKE",
                        "AVAILABLE",
                        true,
                        UUID.fromString("00000000-0000-0000-0000-000000000005"),
                        HUB,
                        false,
                        new Availability.BatteryFacts(90, true),
                        List.of(),
                        null);

        var ownOnly = Availability.assign(request(interval), List.of(own));
        var withForeign = Availability.assign(request(interval), List.of(own, foreign));

        assertThat(ids(withForeign)).isEqualTo(ids(ownOnly));
    }

    @Property(tries = 300)
    void candidateInsertionOrderDoesNotChangeTheRankedResult(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration) {
        Instant start = Instant.ofEpochSecond(requestStart);
        BookingInterval interval = new BookingInterval(start, start.plusSeconds(requestDuration));
        var candidates =
                new ArrayList<>(List.of(vehicleWithId(11), vehicleWithId(7), vehicleWithId(3)));
        var forward = Availability.assign(request(interval), candidates);
        java.util.Collections.reverse(candidates);
        var reversed = Availability.assign(request(interval), candidates);

        assertThat(reversed.ranked()).isEqualTo(forward.ranked());
    }

    @Property(tries = 500)
    void futureBatteryChangesNeverChangeEligibility(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration,
            @ForAll @IntRange(min = 0, max = 100) int batteryPercent,
            @ForAll boolean fresh) {
        Instant start = Instant.ofEpochSecond(requestStart);
        BookingInterval interval = new BookingInterval(start, start.plusSeconds(requestDuration));
        Availability.VehicleFacts unknown = vehicle(List.of());
        Availability.VehicleFacts reported =
                new Availability.VehicleFacts(
                        unknown.id(),
                        unknown.identifier(),
                        unknown.type(),
                        unknown.state(),
                        unknown.active(),
                        unknown.organizationId(),
                        unknown.currentHubId(),
                        unknown.relocating(),
                        new Availability.BatteryFacts(batteryPercent, fresh),
                        unknown.blockedIntervals(),
                        unknown.previousBlockedUntil());
        var withoutReading = Availability.assign(request(interval, false), List.of(unknown));
        var withReading = Availability.assign(request(interval, false), List.of(reported));

        assertThat(ids(withReading)).isEqualTo(ids(withoutReading));
    }

    @Property(tries = 500)
    void immediateStartRequiresFreshBatteryAtOrAboveTheMinimum(
            @ForAll @IntRange(min = 0, max = 100) int batteryPercent, @ForAll boolean fresh) {
        Instant start = Instant.parse("2030-01-01T12:00:00Z");
        BookingInterval interval = new BookingInterval(start, start.plusSeconds(1800));
        var facts =
                new Availability.VehicleFacts(
                        vehicle(List.of()).id(),
                        "WW-JQWIK-NOW",
                        "ELECTRIC_BIKE",
                        "AVAILABLE",
                        true,
                        ORGANIZATION,
                        HUB,
                        false,
                        new Availability.BatteryFacts(batteryPercent, fresh),
                        List.of(),
                        null);
        boolean expected = fresh && batteryPercent >= 20;

        assertThat(Availability.assign(request(interval, true), List.of(facts)).ranked().isEmpty())
                .isEqualTo(!expected);
    }

    @Property(tries = 300)
    void repeatingAReadReturnsTheSameRankedResult(
            @ForAll @IntRange(min = -20_000, max = 20_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration) {
        Instant start = Instant.ofEpochSecond(requestStart);
        BookingInterval interval = new BookingInterval(start, start.plusSeconds(requestDuration));
        var candidates = List.of(vehicleWithId(1), vehicleWithId(2), vehicleWithId(3));

        assertThat(Availability.assign(request(interval), candidates))
                .isEqualTo(Availability.assign(request(interval), candidates));
    }

    private static Availability.VehicleFacts vehicle(List<BookingInterval> blocked) {
        return new Availability.VehicleFacts(
                UUID.fromString("00000000-0000-0000-0000-000000000003"),
                "WW-JQWIK",
                "ELECTRIC_BIKE",
                "AVAILABLE",
                true,
                ORGANIZATION,
                HUB,
                false,
                null,
                blocked,
                null);
    }

    private static Availability.VehicleFacts vehicleWithId(int id) {
        return new Availability.VehicleFacts(
                UUID.nameUUIDFromBytes(
                        ("WW-JQWIK-" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "WW-JQWIK-" + id,
                "ELECTRIC_BIKE",
                "AVAILABLE",
                true,
                ORGANIZATION,
                HUB,
                false,
                new Availability.BatteryFacts(80, true),
                List.of(),
                null);
    }

    private static Availability.AssignRequest request(BookingInterval interval, boolean startsNow) {
        return new Availability.AssignRequest(
                ORGANIZATION,
                HUB,
                "ELECTRIC_BIKE",
                interval,
                interval.start(),
                startsNow,
                20,
                Availability.EligibilityMode.LIVE);
    }

    private static boolean listed(Instant start, int durationSeconds, BookingInterval existing) {
        BookingInterval interval = new BookingInterval(start, start.plusSeconds(durationSeconds));
        return !Availability.assign(request(interval), List.of(vehicle(List.of(existing))))
                .ranked()
                .isEmpty();
    }

    private static List<UUID> ids(Availability.AssignResult result) {
        return result.ranked().stream().map(VehicleSelector.Candidate::id).toList();
    }

    private static Availability.AssignRequest request(BookingInterval interval) {
        return new Availability.AssignRequest(
                ORGANIZATION,
                HUB,
                "ELECTRIC_BIKE",
                interval,
                interval.start(),
                false,
                20,
                Availability.EligibilityMode.LIVE);
    }
}
