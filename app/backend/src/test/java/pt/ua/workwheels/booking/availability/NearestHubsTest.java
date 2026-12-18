package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.booking.application.AvailabilityService.OtherHub;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;

/**
 * RQ-12, as approved by the PO: at most three other hubs out of the ten nearest, nearest first and
 * then by hub id.
 */
class NearestHubsTest {
    private final InMemoryAvailabilityWorld world =
            new InMemoryAvailabilityWorld(
                    new AvailabilityScenario(
                            Rules.DEFAULT, 50, List.of(), List.of(), Request.at(60, 30)));

    private void hub(UUID id, String name, Double north, boolean withBike) {
        world.hub(
                id,
                name,
                north == null ? null : InMemoryAvailabilityWorld.LATITUDE + north,
                InMemoryAvailabilityWorld.OWN_ORGANIZATION);
        if (withBike) {
            world.add(
                    Bike.at(Place.REQUESTED, "EB " + name),
                    InMemoryAvailabilityWorld.OWN_ORGANIZATION,
                    id,
                    false);
        }
    }

    private List<String> suggested() {
        return others().stream().map(OtherHub::name).toList();
    }

    private List<OtherHub> others() {
        return world.search(
                        world.hubIds.get(Place.REQUESTED).toString(),
                        "ELECTRIC_BIKE",
                        InMemoryAvailabilityWorld.at(60).toString(),
                        "30")
                .alternatives()
                .otherHubs();
    }

    @Test
    void hubsAtTheSameDistanceAreOrderedByIdAndNotByName() {
        hub(UUID.fromString("f0000000-0000-4000-8000-000000000000"), "A", 0.001, true);
        hub(UUID.fromString("10000000-0000-4000-8000-000000000000"), "C", 0.001, true);
        hub(UUID.fromString("70000000-0000-4000-8000-000000000000"), "B", 0.001, true);
        assertThat(suggested()).containsExactly("C", "B", "A");
    }

    @Test
    void theNearestThreeWithAVehicleAreReturned() {
        hub(UUID.randomUUID(), "fourth", 0.005, true);
        hub(UUID.randomUUID(), "second", -0.003, true);
        hub(UUID.randomUUID(), "empty", 0.001, false);
        hub(UUID.randomUUID(), "third", 0.004, true);
        hub(UUID.randomUUID(), "first", 0.002, true);
        assertThat(suggested()).containsExactly("first", "second", "third");
    }

    @Test
    void theTenthNearestHubIsExaminedAndTheEleventhIsNot() {
        for (int i = 1; i <= 9; i++) {
            hub(UUID.randomUUID(), "empty " + i, i / 10_000.0, false);
        }
        hub(UUID.randomUUID(), "tenth", 0.0010, true);
        hub(UUID.randomUUID(), "eleventh", 0.0011, true);
        assertThat(suggested()).containsExactly("tenth");
    }

    @Test
    void aHubWithoutCoordinatesComesLast() {
        hub(UUID.randomUUID(), "unknown place", null, true);
        hub(UUID.randomUUID(), "known place", 0.02, true);
        assertThat(suggested()).containsExactly("known place", "unknown place");
    }

    /**
     * Expected metres from the angle between the two position vectors on a sphere of 6,371 km, a
     * different formula from the one in production.
     */
    @ParameterizedTest
    @CsvSource({
        "Porto, 41.1496, -8.6110, 57870",
        "Coimbra, 40.2033, -8.4103, 51604",
        "Lisbon, 38.7223, -9.1393, 216219"
    })
    void theDistanceIsMeasuredOverTheSurfaceInBothDirections(
            String city, double latitude, double longitude, int metres) {
        UUID id = UUID.randomUUID();
        world.hub(id, city, latitude, longitude, InMemoryAvailabilityWorld.OWN_ORGANIZATION);
        world.add(
                Bike.at(Place.REQUESTED, "EB"),
                InMemoryAvailabilityWorld.OWN_ORGANIZATION,
                id,
                false);
        assertThat(others()).singleElement().extracting(OtherHub::distanceMeters).isEqualTo(metres);
    }
}
