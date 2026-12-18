package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;

/**
 * SLO2: a request that needs a second database connection while it holds the first one exhausts the
 * pool as soon as enough of them run together. One open transaction is one connection.
 */
class SearchConnectionUseTest {
    private static final AvailabilityScenario NOTHING_FREE =
            new AvailabilityScenario(
                    Rules.DEFAULT,
                    5,
                    List.of(Bike.at(Place.REQUESTED, "EB-1"), Bike.at(Place.NEAR, "EB-2")),
                    List.of(Slot.confirmed(0, false, 60, 120)),
                    Request.at(60, 30));

    @Test
    void anEmptySearchNeverHoldsTwoConnections() {
        var world = new InMemoryAvailabilityWorld(NOTHING_FREE);

        var answer = world.search(NOTHING_FREE.request());

        assertThat(answer.reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
        assertThat(answer.nextFreeStart()).isNotNull();
        assertThat(answer.otherHubs()).hasSize(1);
        assertThat(world.transactions.mostOpenAtOnce).isEqualTo(1);
        assertThat(world.transactions.allReadOnly).isTrue();
    }

    @Test
    void aRefusedBookingNeverHoldsTwoConnections() {
        var world = new InMemoryAvailabilityWorld(NOTHING_FREE);

        var answer = world.book(NOTHING_FREE.request());

        assertThat(answer.accepted()).isFalse();
        assertThat(answer.nextFreeStart()).isNotNull();
        assertThat(world.transactions.mostOpenAtOnce).isEqualTo(1);
    }
}
