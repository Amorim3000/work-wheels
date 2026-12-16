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
        var candidates =
                List.of(
                        new NearestHubs.Hub(refused, organization, "Refused", 0, 0, 2),
                        new NearestHubs.Hub(UUID.randomUUID(), organization, "Far", 0, 1, 1),
                        new NearestHubs.Hub(UUID.randomUUID(), organization, "Near", 0, .001, 2),
                        new NearestHubs.Hub(UUID.randomUUID(), organization, "Full", 0, .002, 0),
                        new NearestHubs.Hub(
                                UUID.randomUUID(), UUID.randomUUID(), "Other", 0, .0001, 1),
                        new NearestHubs.Hub(UUID.randomUUID(), organization, "Second", 0, .003, 1),
                        new NearestHubs.Hub(UUID.randomUUID(), organization, "Third", 0, .004, 1),
                        new NearestHubs.Hub(UUID.randomUUID(), organization, "Fourth", 0, .005, 1));

        List<NearestHubs.Result> results =
                NearestHubs.closest(candidates, organization, refused, 0, 0);

        assertEquals(
                List.of("Near", "Second", "Third"),
                results.stream().map(NearestHubs.Result::name).toList());
        assertEquals(111, results.getFirst().distanceMeters());
    }

    @Test
    void distanceUsesBothLatitudeAndLongitudeAtTheReferenceLatitude() {
        UUID organization = UUID.randomUUID();
        var northEast =
                new NearestHubs.Hub(
                        UUID.randomUUID(), organization, "North East", 41.001, -8.599, 1);

        List<NearestHubs.Result> results =
                NearestHubs.closest(
                        List.of(northEast), organization, UUID.randomUUID(), 41.0, -8.6);

        assertEquals(139, results.getFirst().distanceMeters());
    }

    @Test
    void distanceUsesTheHaversineComplementForLongArcs() {
        UUID organization = UUID.randomUUID();
        var far = new NearestHubs.Hub(UUID.randomUUID(), organization, "Far", 60, 90, 1);

        List<NearestHubs.Result> results =
                NearestHubs.closest(List.of(far), organization, UUID.randomUUID(), 0, 0);

        assertEquals(10_007_543, results.getFirst().distanceMeters());
    }

    @Test
    void equalDistanceAndNameUsesHubIdAsStableFinalTieBreaker() {
        UUID organization = UUID.randomUUID();
        UUID lowerId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID higherId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var lower = new NearestHubs.Hub(lowerId, organization, "Same", 1, 1, 1);
        var higher = new NearestHubs.Hub(higherId, organization, "Same", 1, 1, 1);

        List<NearestHubs.Result> results =
                NearestHubs.closest(List.of(higher, lower), organization, UUID.randomUUID(), 0, 0);

        assertEquals(
                List.of(lowerId, higherId),
                results.stream().map(NearestHubs.Result::hubId).toList());
    }
}
