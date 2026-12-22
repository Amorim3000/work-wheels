package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.statistics.Statistics;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.BookingInterval;

/**
 * Properties P1 to P10 of the WW-29 test design over generated database states. They run the real
 * search and the real booking creation; the expected values come from {@link AvailabilityOracle} or
 * from a relation between two runs, never from the production rules. The seed is fixed so that the
 * gate is reproducible; remove it to explore new states.
 */
@org.junit.jupiter.api.Tag("REQ_WW-29")
class AvailabilityPropertiesTest {
    @Provide
    Arbitrary<AvailabilityScenario> states() {
        return ScenarioArbitraries.scenarios();
    }

    @Provide
    Arbitrary<AvailabilityScenario> contendedStates() {
        return ScenarioArbitraries.contended();
    }

    @Provide
    Arbitrary<Slot> slots() {
        return ScenarioArbitraries.slots();
    }

    @Provide
    Arbitrary<AvailabilityScenario.Reading> readings() {
        return ScenarioArbitraries.readings();
    }

    private static AvailabilityWorld.SearchAnswer search(AvailabilityScenario s) {
        return new InMemoryAvailabilityWorld(s).search(s.request());
    }

    private static Set<String> names(List<Listed> bikes) {
        return bikes.stream().map(Listed::name).collect(Collectors.toSet());
    }

    /** P1. The generator must keep producing every kind of answer, or the property means little. */
    @Property(tries = 3_000, seed = "29")
    void theSearchEqualsTheOracle(@ForAll("states") AvailabilityScenario s) {
        var expected = AvailabilityOracle.search(s);

        var actual = search(s);

        assertThat(actual.bikes()).isEqualTo(expected.bikes());
        assertThat(actual.reason()).isEqualTo(expected.reason());
        assertThat(actual.otherHubs())
                .isEqualTo(expected.reason() == null ? List.of() : AvailabilityOracle.otherHubs(s));
        Statistics.label("answer")
                .collect(expected.reason() == null ? "listed" : expected.reason())
                .coverage(coverage -> {
                    coverage.check("listed").percentage(p -> p >= 25);
                    coverage.check("NO_VEHICLE_AVAILABLE").percentage(p -> p >= 20);
                    coverage.check("QUOTA_EXCEEDED").percentage(p -> p >= 15);
                });
    }

    /** P2, SC-003. */
    @Property(tries = 3_000, seed = "30")
    void aBookingIsAcceptedExactlyWhenTheSearchListsABikeAndTakesTheFirst(
            @ForAll("states") AvailabilityScenario s) {
        var world = new InMemoryAvailabilityWorld(s);
        var found = world.search(s.request());

        var booked = world.book(s.request());

        assertThat(booked.accepted()).isEqualTo(!found.bikes().isEmpty());
        if (booked.accepted()) {
            assertThat(booked.bike()).isEqualTo(found.bikes().getFirst().name());
        } else {
            assertThat("QUOTA_EXCEEDED".equals(booked.code()))
                    .isEqualTo("QUOTA_EXCEEDED".equals(found.reason()));
            assertThat(booked.nextFreeStart()).isEqualTo(found.nextFreeStart());
            assertThat(booked.otherHubs()).isEqualTo(found.otherHubs());
        }
        Statistics.label("accepted")
                .collect(booked.accepted())
                .coverage(coverage -> {
                    coverage.check(true).percentage(p -> p >= 25);
                    coverage.check(false).percentage(p -> p >= 25);
                });
    }

    /**
     * P10. For a later start the suggestion equals a minute-by-minute search. For an immediate one
     * it only has to be bookable: the candidates are ends of bookings (RQ-12), while a battery that
     * is too low now would by BR4 allow the very next minute.
     */
    @Property(tries = 4_000, seed = "31")
    void theNextFreeStartIsTheEarliestOneThatCanBeBooked(
            @ForAll("contendedStates") AvailabilityScenario s) {
        Assume.that(AvailabilityOracle.search(s).reason() != null);
        var world = new InMemoryAvailabilityWorld(s);

        var next = world.search(s.request()).nextFreeStart();

        if (!s.request().immediate()) {
            assertThat(next == null ? null : next.start())
                    .isEqualTo(AvailabilityOracle.nextFreeStart(s));
        }
        if (next != null) {
            assertThat(next.end() - next.start()).isEqualTo(s.request().duration());
            assertThat(next.bikes())
                    .isEqualTo(AvailabilityOracle.laterStart(s, next.start()).size());
            assertThat(world.book(Request.at(next.start(), s.request().duration())).accepted())
                    .isTrue();
        }
        boolean combined = next != null && needsQuotaAndBike(s, next.start());
        Statistics.label("next start")
                .collect(next == null ? "none" : combined ? "quota and bike" : "one rule")
                .coverage(coverage -> {
                    coverage.check("one rule").percentage(p -> p >= 30);
                    coverage.check("quota and bike").percentage(p -> p >= 10);
                });
    }

