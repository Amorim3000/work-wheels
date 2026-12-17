package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import pt.ua.workwheels.WorkWheelsApplication;
import pt.ua.workwheels.booking.support.PaymentOracles;
import pt.ua.workwheels.booking.support.PaymentOracles.LedgerRow;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.support.StripeStub.Call;
import pt.ua.workwheels.support.StripeStub.Entry;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;
import pt.ua.workwheels.support.TestClock;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * SLO7: no duplicate payment after at least 100 forced faults and 100 retries. Protocol, oracles
 * and negative controls: specs/WW-87-start-use/test-design/concurrency-and-isolation.md §6 and §7.
 */
class PaymentDuplicationIT extends TripITSupport {
    @Autowired private Environment environment;

    private static final int BOOKINGS = 60;
    private static final int STORMED = 10;
    private static final int STORM = 100;
    private static final int ABANDONED = 10;
    private static final List<Fault> F1_TO_F8 =
            List.of(
                    Fault.DELAY_AFTER,
                    Fault.DELAY_BEFORE,
                    Fault.RESET_AFTER,
                    Fault.RESET_BEFORE,
                    Fault.ERROR_AFTER,
                    Fault.ERROR_BEFORE,
                    Fault.CONFLICT,
                    Fault.RATE_LIMIT);

    /** Hands out each scheduled fault once, in seeded order, as the calls really arrive. */
    private static Function<Call, Fault> schedule(long seed) {
        Map<Operation, ConcurrentLinkedQueue<Integer>> plan = new EnumMap<>(Operation.class);
        Random random = new Random(seed);
        plan.put(Operation.CREATE, queue(random, 7, 35));
        plan.put(Operation.CONFIRM, queue(random, 7, 12));
        plan.put(Operation.RETRIEVE, queue(random, 1, 12));
        plan.put(Operation.CANCEL, new ConcurrentLinkedQueue<>());
        return call -> {
            Integer next = plan.get(call.operation()).poll();
            return next == null || next < 0 ? null : F1_TO_F8.get(next);
        };
    }

    private static ConcurrentLinkedQueue<Integer> queue(Random random, int each, int normal) {
        List<Integer> calls = new ArrayList<>(Collections.nCopies(normal, -1));
        for (int i = 0; i < each; i++)
            for (int fault = 0; fault < F1_TO_F8.size(); fault++) calls.add(fault);
        Collections.shuffle(calls, random);
        return new ConcurrentLinkedQueue<>(calls);
    }

    @ParameterizedTest
    @ValueSource(longs = {87_100L, 87_101L, 87_102L})
    void forcedFaultsAndRetriesNeverDuplicateAPayment(long seed) throws Exception {
        STRIPE.faults(schedule(seed));
        AtomicInteger retries = new AtomicInteger();
        Map<UUID, String> riders = new LinkedHashMap<>();
        for (int i = 0; i < BOOKINGS; i++) {
            String person = employee();
            riders.put(booking(person, vehicleAtHub(80)), person);
        }

        ExecutorService clients = Executors.newFixedThreadPool(STORM);
        try {
            int index = 0;
            for (Map.Entry<UUID, String> rider : riders.entrySet()) {
                if (index++ < STORMED) storm(clients, rider.getKey(), rider.getValue());
                retryUntilStarted(rider.getKey(), rider.getValue(), retries);
            }
        } finally {
            clients.shutdownNow();
        }
        for (UUID booking : riders.keySet())
            assertThat(trips(booking)).filteredOn("IN_PROGRESS"::equals).hasSize(1);
        assertNoDuplicate();
        assertThat(STRIPE.fundsHeld()).hasSize(BOOKINGS);

        // Bookings that end without a trip while their payment is unknown.
        List<UUID> abandoned = abandonPayments();
        CLOCK.advance(Duration.ofMinutes(16));
        bookingClock.runOnce();
        for (UUID booking : abandoned) {
            assertThat(bookingStatus(booking)).isEqualTo("RELEASED");
            assertThat(trips(booking)).noneMatch("IN_PROGRESS"::equals);
        }

        for (Map.Entry<UUID, String> rider : riders.entrySet()) {
            String trip =
                    one(
                            "SELECT id::text FROM trip WHERE booking_id=? AND status='IN_PROGRESS'",
                            rider.getKey());
            assertThat(end(trip, otherHub, rider.getValue()).status()).isEqualTo(200);
        }
        // A create answered with 500 is unknown until the provider forgets the key after a day.
        CLOCK.advance(Duration.ofHours(25));
        settleReleases();

        assertNoDuplicate();
        assertThat(STRIPE.fundsHeld()).as("funds held after everything ended").isEmpty();
        assertThat(
                        rows(
                                "SELECT 1 FROM ledger_entry WHERE organization_id=? AND status='PENDING'",
                                org.id()))
                .isEmpty();
        assertRunIsValid(seed, retries.get());
    }

