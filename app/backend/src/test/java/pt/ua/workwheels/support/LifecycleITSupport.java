package pt.ua.workwheels.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;
import pt.ua.workwheels.organization.api.TenantContext;

/** Shared steps of the WW-91 integration tests: the real HTTP surface and the stored rows. */
public abstract class LifecycleITSupport {
    /**
     * A test consumer of C2. It stands for WW-30, which does not exist yet: it records what was
     * published and whether the change was already committed, and can be told to fail.
     */
    public static class Withdrawals {
        public record Seen(VehicleWithdrawn event, long committedVersion) {}

        public final List<Seen> seen = new CopyOnWriteArrayList<>();
        public volatile boolean fail;
        private final JdbcClient committed;

        Withdrawals(JdbcClient committed) {
            this.committed = committed;
        }

        // The listener style WW-30 is expected to use: delivered only if the change committed.
        @TransactionalEventListener
        public void on(VehicleWithdrawn event) {
            // A new connection: it sees only what has been committed.
            long version =
                    committed
                            .sql("SELECT version FROM vehicle WHERE id = ?")
                            .param(event.vehicleId())
                            .query(Long.class)
                            .single();
            seen.add(new Seen(event, version));
            if (fail) {
                throw new IllegalStateException("consumer down (test)");
            }
        }

