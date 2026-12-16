package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.PictScenarios.Row;

/** The checks shared by the in-memory and the PostgreSQL runs (contract section 6, SC-003). */
final class Agreement {
    private Agreement() {}

    /**
     * The search equals the oracle in every visible part, and the booking of the same request gives
     * the answer the search announced.
     */
    static AvailabilityWorld.SearchAnswer check(AvailabilityWorld world, AvailabilityScenario s) {
        var expected = AvailabilityOracle.search(s);

        var found = world.search(s.request());

        assertThat(found.bikes()).as("listed, in order").isEqualTo(expected.bikes());
        assertThat(found.reason()).as("reason").isEqualTo(expected.reason());
        if (expected.reason() == null) {
            assertThat(found.nextFreeStart()).isNull();
            assertThat(found.otherHubs()).isEmpty();
        } else {
            assertThat(found.otherHubs())
                    .as("other hubs")
                    .isEqualTo(AvailabilityOracle.otherHubs(s));
            if (!s.request().immediate()) {
                Integer next = AvailabilityOracle.nextFreeStart(s);
                assertThat(found.nextFreeStart())
                        .as("next free start")
                        .isEqualTo(
                                next == null
                                        ? null
                                        : new AvailabilityWorld.NextStart(
                                                next,
                                                next + s.request().duration(),
                                                AvailabilityOracle.laterStart(s, next).size()));
            }
        }

        var booked = world.book(s.request());

        assertThat(booked.accepted()).as("accepted").isEqualTo(expected.reason() == null);
        if (booked.accepted()) {
            assertThat(booked.bike()).isEqualTo(expected.bikes().getFirst().name());
        } else {
            assertThat("QUOTA_EXCEEDED".equals(booked.code()))
                    .as("refused as %s", booked.code())
                    .isEqualTo("QUOTA_EXCEEDED".equals(expected.reason()));
            assertThat(booked.nextFreeStart()).isEqualTo(found.nextFreeStart());
            assertThat(booked.otherHubs()).isEqualTo(found.otherHubs());
        }
        return found;
    }

    /** What the model itself promises for a row, independent of the oracle as well. */
    static void checkValid(AvailabilityWorld world, Row row) {
        var found = check(world, PictScenarios.scenario(row));
        assertThat(found.bikes()).extracting(Listed::name).contains("EB-1");
    }

    static void checkSingleFault(AvailabilityWorld world, Row row) {
        var found = check(world, PictScenarios.scenario(row));
        if (row.quotaFault()) {
            assertThat(found.reason()).isEqualTo("QUOTA_EXCEEDED");
        } else if (row.healthyHere()) {
            assertThat(found.bikes()).containsExactly(new Listed("EB-2", 100));
        } else {
            assertThat(found.reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
            assertThat(found.bikes()).isEqualTo(List.of());
        }
    }
}