    /** Whether both rules refused at least one minute on the way to the suggestion. */
    private static boolean needsQuotaAndBike(AvailabilityScenario s, int suggestion) {
        boolean quota = false;
        boolean bike = false;
        for (int minute = s.request().start(); minute < suggestion; minute++) {
            if (!AvailabilityOracle.quotaAllows(s, minute, s.request().duration())) {
                quota = true;
            } else {
                bike = true;
            }
        }
        return quota && bike;
    }

    /** P3: one more booking never makes another bike available. */
    @Property(tries = 1_000, seed = "32")
    void oneMoreBookingNeverAddsABike(
            @ForAll("states") AvailabilityScenario s, @ForAll("slots") Slot extra) {
        Assume.that(extra.bike() < s.bikes().size());
        List<Slot> more = new ArrayList<>(s.slots());
        more.add(extra.withStatus("CONFIRMED"));

        assertThat(names(search(s).bikes())).containsAll(names(search(s.withSlots(more)).bikes()));
    }

    /** P3, the other way: bookings that no longer count change nothing at all. */
    @Property(tries = 1_000, seed = "33")
    void cancelledAndReleasedBookingsChangeNothing(@ForAll("states") AvailabilityScenario s) {
        List<Slot> blocking = s.slots().stream().filter(Slot::blocks).toList();
        assertThat(search(s)).isEqualTo(search(s.withSlots(blocking)));
    }

    /** P5. */
    @Property(tries = 1_000, seed = "34")
    void aShorterUseOfTheSameStartKeepsEveryBike(
            @ForAll("states") AvailabilityScenario s, @ForAll Random random) {
        Request r = s.request();
        int shorter = 1 + random.nextInt(r.duration());
        assertThat(names(search(s.with(new Request(r.now(), r.start(), shorter))).bikes()))
                .containsAll(names(search(s).bikes()));
    }

    /** P6. */
    @Property(tries = 1_000, seed = "35")
    void movingEveryTimeByTheSameAmountMovesTheAnswer(
            @ForAll("states") AvailabilityScenario s, @ForAll Random random) {
        Assume.that(!s.request().immediate());
        int shift = 1 + random.nextInt(2_000);
        var moved =
                s.withSlots(
                                s.slots().stream()
                                        .map(b ->
                                                new Slot(
                                                        b.bike(),
                                                        b.ownDepartment(),
                                                        b.status(),
                                                        b.start() + shift,
                                                        b.end() + shift,
                                                        b.turnaround(),
                                                        b.bookedFrom()))
                                        .toList())
                        .with(Request.at(s.request().start() + shift, s.request().duration()));
        var before = search(s);
        var after = search(moved);

        assertThat(after.bikes()).isEqualTo(before.bikes());
        assertThat(after.reason()).isEqualTo(before.reason());
        assertThat(after.otherHubs()).isEqualTo(before.otherHubs());
        assertThat(after.nextFreeStart() == null ? null : after.nextFreeStart().start() - shift)
                .isEqualTo(before.nextFreeStart() == null ? null : before.nextFreeStart().start());
    }

    /** P7, BR17: bikes and bookings of another organization have no influence. */
    @Property(tries = 1_000, seed = "36")
    void anotherOrganizationsDataChangesNothing(
            @ForAll("states") AvailabilityScenario s, @ForAll("slots") Slot theirs) {
        List<Bike> bikes = new ArrayList<>(s.bikes());
        bikes.add(Bike.at(Place.FOREIGN, "NV-1"));
        bikes.add(Bike.at(Place.FOREIGN, "NV-2"));
        List<Slot> slots = new ArrayList<>(s.slots());
        slots.add(
                new Slot(
                        bikes.size() - 1,
                        theirs.ownDepartment(),
                        theirs.status(),
                        theirs.start(),
                        theirs.end(),
                        theirs.turnaround(),
                        Place.FOREIGN));

        assertThat(search(s.withBikes(bikes).withSlots(slots))).isEqualTo(search(s));
    }

