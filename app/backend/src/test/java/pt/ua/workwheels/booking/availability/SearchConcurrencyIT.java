package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.availability.AvailabilityWorld.NextStart;
import pt.ua.workwheels.booking.availability.PostgresAvailabilityWorld.Reply;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * C-1 to C-7 of the test design. The search is advice read from committed data: it waits for nobody
 * and reserves nothing. The last quota slot itself (C-6) belongs to WW-30's BookingConcurrencyIT.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Timeout(120)
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class
})
class SearchConcurrencyIT {
    private static final Request TOMORROW = Request.at(1_740, 60);
    private static final long SEED = 20261216;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private PostgresAvailabilityWorld world(int quota, List<Bike> bikes, List<Slot> slots) {
        return new PostgresAvailabilityWorld(
                mvc,
                jdbc,
                tx,
                new AvailabilityScenario(Rules.DEFAULT, quota, bikes, slots, TOMORROW));
    }

    private static Bike bike(int number) {
        return Bike.at(Place.REQUESTED, "EB-" + number);
    }

    /** C-1 and C-2: the other transaction holds the row locks until the search has answered. */
    @Test
    void aSearchNeitherWaitsForNorSeesAnUncommittedBooking() throws Exception {
        var world = world(5, List.of(bike(1)), List.of());
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService other = Executors.newFixedThreadPool(2)) {
            Future<?> writer =
                    other.submit(() ->
                            world.fixtures()
                                    .system(() -> {
                                        jdbc.sql("SELECT id FROM vehicle WHERE id = ? FOR UPDATE")
                                                .param(world.bikes.getFirst())
                                                .query()
                                                .listOfRows();
                                        jdbc.sql(
                                                        "SELECT id FROM department WHERE id = ? FOR UPDATE")
                                                .param(world.own.defaultDepartment())
                                                .query()
                                                .listOfRows();
                                        world.insertBooking(
                                                world.own.id(),
                                                world.otherDepartment,
                                                world.hubs.get(Place.REQUESTED),
                                                world.bikes.getFirst(),
                                                "ELECTRIC_BIKE",
                                                Slot.confirmed(0, false, 1_740, 1_800));
                                        written.countDown();
                                        await(commit);
                                        return null;
                                    }));
            try {
                assertThat(written.await(20, TimeUnit.SECONDS)).isTrue();
                var during = other.submit(() -> world.search(TOMORROW)).get(10, TimeUnit.SECONDS);
                assertThat(writer.isDone()).as("the locks are still held").isFalse();
                assertThat(during.bikes()).extracting(Listed::name).containsExactly("EB-1");
            } finally {
                commit.countDown();
            }
            writer.get(20, TimeUnit.SECONDS);
        }
        assertThat(world.search(TOMORROW).reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
    }

    /** C-3: being listed is not a reservation. */
    @Test
    void aVehicleTakenAfterTheSearchIsNotBookedTwice() {
        var world = world(5, List.of(bike(1), bike(2)), List.of());
        String bruno =
                PostgresAvailabilityWorld.employeeToken(
                        world.fixtures()
                                .member(world.own.id(), world.otherDepartment, Role.EMPLOYEE));
        assertThat(world.search(TOMORROW).bikes().getFirst().name()).isEqualTo("EB-1");

        assertThat(world.post(bruno, TOMORROW).status()).isEqualTo(201);
        assertThat(world.book(TOMORROW).bike()).isEqualTo("EB-2");
        var refused = world.book(TOMORROW);
        assertThat(refused.accepted()).isFalse();
        assertThat(refused.nextFreeStart()).isEqualTo(new NextStart(1_810, 1_870, 2));
    }

