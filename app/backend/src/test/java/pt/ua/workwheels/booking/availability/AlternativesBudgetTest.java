package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Hub;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;

/**
 * RQ-21: the alternatives are limited to 150 ms and never change or fail the search. The time is
 * the registry's monotonic clock, moved by hand, so the tests do not depend on the machine.
 */
class AlternativesBudgetTest {
    private static final AvailabilityScenario NOTHING_FREE =
            new AvailabilityScenario(
                    Rules.DEFAULT,
                    5,
                    List.of(Bike.at(Place.REQUESTED, "EB-1"), Bike.at(Place.NEAR, "EB-2")),
                    List.of(Slot.confirmed(0, false, 60, 120)),
                    Request.at(60, 30));

    private final InMemoryAvailabilityWorld world = new InMemoryAvailabilityWorld(NOTHING_FREE);

    private double timed(String outcome) {
        var timer =
                world.meters
                        .find("workwheels.availability.alternatives")
                        .tag("outcome", outcome)
                        .timer();
        return timer == null ? 0 : timer.count();
    }

    @Test
    void exactlyOneHundredAndFiftyMillisecondsIsStillWithinTheBudget() {
        // Two fleet reads happen before the last check: the decision's and the next start's.
        int[] reads = {0};
        world.onFleetRead =
                () -> {
                    if (++reads[0] == 2) {
                        world.stopwatch.add(Duration.ofMillis(150));
                    }
                };
        var answer = world.search(NOTHING_FREE.request());
        assertThat(answer.nextFreeStart()).isNotNull();
        assertThat(answer.otherHubs()).containsExactly(new Hub(Place.NEAR, 1));
        assertThat(timed("ok")).isEqualTo(1);
    }

    @Test
    void afterTheBudgetTheSearchStillAnswersAndTheCutIsVisibleInTheMetric() {
        int[] reads = {0};
        world.onFleetRead =
                () -> {
                    if (++reads[0] == 2) {
                        world.stopwatch.add(Duration.ofMillis(150).plusNanos(1));
                    }
                };
        var answer = world.search(NOTHING_FREE.request());
        assertThat(answer.reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
        assertThat(answer.nextFreeStart()).isNull();
        assertThat(answer.otherHubs()).isEmpty();
        assertThat(timed("budget_spent")).isEqualTo(1);
        assertThat(timed("ok")).isZero();
    }

    @Test
    void changingTheWallClockDoesNotSpendTheBudget() {
        world.onFleetRead = () -> world.clock.advance(Duration.ofHours(1));
        assertThat(world.search(NOTHING_FREE.request()).otherHubs())
                .containsExactly(new Hub(Place.NEAR, 1));
    }

    @Test
    void aFailureOfTheAlternativesKeepsTheAnswerOfTheSearch() {
        int[] reads = {0};
        world.onFleetRead =
                () -> {
                    if (++reads[0] == 2) {
                        throw new IllegalStateException("fleet read failed");
                    }
                };
        var answer = world.search(NOTHING_FREE.request());
        assertThat(answer.reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
        assertThat(answer.nextFreeStart()).isNull();
        assertThat(answer.otherHubs()).isEmpty();
        assertThat(timed("error")).isEqualTo(1);
    }

    @Test
    void withoutRulesForTheAlternativesNothingIsSuggested() {
        var first = world.rules;
        int[] reads = {0};
        world.rules =
                organization -> ++reads[0] == 1 ? first.apply(organization) : Optional.empty();
        var answer = world.search(NOTHING_FREE.request());
        assertThat(answer.reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
        assertThat(answer.nextFreeStart()).isNull();
        assertThat(answer.otherHubs()).isEmpty();
    }
}
