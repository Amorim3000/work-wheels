package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.availability.AvailabilityWorld.NextStart;

/**
 * US4.3, FR-014, BR26: the suggestion is the earliest start at which quota and a vehicle both allow
 * the same duration. Every expected minute below is worked out by hand from the bookings.
 */
@org.junit.jupiter.api.Tag("REQ_WW-29")
class NextFreeStartTest {
    private static final Bike HERE = Bike.at(Place.REQUESTED, "EB-1");
    private static final Bike ELSEWHERE = Bike.at(Place.NEAR, "EB-2");

    private static NextStart next(int quota, List<Bike> bikes, List<Slot> slots, Request request) {
        var scenario = new AvailabilityScenario(Rules.DEFAULT, quota, bikes, slots, request);
        var world = new InMemoryAvailabilityWorld(scenario);
        var found = world.search(request);
        assertThat(found.bikes()).as("the requested time must be refused").isEmpty();
        assertThat(world.book(request).nextFreeStart())
                .as("the booking refusal suggests the same start")
                .isEqualTo(found.nextFreeStart());
        return found.nextFreeStart();
    }

    @Test
    void theDepartmentsOwnBookingFreesTheQuotaBeforeTheVehicleIsTurnedAround() {
        // In use 180-240, so quota is free at 240 but the only bike is ready at 250.
        assertThat(
                        next(
                                1,
                                List.of(HERE),
                                List.of(Slot.confirmed(0, true, 180, 240)),
                                Request.at(210, 30)))
                .isEqualTo(new NextStart(250, 280, 1));
    }

    @Test
    void theVehicleIsFreeFirstAndTheQuotaLater() {
        // The bike is ready at 130, but the department uses its only place elsewhere 120-180.
        assertThat(
                        next(
                                1,
                                List.of(HERE, ELSEWHERE),
                                List.of(
                                        Slot.confirmed(0, false, 60, 120),
                                        Slot.confirmed(1, true, 120, 180)),
                                Request.at(60, 30)))
                .isEqualTo(new NextStart(180, 210, 1));
    }

    @Test
    void quotaAndVehicleCanTakeTurnsSeveralTimes() {
        // Bike busy to 130; quota 120-180; bike busy again 185-245 (ready 255); quota 250-300.
        assertThat(
                        next(
                                1,
                                List.of(HERE, ELSEWHERE),
                                List.of(
                                        Slot.confirmed(0, false, 60, 120),
                                        Slot.confirmed(1, true, 120, 180),
                                        Slot.confirmed(0, false, 185, 245),
                                        Slot.confirmed(1, true, 250, 300)),
                                Request.at(60, 30)))
                .isEqualTo(new NextStart(300, 330, 1));
    }

    @Test
    void aBookingMadeAtAnotherHubStillEndsTheWaitForAVehicleThatIsNowHere() {
        assertThat(
                        next(
                                5,
                                List.of(HERE),
                                List.of(Slot.confirmed(0, false, 60, 120).from(Place.NEAR)),
                                Request.at(60, 30)))
                .isEqualTo(new NextStart(130, 160, 1));
    }

    @Test
    void endsOfTheDepartmentsOtherBookingsAreNotTriedWhileTheVehicleIsBusy() {
        // The only bike here is ready at 190. Before that the department ends 25 uses of a bike
        // elsewhere, within its quota of two; trying those ends would use up the 20 candidates.
        List<Slot> slots = new ArrayList<>(shortUses(1, true));
        slots.add(Slot.confirmed(0, false, 60, 180));
        assertThat(next(2, List.of(HERE, ELSEWHERE), slots, Request.at(60, 30)))
                .isEqualTo(new NextStart(190, 220, 1));
    }

    @Test
    void vehiclesThatBecomeReadyAreNotTriedWhileTheQuotaIsFull() {
        // The department's only place is taken until 180; colleagues return a bike here 25 times.
        List<Slot> slots = new ArrayList<>(shortUses(1, false));
        slots.add(Slot.confirmed(0, true, 60, 180));
        Bike second = Bike.at(Place.REQUESTED, "EB-2");
        assertThat(next(1, List.of(HERE, second), slots, Request.at(60, 30)))
                .isEqualTo(new NextStart(180, 210, 1));
    }

