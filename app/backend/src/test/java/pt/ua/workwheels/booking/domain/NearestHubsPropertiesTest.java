package pt.ua.workwheels.booking.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

class NearestHubsPropertiesTest {
    @Property(tries = 250)
    void resultsAreSameOrganizationNonRefusedFreeAndAtMostThree(
            @ForAll @Size(max = 40) List<Integer> values) {
        UUID organization = UUID.randomUUID();
        UUID otherOrganization = UUID.randomUUID();
        UUID refused = UUID.randomUUID();
        List<NearestHubs.Hub> hubs = new ArrayList<>();
        hubs.add(new NearestHubs.Hub(refused, organization, "refused", 0, 0, 10));
        for (int i = 0; i + 3 < values.size(); i += 4) {
            int a = values.get(i),
                    b = values.get(i + 1),
                    c = values.get(i + 2),
                    d = values.get(i + 3);
            UUID id = new UUID(Integer.toUnsignedLong(a), Integer.toUnsignedLong(b));
            hubs.add(
                    new NearestHubs.Hub(
                            id,
                            (c & 1) == 0 ? organization : otherOrganization,
                            "hub-" + c,
                            Math.floorMod(c, 80),
                            Math.floorMod(d, 170),
                            Math.floorMod(d, 5)));
        }

        List<NearestHubs.Result> result = NearestHubs.closest(hubs, organization, refused, 0, 0);

        assertTrue(result.size() <= 3);
        assertFalse(result.stream().anyMatch(h -> h.hubId().equals(refused)));
        assertTrue(
                result.stream()
                        .allMatch(h ->
                                hubs.stream()
                                        .anyMatch(candidate ->
                                                candidate.id().equals(h.hubId())
                                                        && candidate
                                                                .organizationId()
                                                                .equals(organization)
                                                        && candidate.freePlaces() > 0)));
        assertEquals(
                result.stream()
                        .sorted(
                                Comparator.comparingLong(NearestHubs.Result::distanceMeters)
                                        .thenComparing(NearestHubs.Result::name)
                                        .thenComparing(h -> h.hubId().toString()))
                        .toList(),
                result);
    }
}
