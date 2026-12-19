package pt.ua.workwheels.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * A stateful stand-in for the four Stripe endpoints the product uses: the stub contract of
 * specs/WW-87-start-use/contracts/stripe-usage-and-test-layers.md §5. It keeps the provider's
 * idempotency store and PaymentIntent state machine, and injects one fault per call before or after
 * the operation executes. It proves how our client behaves, not how Stripe behaves.
 *
 * <p>One file without dependencies on purpose: the E2E stack runs it with {@code java
 * StripeStub.java <port>}.
 */
public final class StripeStub implements AutoCloseable {
    /** Faults F1–F9 of the WW-87 failure-injection matrix, and two that wait for the test. */
    public enum Fault {
        DELAY_AFTER,
        DELAY_BEFORE,
        RESET_AFTER,
        RESET_BEFORE,
        ERROR_AFTER,
        ERROR_BEFORE,
        CONFLICT,
        RATE_LIMIT,
        MALFORMED,
        HOLD_AFTER,
        HOLD_BEFORE;

        /** The operation ran and the caller did not learn its result. */
        public boolean losesAnExecutedAnswer() {
            return this == DELAY_AFTER || this == RESET_AFTER || this == ERROR_AFTER;
        }
    }

    public enum Operation {
        CREATE,
        CONFIRM,
        RETRIEVE,
        CANCEL,
        CAPTURE
    }

    public record Call(Operation operation, String trip, String intent, String key) {}

    public record Entry(Call call, Fault fault, boolean executed, boolean replayed, int status) {}

    private record Saved(String parameters, int status, String body) {}

    private static final class Intent {
        final String id;
        final String trip;
        final long amount;
        final String currency;
        final boolean automaticCapture;
        String status = "requires_payment_method";
        boolean declined;
        int confirmations;
        int cancellations;

        Intent(String id, String trip, long amount, String currency, boolean automaticCapture) {
            this.id = id;
            this.trip = trip;
            this.amount = amount;
            this.currency = currency;
            this.automaticCapture = automaticCapture;
        }

        String json() {
            return "{\"id\":\""
                    + id
                    + "\",\"object\":\"payment_intent\",\"status\":\""
                    + status
                    + "\",\"amount\":"
                    + amount
                    + ",\"currency\":\""
                    + currency
                    + "\",\"last_payment_error\":"
                    + (declined ? "{\"type\":\"card_error\",\"code\":\"card_declined\"}" : "null")
                    + "}";
        }
    }

    private final HttpServer server;
    private final Map<String, Intent> intents = new ConcurrentHashMap<>();
    private final Map<String, Saved> saved = new ConcurrentHashMap<>();
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final List<Entry> log = new CopyOnWriteArrayList<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private volatile Function<Call, Fault> faults = call -> null;
    private volatile long delayMillis = 1000;
    private volatile boolean declining;
    private volatile CountDownLatch gate = new CountDownLatch(0);

    public StripeStub() {
        this("127.0.0.1", 0);
    }

    private StripeStub(String host, int port) {
        try {
            server = HttpServer.create(new InetSocketAddress(host, port), 256);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start the Stripe stub", e);
        }
        server.setExecutor(
                Executors.newCachedThreadPool(task -> {
                    Thread thread = new Thread(task, "stripe-stub");
                    thread.setDaemon(true);
                    return thread;
                }));
        server.createContext("/", this::handle);
        server.start();
    }

    public static void main(String[] args) {
        int port = Integer.parseInt(args[0]);
        new StripeStub("0.0.0.0", port);
        System.out.println("Stripe stub listening on " + port);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        gate.countDown();
        server.stop(0);
    }

    // ---- control -------------------------------------------------------------------------------

    public void reset() {
        gate.countDown();
        intents.clear();
        saved.clear();
        log.clear();
        faults = call -> null;
        declining = false;
    }

    /** Chooses the fault of each call; {@code null} answers normally. */
    public void faults(Function<Call, Fault> policy) {
        this.faults = policy;
    }

    /** The next call of this operation gets the fault; later calls answer normally. */
    public void failNext(Operation operation, Fault fault) {
        AtomicInteger left = new AtomicInteger(1);
        faults(call -> call.operation() == operation && left.getAndDecrement() > 0 ? fault : null);
    }

    /** The next call of this operation waits until {@link #releaseHeld()}. */
    public void holdNext(Operation operation, Fault holdBeforeOrAfter) {
        gate = new CountDownLatch(1);
        failNext(operation, holdBeforeOrAfter);
    }

    public void releaseHeld() {
        gate.countDown();
    }

    public boolean isBusy() {
        return !running.isEmpty();
    }

