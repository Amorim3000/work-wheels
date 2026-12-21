package pt.ua.workwheels.billing.application;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.api.DepositRequest;
import pt.ua.workwheels.billing.api.HoldExecutionOutcome;
import pt.ua.workwheels.billing.api.HoldPreparation;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.billing.api.Settlement;
import pt.ua.workwheels.billing.api.TripEndFacts;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class DepositsContractIT {
    /** Stands for anything private in a provider answer: card details, messages, request ids. */
    private static final String CANARY = "CANARY-4242424242424242-req_private";

    private static final String SECRET_KEY = "sk_test_contract";

    private static final WireMockServer STRIPE_STUB;

    static {
        STRIPE_STUB = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        STRIPE_STUB.start();
    }

    @DynamicPropertySource
    static void stripeProperties(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.billing.stripe.secret-key", () -> SECRET_KEY);
        registry.add("work-wheels.billing.stripe.base-url", STRIPE_STUB::baseUrl);
        registry.add("work-wheels.billing.stub", () -> "true");
        registry.add("work-wheels.billing.stripe.max-concurrent-calls", () -> "1");
    }

    @Autowired private DepositsService deposits;
    @Autowired private Reconciler reconciler;
    @Autowired private Settlement settlement;
    @Autowired private JdbcClient jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private MeterRegistry meters;

    private UUID tripId;
    private UUID secondTripId;
    private final List<UUID> recoveryTripIds = new ArrayList<>();
    private UUID organizationId;
    private UUID departmentId;
    private TransactionTemplate tx;

    @BeforeEach
    void resetStripeStub() {
        STRIPE_STUB.resetAll();
    }

    @Test
    void holdLeaseIsExclusiveAndReleaseIntentIsIdempotentWithoutChangingFrozenHold() {
        initialize();
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");

        HoldPreparation first = inTenant(() -> deposits.prepareHold(request));
        HoldPreparation second =
                inTenant(() ->
                        deposits.prepareHold(
                                new DepositRequest(
                                        tripId, organizationId, departmentId, 9900, "USD")));
        ReleaseOutcome release =
                inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED));
        ReleaseOutcome repeated =
                inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED));
        HoldPreparation afterRelease = inTenant(() -> deposits.prepareHold(request));
        int[] counts =
                inTenant(() ->
                        new int[] {
                            jdbc.sql(
                                            "SELECT count(*)::int FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                    .param(tripId)
                                    .query(Integer.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT count(*)::int FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                    .param(tripId)
                                    .query(Integer.class)
                                    .single()
                        });
        long[] frozen =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT amount_cents, currency FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                .param(tripId)
                                .query((rs, row) ->
                                        new long[] {
                                            rs.getLong(1), rs.getString(2).equals("EUR") ? 1 : 0
                                        })
                                .single());
        UUID otherOrganization = UUID.randomUUID();
        int hidden =
                TenantContext.call(
                        TenantContext.Scope.of(otherOrganization),
                        () ->
                                tx.execute(status ->
                                        jdbc.sql(
                                                        "SELECT count(*)::int FROM ledger_entry WHERE trip_id=?")
                                                .param(tripId)
                                                .query(Integer.class)
                                                .single()));

        assertEquals(HoldPreparation.Outcome.NEW, first.outcome());
        assertNotNull(first.claim());
        assertEquals(HoldPreparation.Outcome.BUSY, second.outcome());
        assertEquals(ReleaseOutcome.QUEUED, release);
        assertEquals(ReleaseOutcome.ALREADY_QUEUED, repeated);
        assertEquals(HoldPreparation.Outcome.RELEASE_REQUESTED, afterRelease.outcome());
        assertArrayEquals(new int[] {1, 1}, counts);
        assertArrayEquals(new long[] {2500, 1}, frozen);
        assertEquals(0, hidden);
        assertThrows(
                DataAccessException.class,
                () ->
                        TenantContext.call(
                                TenantContext.Scope.of(otherOrganization),
                                () ->
                                        tx.execute(status ->
                                                jdbc.sql(
                                                                "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key,"
                                                                        + " amount_cents, currency, payment_method_ref, status)"
                                                                        + " VALUES (?, ?, ?, ?, 'DEPOSIT_CAPTURE', ?, 1000, 'EUR', 'pm_test', 'PENDING')")
                                                        .params(
                                                                UUID.randomUUID(),
                                                                organizationId,
                                                                departmentId,
                                                                tripId,
                                                                "cross-tenant-" + UUID.randomUUID())
                                                        .update())));
    }

    @Test
    void releaseWithoutHoldIsReportedAsAnomalyOutcomeAndDoesNotInsertRows() {
        initialize();

        ReleaseOutcome outcome =
                inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED));
        int count =
                inTenant(() ->
                        jdbc.sql("SELECT count(*)::int FROM ledger_entry WHERE trip_id=?")
                                .param(tripId)
                                .query(Integer.class)
                                .single());

        assertEquals(ReleaseOutcome.NOTHING_HELD, outcome);
        assertEquals(0, count);
    }

    @Test
    void tripEndSettlementQueuesOneDatabaseIntentWithoutCallingStripe() {
        initialize();
        inTenant(() -> {
            jdbc.sql(
                            "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key,"
                                    + " amount_cents, currency, payment_method_ref, status, provider_ref, provider_status)"
                                    + " VALUES (?, ?, ?, ?, 'DEPOSIT_HOLD', ?, 2500, 'EUR', 'pm_test', 'SUCCEEDED', 'pi_settlement', 'requires_capture')")
                    .params(
                            UUID.randomUUID(),
                            organizationId,
                            departmentId,
                            tripId,
                            "trip:" + tripId + ":DEPOSIT_HOLD")
                    .update();
            return null;
        });

        ReleaseOutcome[] outcomes =
                inTenant(() -> {
                    TripEndFacts facts =
                            new TripEndFacts(
                                    tripId,
                                    organizationId,
                                    departmentId,
                                    Instant.now(),
                                    Instant.now(),
                                    60,
                                    null,
                                    false,
                                    null);
                    return new ReleaseOutcome[] {
                        settlement.onTripEnded(facts), settlement.onTripEnded(facts)
                    };
                });
        String releaseStatus =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                .param(tripId)
                                .query(String.class)
                                .single());

        assertArrayEquals(
                new ReleaseOutcome[] {ReleaseOutcome.QUEUED, ReleaseOutcome.ALREADY_QUEUED},
                outcomes);
        assertEquals("PENDING", releaseStatus);
        STRIPE_STUB.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void releaseDoesNotChangeFailedOrClosedHold() {
        initialize();
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        inTenant(() -> deposits.prepareHold(request));

        String[] statuses = {"FAILED", "CLOSED"};
        for (String status : statuses) {
            inTenant(() -> {
                jdbc.sql("UPDATE ledger_entry SET status=? WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                        .params(status, tripId)
                        .update();
                return null;
            });
            assertEquals(
                    ReleaseOutcome.NOTHING_HELD,
                    inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED)));
        }

        String[] rows =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT kind, status FROM ledger_entry WHERE trip_id=? ORDER BY kind")
                                .param(tripId)
                                .query((rs, row) -> rs.getString(1) + ":" + rs.getString(2))
                                .list()
                                .toArray(String[]::new));
        assertArrayEquals(new String[] {"DEPOSIT_HOLD:CLOSED"}, rows);
    }

    @Test
    void reconcilerClosesExpiredHoldWithNoProviderIntentWithoutCallingStripe() {
        initialize();
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        inTenant(() -> deposits.prepareHold(request));
        inTenant(() -> {
            jdbc.sql(
                            "UPDATE ledger_entry SET created_at=now() - interval '25 hours', lease_owner=NULL, lease_until=NULL"
                                    + " WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                    .param(tripId)
                    .update();
            return null;
        });
        inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.BOOKING_RELEASED));

        reconciler.runOnce();

        String[] statuses =
                inTenant(() ->
                        new String[] {
                            jdbc.sql(
                                            "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single()
                        });

        assertArrayEquals(new String[] {"CLOSED", "CLOSED"}, statuses);
        STRIPE_STUB.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void providerRateLimitKeepsTheHoldPendingAndRecordsOnlyTheRateLimitOutcome() {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                aResponse()
                                        .withStatus(429)
                                        .withBody("provider-private-rate-limit-detail")));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));
        double rateLimitedBefore =
                meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                        .count();
        long http429Before =
                meters.timer(
                                "workwheels.billing.stripe.calls",
                                "operation",
                                "create",
                                "outcome",
                                "HTTP_429")
                        .count();

        HoldExecutionOutcome outcome =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));
        String[] persisted =
                inTenant(() ->
                        new String[] {
                            jdbc.sql(
                                            "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT count(*)::text FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single()
                        });

        assertEquals(HoldExecutionOutcome.PENDING, outcome);
        assertArrayEquals(new String[] {"PENDING", "0"}, persisted);
        assertEquals(
                rateLimitedBefore + 1.0,
                meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                        .count());
        assertEquals(
                http429Before + 1,
                meters.timer(
                                "workwheels.billing.stripe.calls",
                                "operation",
                                "create",
                                "outcome",
                                "HTTP_429")
                        .count());
        STRIPE_STUB.verify(1, postRequestedFor(urlEqualTo("/v1/payment_intents")));
    }

    @Test
    void stripeBulkheadBoundsConcurrentCallsAndLeavesTheContendingHoldRetryable() throws Exception {
        initialize();
        secondTripId = UUID.randomUUID();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                                "{\"id\":\"pi_bulkhead\",\"status\":\"requires_payment_method\",\"amount\":2500}")
                                        .withFixedDelay(500)));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_bulkhead/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_bulkhead\",\"status\":\"requires_capture\",\"amount\":2500}")));
        HoldPreparation first =
                inTenant(() ->
                        deposits.prepareHold(
                                new DepositRequest(
                                        tripId, organizationId, departmentId, 2500, "EUR")));
        HoldPreparation second =
                inTenant(() ->
                        deposits.prepareHold(
                                new DepositRequest(
                                        secondTripId, organizationId, departmentId, 2500, "EUR")));
        double rateLimitedBefore =
                meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                        .count();
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            Future<HoldExecutionOutcome> firstExecution =
                    callers.submit(() -> executeAt(start, organizationId, first));
            Future<HoldExecutionOutcome> secondExecution =
                    callers.submit(() -> executeAt(start, organizationId, second));
            String[] outcomes = {
                firstExecution.get(10, TimeUnit.SECONDS).name(),
                secondExecution.get(10, TimeUnit.SECONDS).name()
            };

            assertArrayEquals(
                    new String[] {"PENDING", "SUCCEEDED"},
                    java.util.Arrays.stream(outcomes).sorted().toArray(String[]::new));
            assertEquals(
                    rateLimitedBefore + 1,
                    meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                            .count());
            STRIPE_STUB.verify(1, postRequestedFor(urlEqualTo("/v1/payment_intents")));
            STRIPE_STUB.verify(
                    1, postRequestedFor(urlEqualTo("/v1/payment_intents/pi_bulkhead/confirm")));
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void confirmAmountMismatchLeavesHoldPending() {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_amount\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_amount/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_amount\",\"status\":\"requires_capture\",\"amount\":2400}")));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));

        HoldExecutionOutcome outcome =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));
        String holdStatus =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                .param(tripId)
                                .query(String.class)
                                .single());

        assertEquals(HoldExecutionOutcome.PENDING, outcome);
        assertEquals("PENDING", holdStatus);
    }

    @Test
    void retrieveAmountMismatchDoesNotConfirmTheHold() {
        initialize();
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));
        inTenant(() -> {
            jdbc.sql(
                            "UPDATE ledger_entry SET provider_ref='pi_retrieve_amount', provider_status='requires_payment_method'"
                                    + " WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                    .param(tripId)
                    .update();
            return null;
        });
        STRIPE_STUB.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_retrieve_amount"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_retrieve_amount\",\"status\":\"requires_payment_method\",\"amount\":2400}")));

        HoldExecutionOutcome outcome =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));

        assertEquals(HoldExecutionOutcome.PENDING, outcome);
        STRIPE_STUB.verify(
                0, postRequestedFor(urlEqualTo("/v1/payment_intents/pi_retrieve_amount/confirm")));
    }

    @Test
    void simultaneousHoldPreparationCreatesOneLedgerRowAndOneLease() throws Exception {
        initialize();
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        ExecutorService callers = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            Future<HoldPreparation> first = callers.submit(() -> prepareAfter(barrier, request));
            Future<HoldPreparation> second = callers.submit(() -> prepareAfter(barrier, request));
            HoldPreparation[] results = {
                first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)
            };
            long claims = java.util.Arrays.stream(results).filter(r -> r.claim() != null).count();
            long holds =
                    inTenant(() ->
                            jdbc.sql(
                                            "SELECT count(*) FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                    .param(tripId)
                                    .query(Long.class)
                                    .single());

            assertEquals(1, claims);
            assertEquals(1, holds);
            assertTrue(
                    java.util.Arrays.stream(results)
                            .allMatch(r ->
                                    r.outcome() == HoldPreparation.Outcome.NEW
                                            || r.outcome() == HoldPreparation.Outcome.BUSY));
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void lostCreateResponseRetriesWithTheSameKeyAndKeepsOneHoldRow() {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .inScenario("create retry")
                        .whenScenarioStateIs(Scenario.STARTED)
                        .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                        .willSetStateTo("provider recovered"));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .inScenario("create retry")
                        .whenScenarioStateIs("provider recovered")
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_create_retry\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_create_retry/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_create_retry\",\"status\":\"requires_capture\",\"amount\":2500}")));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");

        HoldPreparation first = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome firstExecution =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(first.claim()));
        HoldPreparation retry = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome retryExecution =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(retry.claim()));
        int holds =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT count(*)::int FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                .param(tripId)
                                .query(Integer.class)
                                .single());

        assertEquals(HoldPreparation.Outcome.NEW, first.outcome());
        assertEquals(HoldExecutionOutcome.PENDING, firstExecution);
        assertEquals(HoldPreparation.Outcome.NEW, retry.outcome());
        assertEquals(HoldExecutionOutcome.SUCCEEDED, retryExecution);
        assertEquals(1, holds);
        STRIPE_STUB.verify(
                2,
                postRequestedFor(urlEqualTo("/v1/payment_intents"))
                        .withHeader(
                                "Idempotency-Key",
                                equalTo("trip:" + tripId + ":DEPOSIT_HOLD/create")));
    }

    @Test
    void lostConfirmResponseRetrievesAndRetriesTheSamePaymentIntent() {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_confirm_retry\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_confirm_retry"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_confirm_retry\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_confirm_retry/confirm"))
                        .inScenario("confirm response lost")
                        .whenScenarioStateIs(Scenario.STARTED)
                        .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                        .willSetStateTo("provider recovered"));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_confirm_retry/confirm"))
                        .inScenario("confirm response lost")
                        .whenScenarioStateIs("provider recovered")
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_confirm_retry\",\"status\":\"requires_capture\",\"amount\":2500}")));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");

        HoldPreparation initial = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome first =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(initial.claim()));
        HoldPreparation retry = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome recovered =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(retry.claim()));
        String[] ledger =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status, provider_ref, count(*) OVER ()::text FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                .param(tripId)
                                .query((rs, row) ->
                                        new String[] {
                                            rs.getString(1), rs.getString(2), rs.getString(3)
                                        })
                                .single());

        assertEquals(HoldPreparation.Outcome.NEW, initial.outcome());
        assertEquals(HoldExecutionOutcome.PENDING, first);
        assertEquals(HoldPreparation.Outcome.RESUMED, retry.outcome());
        assertEquals(HoldExecutionOutcome.SUCCEEDED, recovered);
        assertArrayEquals(new String[] {"SUCCEEDED", "pi_confirm_retry", "1"}, ledger);
        STRIPE_STUB.verify(1, postRequestedFor(urlEqualTo("/v1/payment_intents")));
        STRIPE_STUB.verify(1, getRequestedFor(urlEqualTo("/v1/payment_intents/pi_confirm_retry")));
        STRIPE_STUB.verify(
                2,
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_confirm_retry/confirm"))
                        .withHeader(
                                "Idempotency-Key",
                                equalTo("trip:" + tripId + ":DEPOSIT_HOLD/confirm")));
    }

    @Test
    void fiftyHoldsRecoverCreateAndConfirmFailuresWithoutDuplicateLedgerRows() {
        initialize();
        List<UUID> tripIds = new ArrayList<>();

        for (int attempt = 0; attempt < 50; attempt++) {
            UUID currentTrip = UUID.randomUUID();
            recoveryTripIds.add(currentTrip);
            tripIds.add(currentTrip);
            String intentId = "pi_soak_" + attempt;
            STRIPE_STUB.resetAll();
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents"))
                            .inScenario("create retry " + attempt)
                            .whenScenarioStateIs(Scenario.STARTED)
                            .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                            .willSetStateTo("created"));
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents"))
                            .inScenario("create retry " + attempt)
                            .whenScenarioStateIs("created")
                            .willReturn(
                                    okJson(
                                            "{\"id\":\""
                                                    + intentId
                                                    + "\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
            STRIPE_STUB.stubFor(
                    get(urlEqualTo("/v1/payment_intents/" + intentId))
                            .willReturn(
                                    okJson(
                                            "{\"id\":\""
                                                    + intentId
                                                    + "\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents/" + intentId + "/confirm"))
                            .inScenario("confirm retry " + attempt)
                            .whenScenarioStateIs(Scenario.STARTED)
                            .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                            .willSetStateTo("confirmed"));
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents/" + intentId + "/confirm"))
                            .inScenario("confirm retry " + attempt)
                            .whenScenarioStateIs("confirmed")
                            .willReturn(
                                    okJson(
                                            "{\"id\":\""
                                                    + intentId
                                                    + "\",\"status\":\"requires_capture\",\"amount\":2500}")));

            DepositRequest request =
                    new DepositRequest(currentTrip, organizationId, departmentId, 2500, "EUR");
            HoldPreparation initial = inTenant(() -> deposits.prepareHold(request));
            HoldExecutionOutcome createFailed =
                    TenantContext.call(
                            TenantContext.Scope.of(organizationId),
                            () -> deposits.executeHold(initial.claim()));
            HoldPreparation createRetry = inTenant(() -> deposits.prepareHold(request));
            HoldExecutionOutcome confirmFailed =
                    TenantContext.call(
                            TenantContext.Scope.of(organizationId),
                            () -> deposits.executeHold(createRetry.claim()));
            HoldPreparation confirmRetry = inTenant(() -> deposits.prepareHold(request));
            HoldExecutionOutcome confirmed =
                    TenantContext.call(
                            TenantContext.Scope.of(organizationId),
                            () -> deposits.executeHold(confirmRetry.claim()));

            assertEquals(HoldExecutionOutcome.PENDING, createFailed, "create attempt " + attempt);
            assertEquals(HoldExecutionOutcome.PENDING, confirmFailed, "confirm attempt " + attempt);
            assertEquals(HoldExecutionOutcome.SUCCEEDED, confirmed, "retry " + attempt);
            STRIPE_STUB.verify(
                    2,
                    postRequestedFor(urlEqualTo("/v1/payment_intents"))
                            .withHeader(
                                    "Idempotency-Key",
                                    equalTo("trip:" + currentTrip + ":DEPOSIT_HOLD/create")));
            STRIPE_STUB.verify(
                    2,
                    postRequestedFor(urlEqualTo("/v1/payment_intents/" + intentId + "/confirm"))
                            .withHeader(
                                    "Idempotency-Key",
                                    equalTo("trip:" + currentTrip + ":DEPOSIT_HOLD/confirm")));
        }

        long[] ledgerCounts =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT count(*)::text, count(*) FILTER (WHERE status='SUCCEEDED')::text FROM ledger_entry WHERE kind='DEPOSIT_HOLD' AND trip_id IN (:tripIds)")
                                .param("tripIds", tripIds)
                                .query((rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)})
                                .single());
        assertArrayEquals(new long[] {50L, 50L}, ledgerCounts);
    }

    @Test
    void acceptedHoldAndReleaseReconciliationUseStableProviderKeysAndClearFunds() {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_contract\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_contract/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_contract\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_contract"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_contract\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_contract/cancel"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_contract\",\"status\":\"canceled\",\"amount\":2500}")));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");

        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome execution =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));
        ReleaseOutcome release =
                inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED));
        reconciler.runOnce();
        String[] statuses =
                inTenant(() ->
                        new String[] {
                            jdbc.sql(
                                            "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single()
                        });

        assertEquals(HoldPreparation.Outcome.NEW, preparation.outcome());
        assertEquals(HoldExecutionOutcome.SUCCEEDED, execution);
        assertEquals(ReleaseOutcome.QUEUED, release);
        assertArrayEquals(new String[] {"SUCCEEDED", "SUCCEEDED"}, statuses);
        STRIPE_STUB.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents"))
                        .withHeader(
                                "Idempotency-Key",
                                equalTo("trip:" + tripId + ":DEPOSIT_HOLD/create")));
        STRIPE_STUB.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_contract/confirm"))
                        .withHeader(
                                "Idempotency-Key",
                                equalTo("trip:" + tripId + ":DEPOSIT_HOLD/confirm")));
        STRIPE_STUB.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_contract/cancel"))
                        .withHeader(
                                "Idempotency-Key", equalTo("trip:" + tripId + ":DEPOSIT_RELEASE")));
    }

    @Test
    void failedReleaseIsRetriedWithTheSameKeyUntilTheLedgerIsSettled() {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_retry\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_retry/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_retry\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_retry"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_retry\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_retry/cancel"))
                        .inScenario("release retry")
                        .whenScenarioStateIs(Scenario.STARTED)
                        .willReturn(serverError())
                        .willSetStateTo("provider recovered"));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_retry/cancel"))
                        .inScenario("release retry")
                        .whenScenarioStateIs("provider recovered")
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_retry\",\"status\":\"canceled\",\"amount\":2500}")));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");

        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome execution =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));
        ReleaseOutcome release =
                inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED));
        TenantContext.call(
                TenantContext.Scope.of(organizationId),
                () -> {
                    reconciler.runOnce();
                    return null;
                });
        String pending =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                .param(tripId)
                                .query(String.class)
                                .single());
        reconciler.runOnce();
        String settled =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                .param(tripId)
                                .query(String.class)
                                .single());

        assertEquals(HoldExecutionOutcome.SUCCEEDED, execution);
        assertEquals(ReleaseOutcome.QUEUED, release);
        assertEquals("PENDING", pending);
        STRIPE_STUB.verify(
                2,
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_retry/cancel"))
                        .withHeader(
                                "Idempotency-Key", equalTo("trip:" + tripId + ":DEPOSIT_RELEASE")));
        assertEquals("SUCCEEDED", settled);
    }

    @Test
    void simultaneousReconcilerWorkersExecuteOneProviderCancellation() throws Exception {
        initialize();
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_worker_race\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_worker_race/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_worker_race\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_worker_race"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_worker_race\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_worker_race/cancel"))
                        .willReturn(
                                okJson(
                                                "{\"id\":\"pi_worker_race\",\"status\":\"canceled\",\"amount\":2500}")
                                        .withFixedDelay(500)));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));
        HoldExecutionOutcome held =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));
        inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED));
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = workers.submit(() -> runReconcilerAt(start));
            Future<?> second = workers.submit(() -> runReconcilerAt(start));
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
        }
        String releaseStatus =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                .param(tripId)
                                .query(String.class)
                                .single());

        assertEquals(HoldExecutionOutcome.SUCCEEDED, held);
        assertEquals("SUCCEEDED", releaseStatus);
        STRIPE_STUB.verify(
                1,
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_worker_race/cancel"))
                        .withHeader(
                                "Idempotency-Key", equalTo("trip:" + tripId + ":DEPOSIT_RELEASE")));
    }

    /** T051: the oldest pending entry's age is what an alert on stuck payments watches. */
    @Test
    void pendingAgeGaugeReportsAtLeastTheAgeOfAPendingHold() {
        initialize();
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        inTenant(() -> deposits.prepareHold(request));
        TenantContext.system(() ->
                tx.execute(status ->
                        jdbc.sql(
                                        "UPDATE ledger_entry SET created_at=now() - interval '2 hours', lease_owner=NULL, lease_until=NULL WHERE trip_id=?")
                                .param(tripId)
                                .update()));

        reconciler.runOnce();

        double age = meters.get("workwheels.billing.pending.oldest_age").gauge().value();
        assertTrue(age >= 7200, "oldest pending age " + age + " covers the two-hour-old hold");
        assertEquals(
                "PENDING",
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                                .param(tripId)
                                .query(String.class)
                                .single()),
                "a hold younger than a day is not swept");
        STRIPE_STUB.verify(0, anyRequestedFor(anyUrl()));
    }

    /** T016: more than two reconciler workers; the lease, not luck, decides each cancellation. */
    @Test
    void sixReconcilerWorkersCancelEachOfTwelveHoldsExactlyOnce() throws Exception {
        initialize();
        int trips = 12;
        int workerCount = 6;
        List<UUID> organizations = List.of(organizationId, UUID.randomUUID(), UUID.randomUUID());
        List<UUID> tripIds = new ArrayList<>();
        for (int i = 0; i < trips; i++) {
            UUID trip = UUID.randomUUID();
            UUID organization = organizations.get(i % organizations.size());
            recoveryTripIds.add(trip);
            tripIds.add(trip);
            String intent = "pi_workers_" + i;
            String body = "{\"id\":\"" + intent + "\",\"status\":\"%s\",\"amount\":2500}";
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents"))
                            .withHeader(
                                    "Idempotency-Key",
                                    equalTo("trip:" + trip + ":DEPOSIT_HOLD/create"))
                            .willReturn(okJson(body.formatted("requires_payment_method"))));
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents/" + intent + "/confirm"))
                            .willReturn(okJson(body.formatted("requires_capture"))));
            STRIPE_STUB.stubFor(
                    get(urlEqualTo("/v1/payment_intents/" + intent))
                            .willReturn(okJson(body.formatted("requires_capture"))));
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents/" + intent + "/cancel"))
                            .willReturn(okJson(body.formatted("canceled")).withFixedDelay(100)));
            DepositRequest request =
                    new DepositRequest(trip, organization, departmentId, 2500, "EUR");
            HoldExecutionOutcome held =
                    TenantContext.call(
                            TenantContext.Scope.of(organization),
                            () -> {
                                HoldPreparation preparation =
                                        tx.execute(status -> deposits.prepareHold(request));
                                return deposits.executeHold(preparation.claim());
                            });
            assertEquals(HoldExecutionOutcome.SUCCEEDED, held, "hold " + i);
            assertEquals(
                    ReleaseOutcome.QUEUED,
                    TenantContext.call(
                            TenantContext.Scope.of(organization),
                            () ->
                                    tx.execute(status ->
                                            deposits.requestRelease(
                                                    trip, ReleaseReason.TRIP_ENDED))));
        }

        CyclicBarrier start = new CyclicBarrier(workerCount);
        ExecutorService workers = Executors.newFixedThreadPool(workerCount);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        try {
            List<Future<?>> running = new ArrayList<>();
            for (int w = 0; w < workerCount; w++)
                running.add(
                        workers.submit(() -> {
                            runReconcilerAt(start);
                            while (System.nanoTime() < deadline && pendingReleases(tripIds) > 0)
                                reconciler.runOnce();
                        }));
            for (Future<?> worker : running) worker.get(90, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
        }

        assertEquals(0, pendingReleases(tripIds), "every release settles");
        long[] rows =
                TenantContext.system(() ->
                        tx.execute(status ->
                                jdbc.sql(
                                                "SELECT count(*) FILTER (WHERE kind='DEPOSIT_RELEASE' AND status='SUCCEEDED'), count(*) FILTER (WHERE kind='DEPOSIT_RELEASE'), count(*) FILTER (WHERE kind='DEPOSIT_HOLD') FROM ledger_entry WHERE trip_id IN (:trips)")
                                        .param("trips", tripIds)
                                        .query((rs, row) ->
                                                new long[] {
                                                    rs.getLong(1), rs.getLong(2), rs.getLong(3)
                                                })
                                        .single()));
        assertArrayEquals(new long[] {trips, trips, trips}, rows);
        for (int i = 0; i < trips; i++)
            STRIPE_STUB.verify(
                    1,
                    postRequestedFor(urlEqualTo("/v1/payment_intents/pi_workers_" + i + "/cancel"))
                            .withHeader(
                                    "Idempotency-Key",
                                    equalTo("trip:" + tripIds.get(i) + ":DEPOSIT_RELEASE")));
    }

    private long pendingReleases(List<UUID> tripIds) {
        Long pending =
                TenantContext.system(() ->
                        tx.execute(status ->
                                jdbc.sql(
                                                "SELECT count(*) FROM ledger_entry WHERE kind='DEPOSIT_RELEASE' AND status='PENDING' AND trip_id IN (:trips)")
                                        .param("trips", tripIds)
                                        .query(Long.class)
                                        .single()));
        return pending == null ? -1 : pending;
    }

    @AfterEach
    void cleanup() {
        if (tripId == null) return;
        TransactionTemplate transaction = tx == null ? new TransactionTemplate(transactions) : tx;
        TenantContext.system(() -> {
            transaction.executeWithoutResult(status ->
                    jdbc.sql("DELETE FROM ledger_entry WHERE trip_id=?").param(tripId).update());
            if (secondTripId != null) {
                transaction.executeWithoutResult(status ->
                        jdbc.sql("DELETE FROM ledger_entry WHERE trip_id=?")
                                .param(secondTripId)
                                .update());
            }
            if (!recoveryTripIds.isEmpty()) {
                transaction.executeWithoutResult(status ->
                        jdbc.sql("DELETE FROM ledger_entry WHERE trip_id IN (:tripIds)")
                                .param("tripIds", recoveryTripIds)
                                .update());
            }
            return null;
        });
        secondTripId = null;
        recoveryTripIds.clear();
    }

    private static String stripeError(String type, String code) {
        return "{\"error\":{\"type\":\""
                + type
                + "\",\"code\":\""
                + code
                + "\",\"message\":\"Card "
                + CANARY
                + " for key "
                + SECRET_KEY
                + "\",\"request_log_url\":\"https://dashboard.stripe.com/logs/"
                + CANARY
                + "\"}}";
    }

    private static final String CREATED =
            "{\"id\":\"pi_redaction\",\"status\":\"requires_payment_method\",\"amount\":2500}";

    /**
     * Contract stripe-usage-and-test-layers.md (security): provider messages are stored redacted,
     * the secret key is never logged. Each row returns a private text the system must not keep.
     */
    static Stream<Arguments> providerFailures() {
        return Stream.of(
                Arguments.of(
                        "create 400 invalid request",
                        aResponse()
                                .withStatus(400)
                                .withBody(
                                        stripeError("invalid_request_error", "parameter_invalid")),
                        null,
                        null,
                        HoldExecutionOutcome.PENDING),
                Arguments.of(
                        "create 401 key rejected",
                        aResponse()
                                .withStatus(401)
                                .withBody(stripeError("authentication_error", "api_key_invalid")),
                        null,
                        null,
                        HoldExecutionOutcome.PENDING),
                Arguments.of(
                        "create 402 card declined",
                        aResponse()
                                .withStatus(402)
                                .withBody(stripeError("card_error", "card_declined")),
                        null,
                        null,
                        HoldExecutionOutcome.REFUSED),
                Arguments.of(
                        "create 429 rate limited",
                        aResponse()
                                .withStatus(429)
                                .withBody(stripeError("rate_limit_error", "rate_limit")),
                        null,
                        null,
                        HoldExecutionOutcome.PENDING),
                Arguments.of(
                        "create 500 provider error",
                        aResponse().withStatus(500).withBody(stripeError("api_error", "internal")),
                        null,
                        null,
                        HoldExecutionOutcome.UNRESOLVED),
                Arguments.of(
                        "create 200 with an unknown status",
                        okJson(
                                "{\"id\":\"pi_redaction\",\"status\":\""
                                        + CANARY
                                        + "\",\"amount\":2500}"),
                        null,
                        null,
                        HoldExecutionOutcome.PENDING),
                Arguments.of(
                        "confirm 402 card declined",
                        okJson(CREATED),
                        aResponse()
                                .withStatus(402)
                                .withBody(stripeError("card_error", "card_declined")),
                        null,
                        HoldExecutionOutcome.REFUSED),
                Arguments.of(
                        "confirm 500, then retrieve 500",
                        okJson(CREATED),
                        aResponse().withStatus(500).withBody(stripeError("api_error", "internal")),
                        aResponse().withStatus(500).withBody(stripeError("api_error", "internal")),
                        HoldExecutionOutcome.PENDING));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("providerFailures")
    void providerFailureTextIsNeverStoredLoggedOrUsedAsAMetricTag(
            String name,
            com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder create,
            com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder confirm,
            com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder retrieve,
            HoldExecutionOutcome expected,
            CapturedOutput output) {
        initialize();
        STRIPE_STUB.stubFor(post(urlEqualTo("/v1/payment_intents")).willReturn(create));
        if (confirm != null)
            STRIPE_STUB.stubFor(
                    post(urlEqualTo("/v1/payment_intents/pi_redaction/confirm"))
                            .willReturn(confirm));
        if (retrieve != null)
            STRIPE_STUB.stubFor(
                    get(urlEqualTo("/v1/payment_intents/pi_redaction")).willReturn(retrieve));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));

        HoldExecutionOutcome outcome =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim()));

        assertEquals(expected, outcome, name);
        assertNothingPrivateKept(output);
    }

    @Test
    void releaseFailureTextIsNeverStoredOrLogged(CapturedOutput output) {
        initialize();
        STRIPE_STUB.stubFor(post(urlEqualTo("/v1/payment_intents")).willReturn(okJson(CREATED)));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_redaction/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_redaction\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_redaction"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_redaction\",\"status\":\"requires_capture\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_redaction/cancel"))
                        .willReturn(
                                aResponse()
                                        .withStatus(500)
                                        .withBody(stripeError("api_error", "internal"))));
        DepositRequest request =
                new DepositRequest(tripId, organizationId, departmentId, 2500, "EUR");
        HoldPreparation preparation = inTenant(() -> deposits.prepareHold(request));
        assertEquals(
                HoldExecutionOutcome.SUCCEEDED,
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () -> deposits.executeHold(preparation.claim())));
        assertEquals(
                ReleaseOutcome.QUEUED,
                inTenant(() -> deposits.requestRelease(tripId, ReleaseReason.TRIP_ENDED)));

        reconciler.runOnce();

        STRIPE_STUB.verify(
                1, postRequestedFor(urlEqualTo("/v1/payment_intents/pi_redaction/cancel")));
        assertEquals(
                "PENDING",
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                .param(tripId)
                                .query(String.class)
                                .single()));
        assertNothingPrivateKept(output);
    }

    /** The ledger rows, the log and every billing meter tag: nowhere private text could stay. */
    private void assertNothingPrivateKept(CapturedOutput output) {
        List<String> rows =
                inTenant(() ->
                        jdbc.sql("SELECT row_to_json(l)::text FROM ledger_entry l WHERE trip_id=?")
                                .param(tripId)
                                .query(String.class)
                                .list());
        assertFalse(rows.isEmpty(), "the ledger rows under test exist");
        for (String row : rows) {
            assertFalse(row.contains(CANARY), "ledger keeps provider text: " + row);
            assertFalse(row.contains(SECRET_KEY), "ledger keeps the secret key");
        }
        List<String> providerStatuses =
                inTenant(() ->
                        jdbc.sql(
                                        "SELECT provider_status FROM ledger_entry WHERE trip_id=? AND provider_status IS NOT NULL")
                                .param(tripId)
                                .query(String.class)
                                .list());
        assertTrue(
                List.of(
                                "requires_payment_method",
                                "requires_confirmation",
                                "requires_action",
                                "processing",
                                "requires_capture",
                                "canceled",
                                "succeeded",
                                "refused")
                        .containsAll(providerStatuses),
                "provider_status is a known code only: " + providerStatuses);
        assertFalse(output.getAll().contains(CANARY), "provider text was logged");
        assertFalse(output.getAll().contains(SECRET_KEY), "the secret key was logged");
        meters.getMeters().stream()
                .filter(meter -> meter.getId().getName().startsWith("workwheels.billing"))
                .flatMap(meter -> meter.getId().getTags().stream())
                .forEach(tag ->
                        assertFalse(
                                tag.getValue().contains(CANARY)
                                        || tag.getValue().contains(SECRET_KEY),
                                "meter tag carries provider text: " + tag));
    }

    private void initialize() {
        if (tripId != null) return;
        tripId = UUID.randomUUID();
        organizationId = UUID.randomUUID();
        departmentId = UUID.randomUUID();
        tx = new TransactionTemplate(transactions);
    }

    private <T> T inTenant(Supplier<T> operation) {
        return TenantContext.call(
                TenantContext.Scope.of(organizationId),
                () -> tx.execute(status -> operation.get()));
    }

    private HoldPreparation prepareAfter(CyclicBarrier barrier, DepositRequest request)
            throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        return inTenant(() -> deposits.prepareHold(request));
    }

    private HoldExecutionOutcome executeAt(
            CyclicBarrier barrier, UUID tenantId, HoldPreparation preparation) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        return TenantContext.call(
                TenantContext.Scope.of(tenantId), () -> deposits.executeHold(preparation.claim()));
    }

    private void runReconcilerAt(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
            reconciler.runOnce();
        } catch (Exception e) {
            throw new IllegalStateException("reconciler race failed", e);
        }
    }
}
