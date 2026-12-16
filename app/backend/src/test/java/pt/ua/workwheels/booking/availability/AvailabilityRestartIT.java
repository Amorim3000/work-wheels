package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * C-11: the application restarts between the search and the booking. Nothing the search knew is
 * needed, and what was booked meanwhile is respected. The two steps run in two application contexts
 * over one database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class
})
class AvailabilityRestartIT {
    private static final Request TOMORROW = Request.at(1_740, 60);
    private static PostgresAvailabilityWorld world;
    private static ApplicationContext before;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ApplicationContext context;

    @Test
    @Order(1)
    @DirtiesContext
    void searchBeforeTheRestart() {
        before = context;
        world =
                new PostgresAvailabilityWorld(
                        mvc,
                        jdbc,
                        tx,
                        new AvailabilityScenario(
                                Rules.DEFAULT,
                                5,
                                List.of(
                                        Bike.at(Place.REQUESTED, "EB-1"),
                                        Bike.at(Place.REQUESTED, "EB-2")),
                                List.of(),
                                TOMORROW));
        assertThat(world.search(TOMORROW).bikes()).hasSize(2);
        world.fixtures()
                .system(() ->
                        world.insertBooking(
                                world.own.id(),
                                world.otherDepartment,
                                world.hubs.get(Place.REQUESTED),
                                world.bikes.getFirst(),
                                "ELECTRIC_BIKE",
                                Slot.confirmed(0, false, 1_740, 1_800)));
    }

    @Test
    @Order(2)
    void bookAfterTheRestart() {
        assertThat(context).isNotSameAs(before);
        world.restarted(mvc, jdbc, tx);
        assertThat(world.book(TOMORROW).bike()).isEqualTo("EB-2");
        assertThat(world.search(TOMORROW).reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
    }
}