    /** P8. */
    @Property(tries = 1_000, seed = "37")
    void theOrderOfStoredRowsDoesNotMatter(
            @ForAll("states") AvailabilityScenario s, @ForAll Random random) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < s.bikes().size(); i++) {
            order.add(i);
        }
        Collections.shuffle(order, random);
        List<Bike> bikes = order.stream().map(s.bikes()::get).toList();
        List<Slot> slots =
                new ArrayList<>(
                        s.slots().stream()
                                .map(b ->
                                        new Slot(
                                                order.indexOf(b.bike()),
                                                b.ownDepartment(),
                                                b.status(),
                                                b.start(),
                                                b.end(),
                                                b.turnaround(),
                                                b.bookedFrom()))
                                .toList());
        Collections.shuffle(slots, random);

        assertThat(search(s.withBikes(bikes).withSlots(slots))).isEqualTo(search(s));
    }

    /** P9, BR4: for a later start a battery changes what is shown, never which bikes are listed. */
    @Property(tries = 1_000, seed = "38")
    void batteriesNeverDecideALaterStart(
            @ForAll("states") AvailabilityScenario s,
            @ForAll("readings") AvailabilityScenario.Reading reading) {
        Assume.that(!s.request().immediate());
        var recharged = s.withBikes(s.bikes().stream().map(b -> b.withReading(reading)).toList());
        assertThat(names(search(recharged).bikes())).isEqualTo(names(search(s).bikes()));
    }

    /** P11 and SLO2: a search is repeatable, writes nothing and never holds two connections. */
    @Property(tries = 1_000, seed = "39")
    void aSearchIsReadOnlyAndRepeatable(@ForAll("states") AvailabilityScenario s) {
        var world = new InMemoryAvailabilityWorld(s);
        var rows = List.copyOf(world.bookings.rows);

        assertThat(world.search(s.request())).isEqualTo(world.search(s.request()));

        assertThat(world.bookings.rows).isEqualTo(rows);
        assertThat(world.transactions.allReadOnly).isTrue();
        assertThat(world.transactions.mostOpenAtOnce).isEqualTo(1);
    }

    /**
     * The reads already leave out bookings that do not overlap, so through the search this rule is
     * a second check. Here it decides alone, with every booking of the vehicle in its hands.
     */
    @Property(tries = 2_000, seed = "29")
    void theSharedRuleAloneDecidesTheHalfOpenOverlap(
            @ForAll @IntRange(min = 0, max = 12) int bookedFrom,
            @ForAll @IntRange(min = 1, max = 12) int bookedFor,
            @ForAll @IntRange(min = 0, max = 12) int askedFrom,
            @ForAll @IntRange(min = 1, max = 12) int askedFor) {
        UUID id = new UUID(0, 1);
        var bike =
                new Availability.VehicleFacts(
                        id,
                        "EB-1",
                        "ELECTRIC_BIKE",
                        "AVAILABLE",
                        true,
                        id,
                        id,
                        false,
                        null,
                        List.of(minutes(bookedFrom, bookedFor)),
                        null);
        var asked = minutes(askedFrom, askedFor);
        var request =
                new Availability.AssignRequest(
                        id,
                        id,
                        "ELECTRIC_BIKE",
                        asked,
                        asked.start(),
                        false,
                        20,
                        Availability.EligibilityMode.LIVE);

        // Counts the minutes both occupy instead of comparing ends.
        long shared =
                IntStream.range(askedFrom, askedFrom + askedFor)
                        .filter(m -> m >= bookedFrom && m < bookedFrom + bookedFor)
                        .count();

        assertThat(Availability.firstFailure(request, bike))
                .isEqualTo(shared > 0 ? Availability.ExclusionReason.TIME_CONFLICT : null);
    }

    private static BookingInterval minutes(int from, int length) {
        Instant start = Instant.parse("2026-12-15T10:00:00Z").plusSeconds(from * 60L);
        return BookingInterval.of(start, start.plusSeconds(length * 60L));
    }
}
