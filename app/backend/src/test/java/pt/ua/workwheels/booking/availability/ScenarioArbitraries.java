package pt.ua.workwheels.booking.availability;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Tuple;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Reading;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;

/**
 * Random database states. The weights favour states in which the requested bike is bookable except
 * for one or two conditions, and all times sit within one minute of a ten-minute grid, so that
 * touching and off-by-one intervals are common instead of rare.
 */
final class ScenarioArbitraries {
    private static final int MAX_BIKES = 4;

    private ScenarioArbitraries() {}

    static Arbitrary<AvailabilityScenario> scenarios() {
        return Combinators.combine(
                        rules(),
                        Arbitraries.frequency(
                                Tuple.of(1, 0), Tuple.of(6, 1), Tuple.of(5, 2), Tuple.of(8, 9)),
                        bikes().list().ofMinSize(1).ofMaxSize(MAX_BIKES),
                        slots().list().ofMaxSize(7),
                        requests())
                .as(ScenarioArbitraries::build);
    }

    /** States with a sound bike, some quota and several bookings: a later start usually exists. */
    static Arbitrary<AvailabilityScenario> contended() {
        return Combinators.combine(
                        rules(),
                        Arbitraries.of(1, 1, 2),
                        bikes().list().ofMinSize(1).ofMaxSize(MAX_BIKES - 1),
                        slots().list().ofMinSize(3).ofMaxSize(9),
                        requests())
                .as((rules, quota, others, slots, request) -> {
                    List<Bike> bikes = new ArrayList<>();
                    bikes.add(Bike.at(Place.REQUESTED, "?"));
                    bikes.addAll(others);
                    return build(rules, quota, bikes, slots, request);
                });
    }

    private static AvailabilityScenario build(
            Rules rules, int quota, List<Bike> drawn, List<Slot> slots, Request request) {
        List<Bike> bikes = new ArrayList<>();
        for (Bike bike : drawn) {
            bikes.add(
                    new Bike(
                            "EB-" + (bikes.size() + 1),
                            bike.place(),
                            bike.type(),
                            bike.state(),
                            bike.active(),
                            bike.reading()));
        }
        // A stored booking never overlaps another one of the same bike (the database refuses it).
        List<Slot> stored = new ArrayList<>();
        for (Slot slot : slots) {
            if (slot.bike() < bikes.size()
                    && bikes.get(slot.bike()).place() != Place.UNALLOCATED
                    && (!slot.blocks()
                            || stored.stream().noneMatch(other -> collide(slot, other)))) {
                stored.add(slot);
            }
        }
        return new AvailabilityScenario(rules, quota, bikes, stored, request);
    }

    private static boolean collide(Slot a, Slot b) {
        return b.blocks()
                && a.bike() == b.bike()
                && a.start() < b.blockedUntil()
                && b.start() < a.blockedUntil();
    }

    private static Arbitrary<Rules> rules() {
        return Combinators.combine(
                        Arbitraries.of(0, 20, 20, 20, 80), Arbitraries.of(0, 10, 10, 10, 15, 30))
                .as((battery, turnaround) -> new Rules(120, battery, turnaround));
    }

    static Arbitrary<Bike> bikes() {
        return Combinators.combine(
                        Arbitraries.frequency(
                                Tuple.of(12, Place.REQUESTED),
                                Tuple.of(3, Place.NEAR),
                                Tuple.of(3, Place.FAR),
                                Tuple.of(1, Place.TRANSIT),
                                Tuple.of(2, Place.FOREIGN),
                                Tuple.of(1, Place.UNALLOCATED)),
                        Arbitraries.frequency(
                                Tuple.of(12, "ELECTRIC_BIKE"), Tuple.of(1, "CARGO_BIKE")),
                        Arbitraries.frequency(
                                Tuple.of(12, "AVAILABLE"),
                                Tuple.of(4, "RESERVED"),
                                Tuple.of(1, "IN_USE"),
                                Tuple.of(1, "MAINTENANCE"),
                                Tuple.of(1, "RETIRED")),
                        Arbitraries.frequency(Tuple.of(12, true), Tuple.of(1, false)),
                        readings())
                .as((place, type, state, active, reading) ->
                        new Bike("?", place, type, state, active, reading));
    }

    static Arbitrary<Reading> readings() {
        return Combinators.combine(
                        Arbitraries.of(0, 19, 20, 21, 79, 80, 100),
                        Arbitraries.of(0, 10, 49, 50, 51, 600),
                        Arbitraries.of(0, 10, 49, 50, 51, 600))
                .as(Reading::new)
                .injectNull(0.1);
    }

    private static Arbitrary<Integer> minutes(int from, int to) {
        return Combinators.combine(
                        Arbitraries.integers().between(from / 10, to / 10),
                        Arbitraries.frequency(Tuple.of(5, 0), Tuple.of(1, -1), Tuple.of(1, 1)))
                .as((ten, shift) -> ten * 10 + shift);
    }

    static Arbitrary<Slot> slots() {
        return Combinators.combine(
                        Arbitraries.integers().between(0, MAX_BIKES - 1),
                        Arbitraries.of(true, false),
                        Arbitraries.frequency(
                                Tuple.of(8, "CONFIRMED"),
                                Tuple.of(3, "STARTED"),
                                Tuple.of(1, "CANCELLED"),
                                Tuple.of(1, "RELEASED")),
                        minutes(-60, 300),
                        minutes(10, 120),
                        Arbitraries.of(0, 10, 10, 10, 15, 30),
                        Arbitraries.frequency(
                                Tuple.of(5, Place.REQUESTED), Tuple.of(1, Place.NEAR)))
                .as((bike, own, status, start, length, turnaround, from) ->
                        new Slot(bike, own, status, start, start + length, turnaround, from));
    }

    static Arbitrary<Request> requests() {
        return Arbitraries.frequencyOf(
                Tuple.of(1, minutes(10, 110).map(Request::now)),
                // Immediate although written as an instant, and the earliest start that is not.
                Tuple.of(
                        1,
                        Combinators.combine(Arbitraries.of(0, 5), minutes(10, 110))
                                .as(Request::at)),
                Tuple.of(
                        4,
                        Combinators.combine(minutes(10, 240), minutes(10, 110)).as(Request::at)));
    }
}