    /** C-5: only two answers are possible while EB-1's booking is cancelled and made again. */
    @Test
    void anAnswerNeverContradictsItselfWhileBookingsChange() throws Exception {
        var world = world(5, List.of(bike(1)), List.of());
        var booking =
                world.fixtures()
                        .system(() ->
                                world.insertBooking(
                                        world.own.id(),
                                        world.otherDepartment,
                                        world.hubs.get(Place.REQUESTED),
                                        world.bikes.getFirst(),
                                        "ELECTRIC_BIKE",
                                        Slot.confirmed(0, false, 1_740, 1_800)));
        AtomicBoolean stop = new AtomicBoolean();
        int listed = 0;
        int empty = 0;
        try (ExecutorService other = Executors.newSingleThreadExecutor()) {
            Future<?> writer =
                    other.submit(() -> {
                        while (!stop.get()) {
                            world.sql(
                                    "UPDATE booking SET status = 'CANCELLED', cancel_reason = 'USER', status_changed_at = now() WHERE id = ?",
                                    booking);
                            world.sql(
                                    "UPDATE booking SET status = 'CONFIRMED', cancel_reason = NULL, status_changed_at = NULL WHERE id = ?",
                                    booking);
                        }
                    });
            try {
                for (int i = 0; i < 1_000; i++) {
                    var answer = world.search(TOMORROW);
                    if (answer.reason() == null) {
                        listed++;
                        assertThat(answer.bikes()).hasSize(1);
                        assertThat(answer.nextFreeStart()).isNull();
                    } else {
                        empty++;
                        assertThat(answer.reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
                        assertThat(answer.bikes()).isEmpty();
                        assertThat(answer.nextFreeStart())
                                .isIn(null, new NextStart(1_810, 1_870, 1));
                    }
                }
            } finally {
                stop.set(true);
            }
            writer.get(20, TimeUnit.SECONDS);
        }
        assertThat(listed).as("free answers").isPositive();
        assertThat(empty).as("taken answers").isPositive();
    }

    /** C-4: bounded by the number of requests, not by time. */
    @Test
    void searchesAndBookingsTogetherKeepTheBookingRules() throws Exception {
        int quota = 3;
        var world = world(quota, List.of(bike(1), bike(2), bike(3), bike(4), bike(5)), List.of());
        Random random = new Random(SEED);
        List<Callable<Reply>> requests = new ArrayList<>();
        for (int i = 0; i < 160; i++) {
            Request request = Request.at(1_740 + 10 * random.nextInt(24), 30 + random.nextInt(60));
            requests.add(
                    i % 2 == 0
                            ? () -> world.post(world.token(), request)
                            : () -> world.get(request));
        }
        int users = 16;
        CyclicBarrier together = new CyclicBarrier(users);
        List<Reply> replies = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(users)) {
            List<Future<List<Reply>>> work = new ArrayList<>();
            for (int u = 0; u < users; u++) {
                int user = u;
                work.add(
                        pool.submit(() -> {
                            List<Reply> mine = new ArrayList<>();
                            together.await(30, TimeUnit.SECONDS);
                            for (int i = user; i < requests.size(); i += users) {
                                mine.add(requests.get(i).call());
                            }
                            return mine;
                        }));
            }
            for (Future<List<Reply>> replyList : work) {
                replies.addAll(replyList.get(90, TimeUnit.SECONDS));
            }
        }
        assertThat(replies).extracting(Reply::status).containsOnly(200, 201, 409);
        for (Reply reply : replies) {
            if (reply.status() == 200) {
                List<Map<String, Object>> vehicles = reply.read("$.vehicles");
                assertThat(vehicles).extracting(v -> v.get("identifier")).doesNotHaveDuplicates();
                assertThat(vehicles.isEmpty()).isEqualTo(reply.read("$.reason") != null);
            }
        }
        long accepted = replies.stream().filter(r -> r.status() == 201).count();
        assertThat(accepted).isGreaterThan(3);
        assertThat(
                        world.one(
                                Long.class,
                                "SELECT count(*) FROM booking WHERE organization_id = ?",
                                world.own.id()))
                .isEqualTo(accepted);
        assertThat(
                        world.one(
                                Long.class,
                                "SELECT count(*) FROM booking a JOIN booking b ON a.vehicle_id = b.vehicle_id AND a.id < b.id AND a.start_at < b.blocked_until AND b.start_at < a.blocked_until WHERE a.organization_id = ?",
                                world.own.id()))
                .as("V1: overlapping bookings of one vehicle")
                .isZero();
        assertThat(
                        world.one(
                                Long.class,
                                "SELECT max((SELECT count(*) FROM booking b WHERE b.department_id = a.department_id AND b.start_at <= a.start_at AND a.start_at < b.end_at)) FROM booking a WHERE a.organization_id = ?",
                                world.own.id()))
                .as("V2: most vehicles in use at one instant")
                .isEqualTo(quota);
    }

    /** C-7: retries are harmless. */
    @Test
    void repeatingASearchGivesTheSameAnswerAndWritesNothing() {
        var world =
                world(
                        5,
                        List.of(bike(1), Bike.at(Place.NEAR, "EB-2")),
                        List.of(Slot.confirmed(0, false, 1_740, 1_800)));
        String before = AvailabilityApiIT.fingerprint(world);
        String first = world.get(TOMORROW).body();
        for (int i = 0; i < 100; i++) {
            assertThat(world.get(TOMORROW).body()).isEqualTo(first);
        }
        assertThat(AvailabilityApiIT.fingerprint(world)).isEqualTo(before);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
