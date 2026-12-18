package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.availability.AvailabilityWorld.NextStart;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** The next free start over HTTP and SQL, for the two rules that live in the queries. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class
})
class AvailabilityPostgresIT {
    private static final Bike HERE = Bike.at(Place.REQUESTED, "EB-1");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private PostgresAvailabilityWorld world(
            int quota, List<Bike> bikes, List<Slot> slots, Request request) {
        return new PostgresAvailabilityWorld(
                mvc,
                jdbc,
                tx,
                new AvailabilityScenario(Rules.DEFAULT, quota, bikes, slots, request));
    }

    @Test
    void whenQuotaIsTheCauseTheNextStartAlsoWaitsForTheTurnaround() {
        Request request = Request.at(210, 30);
        var world = world(1, List.of(HERE), List.of(Slot.confirmed(0, true, 180, 240)), request);

        var answer = world.search(request);

        assertThat(answer.reason()).isEqualTo("QUOTA_EXCEEDED");
        assertThat(answer.nextFreeStart()).isEqualTo(new NextStart(250, 280, 1));
        assertThat(world.book(Request.at(250, 30)).accepted()).isTrue();
    }

    @Test
    void aBookingMadeAtAnotherHubStillEndsTheWaitForAVehicleThatIsNowHere() {
        Request request = Request.at(60, 30);
        var world =
                world(
                        5,
                        List.of(HERE),
                        List.of(Slot.confirmed(0, false, 60, 120).from(Place.NEAR)),
                        request);

        assertThat(world.search(request).nextFreeStart()).isEqualTo(new NextStart(130, 160, 1));
    }

    @Test
    void aTripThatUsedNoTimeUsesNoQuotaButStillBlocksItsVehicle() {
        Request request = Request.at(30, 60);
        var world =
                world(
                        1,
                        List.of(HERE, Bike.at(Place.REQUESTED, "EB-2")),
                        List.of(Slot.confirmed(0, true, 60, 120)),
                        request);
        assertThat(world.search(request).reason()).isEqualTo("QUOTA_EXCEEDED");

        world.sql(
                "UPDATE booking SET quota_end = start_at WHERE vehicle_id = ?",
                world.bikes.getFirst());

        var answer = world.search(request);
        assertThat(answer.reason()).isNull();
        assertThat(answer.bikes())
                .extracting(AvailabilityOracle.Listed::name)
                .containsExactly("EB-2");
    }
}