    /** O-4: a run that did not deliver the protocol's events is invalid, not green. */
    private void assertRunIsValid(long seed, int retries) {
        List<Entry> faults = STRIPE.log().stream().filter(e -> e.fault() != null).toList();
        Map<Fault, Integer> delivered = new EnumMap<>(Fault.class);
        Map<Operation, Integer> lostAnswers = new EnumMap<>(Operation.class);
        for (Entry entry : faults) {
            delivered.merge(entry.fault(), 1, Integer::sum);
            if (entry.executed() && entry.fault().losesAnExecutedAnswer())
                lostAnswers.merge(entry.call().operation(), 1, Integer::sum);
        }
        System.out.printf(
                "SLO7 seed=%d faults=%d %s retries=%d trips=%d lostAnswers=%s replays=%d%n",
                seed,
                faults.size(),
                delivered,
                retries,
                STRIPE.intentsPerTrip().size(),
                lostAnswers,
                STRIPE.log().stream().filter(Entry::replayed).count());
        assertThat(faults).hasSizeGreaterThanOrEqualTo(100);
        assertThat(retries).isGreaterThanOrEqualTo(100);
        assertThat(STRIPE.intentsPerTrip()).hasSizeGreaterThanOrEqualTo(50);
        for (Fault fault : F1_TO_F8)
            assertThat(delivered.getOrDefault(fault, 0)).as("%s", fault).isGreaterThanOrEqualTo(5);
        for (Operation operation : List.of(Operation.CREATE, Operation.CONFIRM, Operation.CANCEL))
            assertThat(lostAnswers.getOrDefault(operation, 0))
                    .as("executed %s whose answer was lost", operation)
                    .isGreaterThanOrEqualTo(5);
    }

    private void assertNoDuplicate() {
        List<LedgerRow> ledger =
                rows(
                                "SELECT trip_id::text AS trip, kind FROM ledger_entry WHERE organization_id=?",
                                org.id())
                        .stream()
                        .map(r -> new LedgerRow(r.get("trip").toString(), r.get("kind").toString()))
                        .toList();
        assertThat(PaymentOracles.duplicateEntries(ledger)).isEmpty();
        assertThat(
                        PaymentOracles.duplicateOperations(
                                STRIPE.intentsPerTrip(),
                                STRIPE.confirmationsPerIntent(),
                                STRIPE.cancellationsPerIntent()))
                .isEmpty();
        Map<String, String> bookingOfTrip = new LinkedHashMap<>();
        rows(
                        "SELECT id::text AS t, booking_id::text AS b FROM trip WHERE organization_id=?",
                        org.id())
                .forEach(r -> bookingOfTrip.put(r.get("t").toString(), r.get("b").toString()));
        List<String> doubled =
                PaymentOracles.duplicateHolds(
                        STRIPE.fundsHeld().stream().map(bookingOfTrip::get).toList());
        assertThat(doubled)
                .as(() ->
                        "provider calls of the doubled bookings: "
                                + STRIPE.log().stream()
                                        .filter(e ->
                                                doubled.stream()
                                                        .anyMatch(d ->
                                                                d.startsWith(
                                                                        String.valueOf(
                                                                                bookingOfTrip.get(
                                                                                        e.call()
                                                                                                .trip())))))
                                        .toList())
                .isEmpty();
    }