    /** Waits until no keyed operation runs: a retry that meets one gets 409, as at the provider. */
    public void awaitIdle() {
        for (int i = 0; i < 600 && !running.isEmpty(); i++) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    public void delay(long millis) {
        this.delayMillis = millis;
    }

    /** Every confirmation is declined, whatever the stored payment method. */
    public void declining(boolean declines) {
        this.declining = declines;
    }

    /** The provider prunes idempotency keys after about 24 hours. */
    public void forgetKeys() {
        saved.clear();
    }

    // ---- what the oracles read -----------------------------------------------------------------

    public List<Entry> log() {
        return List.copyOf(log);
    }

    public long calls(Operation operation) {
        return log.stream().filter(e -> e.call().operation() == operation).count();
    }

    public Map<String, Integer> intentsPerTrip() {
        Map<String, Integer> counts = new TreeMap<>();
        intents.values().forEach(i -> counts.merge(i.trip, 1, Integer::sum));
        return counts;
    }

    public Map<String, Integer> confirmationsPerIntent() {
        Map<String, Integer> counts = new TreeMap<>();
        intents.values().forEach(i -> counts.put(i.id, i.confirmations));
        return counts;
    }

    public Map<String, Integer> cancellationsPerIntent() {
        Map<String, Integer> counts = new TreeMap<>();
        intents.values().forEach(i -> counts.put(i.id, i.cancellations));
        return counts;
    }

    /** WW-118: automatic-capture intents (overtime) that moved money, per trip. */
    public Map<String, Integer> chargesPerTrip() {
        Map<String, Integer> counts = new TreeMap<>();
        for (Intent intent : intents.values())
            synchronized (intent) {
                if (intent.automaticCapture && "succeeded".equals(intent.status))
                    counts.merge(intent.trip, 1, Integer::sum);
            }
        return counts;
    }

    /** Trips for which funds are authorised now, one element per authorisation. */
    /** WW-118: trips whose deposit hold was captured. */
    public List<String> depositsCaptured() {
        List<String> captured = new ArrayList<>();
        for (Intent intent : intents.values())
            synchronized (intent) {
                if (!intent.automaticCapture && "succeeded".equals(intent.status))
                    captured.add(intent.trip);
            }
        return captured;
    }

    public List<String> fundsHeld() {
        List<String> held = new ArrayList<>();
        for (Intent intent : intents.values())
            synchronized (intent) {
                if ("requires_capture".equals(intent.status)) held.add(intent.trip);
            }
        return held;
    }

    // ---- HTTP ----------------------------------------------------------------------------------

    private void handle(HttpExchange exchange) {
        try {
            String path = exchange.getRequestURI().getPath();
            if ("/health".equals(path)) {
                answer(exchange, 200, "{}", false);
                return;
            }
            Map<String, String> form = form(exchange);
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            if (authorization == null || !authorization.startsWith("Bearer sk_test_")) {
                answer(exchange, 401, error("invalid_request_error", "invalid_api_key"), false);
                return;
            }
            String[] parts = path.split("/");
            if (parts.length < 3 || !"payment_intents".equals(parts[2])) {
                answer(exchange, 404, error("invalid_request_error", "unknown_url"), false);
                return;
            }
            Operation operation =
                    parts.length == 3
                            ? Operation.CREATE
                            : parts.length == 4
                                    ? Operation.RETRIEVE
                                    : "confirm".equals(parts[4])
                                            ? Operation.CONFIRM
                                            : "capture".equals(parts[4])
                                                    ? Operation.CAPTURE
                                                    : Operation.CANCEL;
            Intent target = parts.length == 3 ? null : intents.get(parts[3]);
            if (parts.length > 3 && target == null) {
                answer(exchange, 404, error("invalid_request_error", "resource_missing"), false);
                return;
            }
            Call call =
                    new Call(
                            operation,
                            target == null ? form.get("metadata[trip_id]") : target.trip,
                            target == null ? null : target.id,
                            exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            serve(exchange, call, target, operation + path + new TreeMap<>(form), form);
        } catch (IOException | InterruptedException e) {
            exchange.close();
        }
    }

    private void serve(
            HttpExchange exchange,
            Call call,
            Intent target,
            String parameters,
            Map<String, String> form)
            throws IOException, InterruptedException {
        boolean keyed = call.operation() != Operation.RETRIEVE && call.key() != null;
        if (keyed && !running.add(call.key())) {
            finish(exchange, call, null, false, false, 409, error("idempotency_error", "busy"));
            return;
        }
        try {
            Fault fault = faults.apply(call);
            if (fault == Fault.DELAY_BEFORE) Thread.sleep(delayMillis);
            if (fault == Fault.HOLD_BEFORE) awaitRelease();
            if (fault == Fault.DELAY_BEFORE
                    || fault == Fault.RESET_BEFORE
                    || fault == Fault.HOLD_BEFORE) {
                log.add(new Entry(call, fault, false, false, 0));
                exchange.close();
                return;
            }
            int refusedWith =
                    fault == Fault.ERROR_BEFORE
                            ? 500
                            : fault == Fault.CONFLICT ? 409 : fault == Fault.RATE_LIMIT ? 429 : 0;
            if (refusedWith != 0) {
                finish(exchange, call, fault, false, false, refusedWith, error("api_error", "x"));
                return;
            }
            Saved previous = keyed ? saved.get(call.key()) : null;
            if (previous != null) {
                if (!previous.parameters().equals(parameters)) {
                    finish(
                            exchange,
                            call,
                            fault,
                            false,
                            false,
                            400,
                            error("idempotency_error", "parameters_differ"));
                    return;
                }
                deliver(exchange, call, fault, false, true, previous.status(), previous.body());
                return;
            }
            Saved result = execute(call, target, parameters, form);
            if (fault == Fault.ERROR_AFTER)
                result = new Saved(parameters, 500, error("api_error", "after_execution"));
            if (keyed) saved.put(call.key(), result);
            deliver(exchange, call, fault, true, false, result.status(), result.body());
        } finally {
            if (keyed) running.remove(call.key());
        }
    }

    private Saved execute(Call call, Intent target, String parameters, Map<String, String> form) {
        if (target == null) {
            Intent created =
                    new Intent(
                            "pi_stub_" + sequence.incrementAndGet(),
                            call.trip() == null ? "unknown" : call.trip(),
                            Long.parseLong(form.get("amount")),
                            form.get("currency"),
                            // WW-118: an OVERTIME charge captures on confirmation.
                            "automatic".equals(form.get("capture_method")));
            intents.put(created.id, created);
            return new Saved(parameters, 200, created.json());
        }
        synchronized (target) {
            switch (call.operation()) {
                case CONFIRM -> {
                    if (!"requires_payment_method".equals(target.status))
                        return new Saved(
                                parameters,
                                400,
                                error("invalid_request_error", "unexpected_state"));
                    target.confirmations++;
                    if (declining || form.getOrDefault("payment_method", "").contains("Declined")) {
                        target.declined = true;
                        return new Saved(parameters, 402, error("card_error", "card_declined"));
                    }
                    target.declined = false;
                    target.status = target.automaticCapture ? "succeeded" : "requires_capture";
                }
                case CAPTURE -> {
                    // WW-118: the deposit of an unreturned vehicle is captured.
                    if (!"requires_capture".equals(target.status))
                        return new Saved(
                                parameters,
                                400,
                                error("invalid_request_error", "unexpected_state"));
                    target.status = "succeeded";
                }
                case CANCEL -> {
                    if ("canceled".equals(target.status))
                        return new Saved(
                                parameters,
                                400,
                                error("invalid_request_error", "unexpected_state"));
                    target.cancellations++;
                    target.status = "canceled";
                }
                default -> {}
            }
            return new Saved(parameters, 200, target.json());
        }
    }

    private void deliver(
            HttpExchange exchange,
            Call call,
            Fault fault,
            boolean executed,
            boolean replayed,
            int status,
            String body)
            throws IOException, InterruptedException {
        if (fault == Fault.DELAY_AFTER) Thread.sleep(delayMillis);
        if (fault == Fault.HOLD_AFTER) awaitRelease();
        if (fault == Fault.RESET_AFTER) {
            log.add(new Entry(call, fault, executed, replayed, 0));
            exchange.close();
            return;
        }
        finish(
                exchange,
                call,
                fault,
                executed,
                replayed,
                status,
                fault == Fault.MALFORMED ? "{\"id\":\"pi_" : body);
    }

    private void finish(
            HttpExchange exchange,
            Call call,
            Fault fault,
            boolean executed,
            boolean replayed,
            int status,
            String body)
            throws IOException {
        log.add(new Entry(call, fault, executed, replayed, status));
        answer(exchange, status, body, replayed);
    }

    private void awaitRelease() throws InterruptedException {
        if (!gate.await(60, TimeUnit.SECONDS))
            throw new IllegalStateException("The held Stripe answer was never released");
    }

    private static void answer(HttpExchange exchange, int status, String body, boolean replayed)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (replayed) exchange.getResponseHeaders().set("Idempotent-Replayed", "true");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String error(String type, String code) {
        return "{\"error\":{\"type\":\"" + type + "\",\"code\":\"" + code + "\"}}";
    }

    private static Map<String, String> form(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> values = new TreeMap<>();
        for (String pair : body.split("&")) {
            int equals = pair.indexOf('=');
            if (equals > 0)
                values.put(
                        URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
        }
        return values;
    }
}