        public List<Seen> of(UUID vehicleId) {
            return seen.stream().filter(s -> s.event().vehicleId().equals(vehicleId)).toList();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Consumer {
        @Bean
        Withdrawals withdrawals(Environment environment) {
            return new Withdrawals(SystemJdbc.client(environment));
        }
    }

    /**
     * An organization of these tests only. Never the seeded one: vehicles left there fill its hubs
     * and break the data loader tests, which share the database.
     */
    public static final UUID CLIENT = UUID.randomUUID();

    @Autowired protected MockMvc mvc;
    @Autowired private Environment environment;

    protected final String fleet = TestTokens.fleetManager();

    /** For a test that takes locks itself, in the application's pool and transaction manager. */
    @Autowired protected JdbcTemplate holder;

    @Autowired protected TransactionTemplate transaction;

    private final ExecutorService pool = Executors.newFixedThreadPool(8);

    @AfterEach
    void stopThreads() {
        pool.shutdownNow();
    }

    protected JdbcClient jdbc() {
        return SystemJdbc.client(environment);
    }

    protected MockHttpServletResponse send(
            MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    protected UUID register() throws Exception {
        String identifier = "LC-" + UUID.randomUUID().toString().substring(0, 8);
        MockHttpServletResponse response =
                send(
                        post("/api/v1/vehicles"),
                        fleet,
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return UUID.fromString(JsonPath.read(response.getContentAsString(), "$.id"));
    }

    /** A registered vehicle put in a state and organization that no operation can reach yet. */
    protected UUID vehicle(String state, boolean active, UUID organization) throws Exception {
        UUID id = register();
        jdbc().sql("UPDATE vehicle SET state = ?, active = ?, organization_id = ? WHERE id = ?")
                .params(state, active, organization, id)
                .update();
        return id;
    }

    protected long version(UUID id) {
        return jdbc().sql("SELECT version FROM vehicle WHERE id = ?")
                .param(id)
                .query(Long.class)
                .single();
    }

    protected String stored(UUID id) {
        return jdbc().sql(
                        "SELECT state || '/' || active || '/' || coalesce(organization_id::text, '-') || '/' || coalesce(current_hub_id::text, '-') FROM vehicle WHERE id = ?")
                .param(id)
                .query(String.class)
                .single();
    }

    protected MockHttpServletResponse operate(String token, UUID id, String operation, long version)
            throws Exception {
        return send(
                post("/api/v1/vehicles/" + id + "/" + operation),
                token,
                "{\"version\":" + version + "}");
    }

    /** The operation with the version the vehicle has now. */
    protected MockHttpServletResponse operate(UUID id, String operation) throws Exception {
        return operate(fleet, id, operation, version(id));
    }

    protected MockHttpServletResponse openBlockingTicket(UUID vehicleId) throws Exception {
        return send(
                post("/api/v1/tickets"),
                fleet,
                "{\"vehicleId\":\""
                        + vehicleId
                        + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\",\"blocking\":true,"
                        + "\"faultCategory\":\"BRAKES\",\"description\":\"Brakes fail\"}");
    }

    protected void resolve(UUID ticketId, String subject) throws Exception {
        String technician = TestTokens.token(subject, "work-wheels-technician");
        assertThat(
                        send(
                                        put("/api/v1/tickets/" + ticketId + "/assignee"),
                                        fleet,
                                        "{\"technician\":\"" + subject + "\",\"version\":0}")
                                .getStatus())
                .isEqualTo(200);
        for (String[] step : new String[][] {{"IN_PROGRESS", "1"}, {"RESOLVED", "2"}}) {
            MockHttpServletResponse response =
                    send(
                            put("/api/v1/technician/tickets/" + ticketId + "/status"),
                            technician,
                            "{\"status\":\"" + step[0] + "\",\"version\":" + step[1] + "}");
            assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        }
    }

    /** Every history row of the vehicle, in version order, read across organizations. */
    protected List<VehicleLifecycleChange> entries(UUID vehicleId) {
        return jdbc().sql(
                        "SELECT * FROM vehicle_lifecycle_change WHERE vehicle_id = ? ORDER BY vehicle_version")
                .param(vehicleId)
                .query((rs, n) ->
                        new VehicleLifecycleChange(
                                rs.getObject("vehicle_id", UUID.class),
                                rs.getObject("organization_id", UUID.class),
                                rs.getLong("vehicle_version"),
                                rs.getTimestamp("changed_at").toInstant(),
                                VehicleLifecycleChange.ActorKind.valueOf(
                                        rs.getString("actor_kind")),
                                rs.getString("actor_subject"),
                                rs.getObject("ticket_id", UUID.class),
                                rs.getString("cause"),
                                rs.getString("from_state"),
                                rs.getString("to_state"),
                                rs.getObject("from_active", Boolean.class),
                                rs.getBoolean("to_active")))
                .list();
    }

    protected static String read(MockHttpServletResponse response, String path) throws Exception {
        return String.valueOf((Object) JsonPath.read(response.getContentAsString(), path));
    }

    protected interface Call {
        MockHttpServletResponse run() throws Exception;
    }

    /** Takes a lock in another transaction, sees the call wait for it, then commits. */
    protected MockHttpServletResponse whileHolding(Runnable take, Call call) throws Exception {
        return whileHolding(take, List.of(call)).getFirst();
    }

    protected List<MockHttpServletResponse> whileHolding(Runnable take, List<Call> calls)
            throws Exception {
        return whileHolding(take, calls, calls.size());
    }

    /**
     * As above, running {@code whileWaiting} once every call is waiting, before the holder ends.
     */
    protected List<MockHttpServletResponse> whileHolding(
            Runnable take, List<Call> calls, Runnable whileWaiting) throws Exception {
        return whileHolding(take, calls, calls.size(), whileWaiting);
    }

    /** {@code blocked}: how many of the calls must be seen waiting before the holder ends. */
    protected List<MockHttpServletResponse> whileHolding(
            Runnable take, List<Call> calls, int blocked) throws Exception {
        return whileHolding(take, calls, blocked, () -> {});
    }

    private List<MockHttpServletResponse> whileHolding(
            Runnable take, List<Call> calls, int blocked, Runnable whileWaiting) throws Exception {
        CompletableFuture<Integer> taken = new CompletableFuture<>();
        CountDownLatch commit = new CountDownLatch(1);
        try {
            Future<?> holding =
                    pool.submit(() ->
                            TenantContext.system(() ->
                                    transaction.execute(status -> {
                                        take.run();
                                        taken.complete(
                                                holder.queryForObject(
                                                        "SELECT pg_backend_pid()", Integer.class));
                                        try {
                                            commit.await(30, TimeUnit.SECONDS);
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                        }
                                        return null;
                                    })));
            int holderPid = taken.get(30, TimeUnit.SECONDS);
            // One at a time: each is waiting on a lock (or done) before the next starts, so the
            // queue behind the holder is in the order of {@code calls}.
            List<Future<MockHttpServletResponse>> waiting = new ArrayList<>();
            for (Call call : calls) {
                waiting.add(pool.submit(call::run));
                waitsForTheHolder(
                        holderPid,
                        () -> (int) waiting.stream().filter(f -> !f.isDone()).count(),
                        Duration.ofSeconds(10));
            }
            boolean waited = waitsForTheHolder(holderPid, () -> blocked, Duration.ofSeconds(10));
            whileWaiting.run();
            commit.countDown();
            try {
                holding.get(30, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException e) {
                // A holder that marked its transaction for rollback ends this way.
                if (!(e.getCause()
                        instanceof org.springframework.transaction.UnexpectedRollbackException)) {
                    throw e;
                }
            }
            assertThat(waited).as("every operation waits for the holder").isTrue();
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> response : waiting) {
                responses.add(response.get(30, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            commit.countDown();
        }
    }

    private boolean waitsForTheHolder(
            int holderPid, java.util.function.IntSupplier callers, Duration limit)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(limit);
        while (Instant.now().isBefore(deadline)) {
            // Blocked by the holder, directly or queued behind another caller it blocks.
            long blocked =
                    holder.queryForObject(
                            "WITH RECURSIVE w(pid) AS (SELECT pid FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))"
                                    + " UNION SELECT a.pid FROM pg_stat_activity a JOIN w ON w.pid = ANY(pg_blocking_pids(a.pid)))"
                                    + " SELECT count(*) FROM w",
                            Long.class,
                            holderPid);
            if (blocked >= callers.getAsInt()) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }
}