    private void retryUntilStarted(UUID booking, String person, AtomicInteger retries)
            throws InterruptedException {
        for (int attempt = 0; attempt < 200; attempt++) {
            Answer answer = start(booking, person);
            if (answer.status() == 201 || answer.status() == 200) return;
            assertThat(answer.code()).isEqualTo("PAYMENT_PENDING");
            retries.incrementAndGet();
            Thread.sleep(100); // an impatient client: it also retries while the call still runs
        }
        throw new AssertionError("The trip never started: " + trips(booking));
    }

    private void storm(ExecutorService clients, UUID booking, String person) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(STORM);
        List<Future<Answer>> answers = new ArrayList<>();
        for (int i = 0; i < STORM; i++)
            answers.add(
                    clients.submit(() -> {
                        barrier.await(20, TimeUnit.SECONDS);
                        return start(booking, person);
                    }));
        int created = 0;
        for (Future<Answer> future : answers) {
            Answer answer = future.get(60, TimeUnit.SECONDS);
            if (answer.status() == 201) created++;
            else if (answer.status() != 200)
                assertThat(answer.code()).as(answer.body()).isEqualTo("PAYMENT_PENDING");
        }
        assertThat(created).isLessThanOrEqualTo(1);
    }

    private List<UUID> abandonPayments() {
        List<UUID> abandoned = new ArrayList<>();
        for (int i = 0; i < ABANDONED; i++) {
            String person = employee();
            UUID booking = booking(person, vehicleAtHub(80));
            boolean executed = i % 2 == 0;
            STRIPE.failNext(Operation.CONFIRM, executed ? Fault.RESET_AFTER : Fault.RESET_BEFORE);
            assertThat(start(booking, person).code()).isEqualTo("PAYMENT_PENDING");
            abandoned.add(booking);
        }
        AtomicInteger cancels = new AtomicInteger();
        // The releases that follow get their own faults, two of each kind.
        STRIPE.faults(call ->
                call.operation() == Operation.CANCEL && cancels.get() < 2 * F1_TO_F8.size()
                        ? F1_TO_F8.get(cancels.getAndIncrement() % F1_TO_F8.size())
                        : null);
        return abandoned;
    }

    // ---- negative controls ---------------------------------------------------------------------

    /** NC-1: the oracles flag a duplicated entry, a second intent and a second execution. */
    @Test
    void theOraclesDetectSyntheticDuplicates() {
        LedgerRow hold = new LedgerRow("trip-1", "DEPOSIT_HOLD");
        assertThat(PaymentOracles.duplicateEntries(List.of(hold, hold))).hasSize(1);
        assertThat(
                        PaymentOracles.duplicateEntries(
                                List.of(hold, new LedgerRow("trip-1", "DEPOSIT_RELEASE"))))
                .isEmpty();
        assertThat(
                        PaymentOracles.duplicateOperations(
                                Map.of("trip-1", 2), Map.of("pi_1", 2), Map.of("pi_1", 2)))
                .hasSize(3);
        assertThat(
                        PaymentOracles.duplicateOperations(
                                Map.of("trip-1", 1), Map.of("pi_1", 1), Map.of("pi_1", 1)))
                .isEmpty();
        assertThat(PaymentOracles.duplicateHolds(List.of("booking-1", "booking-1"))).hasSize(1);
    }

    /** NC-2: a client without ledger or keys, under the same schedule, must be caught. */
    @ParameterizedTest
    @ValueSource(longs = {87_100L, 87_101L, 87_102L})
    void aClientWithoutIdempotencyIsCaughtByTheSameSchedule(long seed) throws Exception {
        STRIPE.faults(schedule(seed));
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        for (int trip = 0; trip < BOOKINGS; trip++) {
            boolean held = false;
            for (int attempt = 0; attempt < 40 && !held; attempt++)
                held = naiveHold(http, "naive-" + trip);
            assertThat(held).isTrue();
        }

        assertThat(PaymentOracles.duplicateOperations(STRIPE.intentsPerTrip(), Map.of(), Map.of()))
                .isNotEmpty();
        assertThat(PaymentOracles.duplicateHolds(STRIPE.fundsHeld())).isNotEmpty();
    }

    private boolean naiveHold(HttpClient http, String trip) throws InterruptedException {
        try {
            HttpResponse<String> created =
                    naivePost(
                            http,
                            "/v1/payment_intents",
                            "amount=2500&currency=eur&metadata%5Btrip_id%5D=" + trip);
            if (created.statusCode() != 200) return false;
            String id = com.jayway.jsonpath.JsonPath.read(created.body(), "$.id");
            return naivePost(
                                    http,
                                    "/v1/payment_intents/" + id + "/confirm",
                                    "payment_method=pm_card_visa")
                            .statusCode()
                    == 200;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    private HttpResponse<String> naivePost(HttpClient http, String path, String body)
            throws java.io.IOException, InterruptedException {
        return http.send(
                HttpRequest.newBuilder(URI.create(STRIPE.baseUrl() + path))
                        .timeout(Duration.ofMillis(800))
                        .header("Authorization", "Bearer sk_test_naive")
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // ---- restarts ------------------------------------------------------------------------------

    private enum StopPoint {
        /** P1: the intent is committed and the provider has not executed the create. */
        BEFORE_CREATE(Operation.CREATE, Fault.HOLD_BEFORE),
        /** P2: the provider created the intent and the answer was never read. */
        CREATED(Operation.CREATE, Fault.HOLD_AFTER),
        /** P2: the provider holds the funds and the answer was never read. */
        CONFIRMED(Operation.CONFIRM, Fault.HOLD_AFTER),
        /** P3: the answer was read and the ledger update waits for a lock. */
        LEDGER_BLOCKED(Operation.CONFIRM, Fault.HOLD_AFTER),
        /** P4: the hold is recorded and the activation waits for a lock. */
        ACTIVATION_BLOCKED(null, null);

        private final Operation operation;
        private final Fault hold;

        StopPoint(Operation operation, Fault hold) {
            this.operation = operation;
            this.hold = hold;
        }
    }

    @ParameterizedTest
    @CsvSource({
        "BEFORE_CREATE, true", "BEFORE_CREATE, false",
        "CREATED, true", "CREATED, false",
        "CONFIRMED, true", "CONFIRMED, false",
        "LEDGER_BLOCKED, true", "LEDGER_BLOCKED, false",
        "ACTIVATION_BLOCKED, true", "ACTIVATION_BLOCKED, false"
    })
    void anApplicationStoppedDuringAPaymentNeverDuplicatesIt(
            String point, boolean userReturns, TestInfo info) throws Exception {
        StopPoint stop = StopPoint.valueOf(point);
        UUID booking = booking(employee, vehicle);
        if (stop.operation != null) STRIPE.holdNext(stop.operation, stop.hold);
        ConfigurableApplicationContext stopped = startAnotherInstance();
        RowLock lock = null;
        try {
            if (stop == StopPoint.ACTIVATION_BLOCKED) {
                STRIPE.holdNext(Operation.CONFIRM, Fault.HOLD_AFTER);
            }
            sendStartTo(stopped, booking);
            await(() ->
                    stop.operation == Operation.CREATE
                            ? stop.hold == Fault.HOLD_AFTER
                                    ? !STRIPE.intentsPerTrip().isEmpty()
                                    : STRIPE.isBusy()
                            : !STRIPE.fundsHeld().isEmpty());
            if (stop == StopPoint.LEDGER_BLOCKED) {
                lock =
                        new RowLock(
                                "SELECT 1 FROM ledger_entry WHERE organization_id=? FOR UPDATE",
                                org.id());
                STRIPE.releaseHeld();
                await(this::someTransactionWaits);
            }
            if (stop == StopPoint.ACTIVATION_BLOCKED) {
                lock = new RowLock("SELECT 1 FROM vehicle WHERE id=? FOR UPDATE", vehicle);
                STRIPE.releaseHeld();
                await(() -> ledger(booking).contains("DEPOSIT_HOLD:SUCCEEDED"));
                await(this::someTransactionWaits);
            }
        } finally {
            stopped.close();
            if (lock != null) lock.release();
            STRIPE.releaseHeld();
        }
        STRIPE.awaitIdle();
        assertThat(trips(booking)).as(info.getDisplayName()).containsExactly("STARTING");

        // The other instance takes over once the stopped one's lease is over.
        CLOCK.advance(Duration.ofSeconds(46));
        battery(vehicle, 80);
        if (userReturns) {
            assertThat(start(booking, employee).status()).isEqualTo(201);
            assertThat(trips(booking)).containsExactly("IN_PROGRESS");
            assertThat(STRIPE.fundsHeld()).hasSize(1);
        } else {
            CLOCK.advance(Duration.ofMinutes(15));
            bookingClock.runOnce();
            settleReleases();
            assertThat(bookingStatus(booking)).isEqualTo("RELEASED");
            assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
            assertThat(STRIPE.fundsHeld()).isEmpty();
        }
        assertNoDuplicate();
        assertThat(STRIPE.intentsPerTrip()).hasSize(1);
    }

    private ConfigurableApplicationContext startAnotherInstance() {
        // Only the test framework applies PostgresTestConfiguration: the second instance is given
        // the same database explicitly.
        List<String> arguments = new ArrayList<>();
        for (String name :
                List.of(
                        "spring.datasource.url",
                        "spring.datasource.username",
                        "spring.datasource.password",
                        "spring.flyway.user",
                        "spring.flyway.password"))
            arguments.add("--" + name + "=" + environment.getRequiredProperty(name));
        arguments.addAll(
                List.of(
                        "--server.port=0",
                        "--server.shutdown=immediate",
                        "--spring.main.allow-bean-definition-overriding=true",
                        "--workwheels.booking.clock.interval-ms=3600000",
                        "--work-wheels.billing.stripe.secret-key=sk_test_trips",
                        "--work-wheels.billing.stripe.base-url=" + STRIPE.baseUrl(),
                        "--work-wheels.billing.stub=true",
                        "--work-wheels.billing.stripe.read-timeout=PT30S"));
        return new SpringApplicationBuilder(
                        WorkWheelsApplication.class,
                        TestJwtConfiguration.class,
                        TestClock.Configuration.class)
                .run(arguments.toArray(String[]::new));
    }

    private void sendStartTo(ConfigurableApplicationContext application, UUID booking) {
        HttpClient.newHttpClient()
                .sendAsync(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://127.0.0.1:"
                                                        + application
                                                                .getEnvironment()
                                                                .getProperty("local.server.port")
                                                        + "/api/v1/bookings/"
                                                        + booking
                                                        + "/trip"))
                                .header(
                                        "Authorization",
                                        "Bearer "
                                                + TestTokens.token(
                                                        employee, "work-wheels-employee"))
                                .POST(HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
    }

    private boolean someTransactionWaits() {
        return organizations.system(() ->
                jdbc.sql("SELECT count(*) FROM pg_locks WHERE NOT granted")
                        .query(Integer.class)
                        .single())
                > 0;
    }

    private static void await(java.util.concurrent.Callable<Boolean> condition) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(20))
                .pollInterval(Duration.ofMillis(20))
                .until(condition);
    }

    /** A row lock held by the test on its own connection until released. */
    private final class RowLock {
        private final CountDownLatch held = new CountDownLatch(1);
        private final CountDownLatch free = new CountDownLatch(1);
        private final Thread holder;

        RowLock(String sql, Object parameter) throws InterruptedException {
            holder =
                    new Thread(() ->
                            organizations.system(() -> {
                                jdbc.sql(sql).param(parameter).query().listOfRows();
                                held.countDown();
                                try {
                                    return free.await(60, TimeUnit.SECONDS);
                                } catch (InterruptedException e) {
                                    return false;
                                }
                            }));
            holder.start();
            assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
        }

        void release() throws InterruptedException {
            free.countDown();
            holder.join(10_000);
        }
    }
}