    private static List<Slot> shortUses(int bike, boolean ownDepartment) {
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            slots.add(
                    Slot.confirmed(bike, ownDepartment, 62 + 4 * i, 64 + 4 * i).withTurnaround(0));
        }
        return slots;
    }

    @Test
    void candidatesBeyondTheFirstPageAreReadWhenTheQuotaSkipsThem() {
        // A bike returned 25 times until 160, then in use until 230. The quota is full from 92 to
        // 180, so the first twenty returns are all in the past when the bike is needed again.
        List<Slot> slots = new ArrayList<>(shortUses(0, false));
        slots.add(Slot.confirmed(0, false, 175, 230));
        slots.add(Slot.confirmed(1, true, 92, 180));
        assertThat(next(1, List.of(HERE, ELSEWHERE), slots, Request.at(60, 30)))
                .isEqualTo(new NextStart(240, 270, 1));
    }

    /** PO decision of 2026-12-16: a start that is not immediate is at least five minutes away. */
    @Test
    void nothingIsSuggestedBeforeTheFiveMinutesThatAFutureStartNeeds() {
        // The only bike is ready at 2, at 5 and at 6.
        assertThat(nextAfterNow(-8)).isEqualTo(new NextStart(5, 35, 1));
        assertThat(nextAfterNow(-5)).isEqualTo(new NextStart(5, 35, 1));
        assertThat(nextAfterNow(-4)).isEqualTo(new NextStart(6, 36, 1));
    }

    @Test
    void theFiveMinutesAreRoundedUpToAWholeMinute() {
        var scenario =
                new AvailabilityScenario(
                        Rules.DEFAULT,
                        5,
                        List.of(HERE),
                        List.of(Slot.confirmed(0, false, -60, -8)),
                        Request.now(30));
        var world = new InMemoryAvailabilityWorld(scenario);
        world.clock.advance(Duration.ofSeconds(1));
        assertThat(world.search(Request.now(30)).nextFreeStart())
                .isEqualTo(new NextStart(6, 36, 1));
    }

    private static NextStart nextAfterNow(int previousEnd) {
        return next(
                5,
                List.of(HERE),
                List.of(Slot.confirmed(0, false, -60, previousEnd)),
                Request.now(30));
    }

    @Test
    void atMostTwentyCandidatesAreTried() {
        // Gaps of 20 minutes between bookings are too short; the n-th booking is ready at 70 + 60n.
        assertThat(next(5, List.of(HERE), backToBack(20), Request.at(60, 30)))
                .as("the twentieth candidate is still tried")
                .isEqualTo(new NextStart(70 + 60 * 20, 100 + 60 * 20, 1));
        assertThat(next(5, List.of(HERE), backToBack(21), Request.at(60, 30)))
                .as("the twenty-first is not")
                .isNull();
    }

    private static List<Slot> backToBack(int count) {
        List<Slot> slots = new ArrayList<>();
        for (int n = 1; n <= count; n++) {
            slots.add(Slot.confirmed(0, false, 30 + 60 * n - 30, 60 + 60 * n));
        }
        return slots;
    }

    @Test
    void theHorizonIsIncludedAndNothingLaterIsSuggested() {
        int horizon = AvailabilityScenario.HORIZON_MINUTES;
        Request request = Request.at(horizon - 60, 30);
        assertThat(
                        next(
                                5,
                                List.of(HERE),
                                List.of(Slot.confirmed(0, false, horizon - 70, horizon - 10)),
                                request))
                .isEqualTo(new NextStart(horizon, horizon + 30, 1));
        assertThat(
                        next(
                                5,
                                List.of(HERE),
                                List.of(Slot.confirmed(0, false, horizon - 70, horizon - 9)),
                                request))
                .isNull();
    }

    @Test
    void aQuotaOfZeroHasNoNextStart() {
        assertThat(
                        next(
                                0,
                                List.of(HERE),
                                List.of(Slot.confirmed(0, true, 60, 120)),
                                Request.at(60, 30)))
                .isNull();
    }
}
