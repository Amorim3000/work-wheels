package pt.ua.workwheels.booking.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NearestHubsTest {
    @Test
    void filtersOutRefusedAndFullHubsThenOrdersByDistanceAndLimitsToThree() {
        UUID organization = UUID.randomUUID();
        UUID refused = UUID.randomUUID();
        var candidates = List.of(
                new NearestHubs.Hub(refused, organization, "Refused", 0, 0, 2),
                new NearestHubs.Hub(UUID.randomUUID(), organization, "Far", 0, 1, 1),
                new NearestHubs.Hub(UUID.randomUUID(), organization, "Near", 0, .001, 2),
                new NearestHubs.Hub(UUID.randomUUID(), organization, "Full", 0, .002, 0),
                new NearestHubs.Hub(UUID.randomUUID(), UUID.randomUUID(), "Other", 0, .0001, 1),
                new NearestHubs.Hub(UUID.randomUUID(), organization, "Second", 0, .003, 1),
                new NearestHubs.Hub(UUID.randomUUID(), organization, "Third", 0, .004, 1),
                new NearestHubs.Hub(UUID.randomUUID(), organization, "Fourth", 0, .005, 1));

        List<NearestHubs.Result> results = NearestHubs.closest(candidates, organization, refused, 0, 0);

        assertEquals(List.of("Near", "Second", "Third"), results.stream().map(NearestHubs.Result::name).toList());
        assertEquals(111, results.getFirst().distanceMeters());
    }
}
