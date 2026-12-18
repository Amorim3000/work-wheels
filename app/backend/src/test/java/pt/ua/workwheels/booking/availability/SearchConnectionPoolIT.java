package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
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
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * SLO2: more concurrent searches than pooled connections. With a pool of one connection the outcome
 * does not depend on thread timing: a search that needs a second connection while it holds the
 * first can never get it, so it times out or silently loses its alternatives.
 */
@SpringBootTest(
        properties = {
            "spring.datasource.hikari.maximum-pool-size=1",
            "spring.datasource.hikari.minimum-idle=1",
            "spring.datasource.hikari.connection-timeout=20000"
        })
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class
})
class SearchConnectionPoolIT {
    private static final int USERS = 12;
    private static final Request TAKEN = Request.at(60, 30);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired HikariDataSource pool;
    private PostgresAvailabilityWorld world;

    @BeforeEach
    void setUp() {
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
                                        Bike.at(Place.NEAR, "EB-2")),
                                List.of(Slot.confirmed(0, false, 60, 120)),
                                TAKEN));
    }

    @Test
    void concurrentEmptySearchesAllAnswerWithTheirAlternatives() throws Exception {
        assertThat(pool.getMaximumPoolSize()).isEqualTo(1);
        var expected = world.search(TAKEN);
        assertThat(expected.nextFreeStart())
                .isEqualTo(new AvailabilityWorld.NextStart(130, 160, 1));
        assertThat(expected.otherHubs()).containsExactly(new AvailabilityOracle.Hub(Place.NEAR, 1));

        CyclicBarrier together = new CyclicBarrier(USERS);
        List<Future<AvailabilityWorld.SearchAnswer>> answers = new ArrayList<>();
        try (var users = Executors.newFixedThreadPool(USERS)) {
            for (int i = 0; i < USERS; i++) {
                answers.add(
                        users.submit(() -> {
                            together.await();
                            return world.search(TAKEN);
                        }));
            }
            for (Future<AvailabilityWorld.SearchAnswer> answer : answers) {
                assertThat(answer.get(60, TimeUnit.SECONDS)).isEqualTo(expected);
            }
        }
        assertThat(pool.getHikariPoolMXBean().getActiveConnections())
                .as("no connection is leaked")
                .isZero();
    }
}
