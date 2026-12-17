package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import pt.ua.workwheels.billing.api.DepositRequest;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.HoldClaim;
import pt.ua.workwheels.billing.api.HoldExecutionOutcome;
import pt.ua.workwheels.billing.api.HoldPreparation;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.billing.domain.ReleaseSettlement;

@Service
public class DepositsService implements Deposits {
    private record Hold(
            UUID id,
            UUID tripId,
            UUID organizationId,
            UUID departmentId,
            long amount,
            String currency,
            String paymentMethod,
            String status,
            String providerRef,
            String key,
            UUID leaseOwner,
            Timestamp leaseUntil,
            Timestamp createdAt) {}

    private record ReleaseWork(Hold hold, UUID releaseId, String releaseKey) {}

    private final JdbcClient jdbc;
    private final Clock clock;
    private final StripeClient stripe;
    private final String paymentMethod;
    private final Duration leaseDuration;
    private final Semaphore bulkhead;
    private final MeterRegistry meters;
    private final TransactionTemplate tx;

    public DepositsService(
            JdbcClient jdbc,
            Clock clock,
            StripeClient stripe,
            PlatformTransactionManager transactions,
            @Value("${workwheels.billing.stripe.payment-method-id:pm_card_visa}")
                    String paymentMethod,
            @Value("${workwheels.billing.lease:PT30S}") Duration leaseDuration,
            @Value("${workwheels.billing.bulkhead:4}") int bulkheadSize,
            MeterRegistry meters) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.stripe = stripe;
        this.paymentMethod = paymentMethod;
        this.leaseDuration = leaseDuration;
        this.bulkhead = new Semaphore(Math.max(1, bulkheadSize));
        this.meters = meters;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public HoldPreparation prepareHold(DepositRequest request) {
        UUID tripId = request.tripId();
        boolean releaseExists =
                Boolean.TRUE.equals(
                        jdbc.sql(
                                        "SELECT EXISTS(SELECT 1 FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE')")
                                .param(tripId)
                                .query(Boolean.class)
                                .single());
        if (releaseExists)
            return new HoldPreparation(HoldPreparation.Outcome.RELEASE_REQUESTED, null);
        jdbc.sql(
                        "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status) VALUES (:id,:org,:dept,:trip,'DEPOSIT_HOLD',:key,:amount,:currency,:method,'PENDING') ON CONFLICT (trip_id, kind) DO NOTHING")
                .param("id", UUID.randomUUID())
                .param("org", request.organizationId())
                .param("dept", request.departmentId())
                .param("trip", tripId)
                .param("key", "trip:" + tripId + ":DEPOSIT_HOLD")
                .param("amount", request.amountCents())
                .param("currency", request.currency())
                .param("method", paymentMethod)
                .update();
        Hold hold = hold(tripId);
        if (hold == null) throw new IllegalStateException("hold insert was not visible");
        if (!"PENDING".equals(hold.status())) {
            return new HoldPreparation(
                    switch (hold.status()) {
                        case "SUCCEEDED" -> HoldPreparation.Outcome.ALREADY_SUCCEEDED;
                        case "FAILED" -> HoldPreparation.Outcome.ALREADY_FAILED;
                        default -> HoldPreparation.Outcome.ALREADY_CLOSED;
                    },
                    null);
        }
        UUID owner = UUID.randomUUID();
        int claimed =
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_owner=:owner, lease_until=:until, attempts=attempts+1 WHERE id=:id AND status='PENDING' AND (lease_until IS NULL OR lease_until <= :now)")
                        .param("owner", owner)
                        .param("until", Timestamp.from(clock.instant().plus(leaseDuration)))
                        .param("now", Timestamp.from(clock.instant()))
                        .param("id", hold.id())
                        .update();
        if (claimed == 0) return new HoldPreparation(HoldPreparation.Outcome.BUSY, null);
        return new HoldPreparation(
                hold.providerRef() == null
                        ? HoldPreparation.Outcome.NEW
                        : HoldPreparation.Outcome.RESUMED,
                new HoldClaim(hold.id(), owner));
    }

    @Override
    public HoldExecutionOutcome executeHold(HoldClaim claim) {
        Hold hold = tx.execute(status -> holdById(claim.entryId()));
        if (hold == null
                || !"PENDING".equals(hold.status())
                || !claim.leaseOwner().equals(hold.leaseOwner()))
            return HoldExecutionOutcome.PENDING;
        if (releaseExists(hold.tripId())) {
            releaseLease(claim);
            return HoldExecutionOutcome.RELEASE_REQUESTED;
        }
        if (!stripe.configured() || paymentMethod == null || paymentMethod.isBlank()) {
            releaseLease(claim);
            return HoldExecutionOutcome.NOT_CONFIGURED;
        }
        if (!bulkhead.tryAcquire()) {
            meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                    .increment();
            releaseLease(claim);
            return HoldExecutionOutcome.PENDING;
        }
        try {
            StripeClient.Intent intent =
                    hold.providerRef() == null
                            ? providerCall(
                                    "create",
                                    () ->
                                            stripe.create(
                                                    hold.amount(),
                                                    hold.currency(),
                                                    hold.tripId().toString(),
                                                    hold.id().toString(),
                                                    hold.key()))
                            : providerCall("retrieve", () -> stripe.retrieve(hold.providerRef()));
            requireMatchingAmount(intent, hold.amount());
            if (hold.providerRef() == null && !saveProviderRef(claim, intent))
                return HoldExecutionOutcome.PENDING;
            String providerStatusBeforeConfirm = intent.status();
            int marked =
                    tx.execute(status ->
                            jdbc.sql(
                                            "UPDATE ledger_entry SET confirm_requested_at=:now, provider_status=:providerStatus WHERE id=:id AND status='PENDING' AND lease_owner=:owner AND lease_until > :now AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.trip_id=:trip AND r.kind='DEPOSIT_RELEASE')")
                                    .param("now", Timestamp.from(clock.instant()))
                                    .param("providerStatus", providerStatusBeforeConfirm)
                                    .param("id", claim.entryId())
                                    .param("owner", claim.leaseOwner())
                                    .param("trip", hold.tripId())
                                    .update());
            if (marked == 0) {
                releaseLease(claim);
                return HoldExecutionOutcome.RELEASE_REQUESTED;
            }
            String intentId = intent.id();
            intent =
                    providerCall(
                            "confirm",
                            () -> stripe.confirm(intentId, hold.paymentMethod(), hold.key()));
            requireMatchingAmount(intent, hold.amount());
            String status = intent.status();
            if ("requires_capture".equals(status) || "succeeded".equals(status)) {
                settle(claim, "SUCCEEDED", status);
                return HoldExecutionOutcome.SUCCEEDED;
            }
            if ("requires_payment_method".equals(status)
                    || "requires_action".equals(status)
                    || "canceled".equals(status)) {
                settle(claim, "FAILED", status);
                return HoldExecutionOutcome.REFUSED;
            }
            releaseLease(claim);
            return HoldExecutionOutcome.PENDING;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 429) {
                meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                        .increment();
            }
            if (e.getStatusCode().value() == 402) {
                settle(claim, "FAILED", "refused");
                return HoldExecutionOutcome.REFUSED;
            }
            releaseLease(claim);
            return HoldExecutionOutcome.PENDING;
        } catch (RestClientException | IllegalStateException e) {
            releaseLease(claim);
            return HoldExecutionOutcome.PENDING;
        } finally {
            bulkhead.release();
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReleaseOutcome requestRelease(UUID tripId, ReleaseReason reason) {
        Hold hold = hold(tripId);
        if (hold == null || !("PENDING".equals(hold.status()) || "SUCCEEDED".equals(hold.status())))
            return ReleaseOutcome.NOTHING_HELD;
        boolean exists =
                Boolean.TRUE.equals(
                        jdbc.sql(
                                        "SELECT EXISTS(SELECT 1 FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE')")
                                .param(tripId)
                                .query(Boolean.class)
                                .single());
        if (exists) return ReleaseOutcome.ALREADY_QUEUED;
        int inserted =
                jdbc.sql(
                                "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status) VALUES (:id,:org,:dept,:trip,'DEPOSIT_RELEASE',:key,:amount,:currency,:method,'PENDING') ON CONFLICT (trip_id, kind) DO NOTHING")
                        .param("id", UUID.randomUUID())
                        .param("org", hold.organizationId())
                        .param("dept", hold.departmentId())
                        .param("trip", tripId)
                        .param("key", "trip:" + tripId + ":DEPOSIT_RELEASE")
                        .param("amount", hold.amount())
                        .param("currency", hold.currency())
                        .param("method", hold.paymentMethod())
                        .update();
        return inserted == 1 ? ReleaseOutcome.QUEUED : ReleaseOutcome.ALREADY_QUEUED;
    }

    /** One idempotent release reconciliation attempt. Called under the hold's tenant scope. */
    public void reconcileRelease(UUID tripId) {
        ReleaseWork work =
                tx.execute(status -> {
                    jdbc.sql(
                                    "SELECT id FROM ledger_entry WHERE trip_id=? AND kind IN ('DEPOSIT_HOLD','DEPOSIT_RELEASE') ORDER BY CASE kind WHEN 'DEPOSIT_HOLD' THEN 0 ELSE 1 END FOR UPDATE")
                            .param(tripId)
                            .query(UUID.class)
                            .list();
                    Hold hold = hold(tripId);
                    if (hold == null) return null;
                    boolean expiredWithoutProvider =
                            hold.providerRef() == null
                                    && hold.createdAt()
                                            .toInstant()
                                            .isBefore(clock.instant().minus(Duration.ofHours(24)));
                    UUID releaseId =
                            jdbc.sql(
                                            "SELECT id FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                    .param(tripId)
                                    .query((rs, row) -> rs.getObject("id", UUID.class))
                                    .optional()
                                    .orElse(null);
                    if (releaseId == null
                            && ("PENDING".equals(hold.status())
                                    || "SUCCEEDED".equals(hold.status()))) {
                        jdbc.sql(
                                        "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status) VALUES (:id,:org,:dept,:trip,'DEPOSIT_RELEASE',:key,:amount,:currency,:method,'PENDING') ON CONFLICT (trip_id, kind) DO NOTHING")
                                .param("id", UUID.randomUUID())
                                .param("org", hold.organizationId())
                                .param("dept", hold.departmentId())
                                .param("trip", tripId)
                                .param("key", "trip:" + tripId + ":DEPOSIT_RELEASE")
                                .param("amount", hold.amount())
                                .param("currency", hold.currency())
                                .param("method", hold.paymentMethod())
                                .update();
                        releaseId =
                                jdbc.sql(
                                                "SELECT id FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                        .param(tripId)
                                        .query(UUID.class)
                                        .single();
                    }
                    if (releaseId == null) return null;
                    String releaseStatus =
                            jdbc.sql("SELECT status FROM ledger_entry WHERE id=?")
                                    .param(releaseId)
                                    .query(String.class)
                                    .single();
                    if (!"PENDING".equals(releaseStatus)) return null;
                    if (hold.leaseUntil() != null
                            && hold.leaseUntil().toInstant().isAfter(clock.instant())) return null;
                    if ("FAILED".equals(hold.status())
                            || "CLOSED".equals(hold.status())
                            || expiredWithoutProvider) {
                        if (expiredWithoutProvider && "PENDING".equals(hold.status()))
                            jdbc.sql(
                                            "UPDATE ledger_entry SET status='CLOSED', settled_at=? WHERE id=? AND status='PENDING'")
                                    .params(Timestamp.from(clock.instant()), hold.id())
                                    .update();
                        jdbc.sql(
                                        "UPDATE ledger_entry SET status='CLOSED', settled_at=? WHERE id=? AND status='PENDING'")
                                .params(Timestamp.from(clock.instant()), releaseId)
                                .update();
                        return null;
                    }
                    UUID owner = UUID.randomUUID();
                    int claimed =
                            jdbc.sql(
                                            "UPDATE ledger_entry SET lease_owner=?, lease_until=? WHERE id=? AND status IN ('PENDING','SUCCEEDED') AND (lease_until IS NULL OR lease_until<=?)")
                                    .params(
                                            owner,
                                            Timestamp.from(clock.instant().plus(leaseDuration)),
                                            hold.id(),
                                            Timestamp.from(clock.instant()))
                                    .update();
                    if (claimed == 0) return null;
                    return new ReleaseWork(
                            new Hold(
                                    hold.id(),
                                    hold.tripId(),
                                    hold.organizationId(),
                                    hold.departmentId(),
                                    hold.amount(),
                                    hold.currency(),
                                    hold.paymentMethod(),
                                    hold.status(),
                                    hold.providerRef(),
                                    hold.key(),
                                    owner,
                                    Timestamp.from(clock.instant().plus(leaseDuration)),
                                    hold.createdAt()),
                            releaseId,
                            "trip:" + tripId + ":DEPOSIT_RELEASE");
                });
        if (work == null) return;
        if (!stripe.configured()) {
            releaseLease(new HoldClaim(work.hold().id(), work.hold().leaseOwner()));
            return;
        }
        if (!bulkhead.tryAcquire()) {
            meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                    .increment();
            releaseLease(new HoldClaim(work.hold().id(), work.hold().leaseOwner()));
            return;
        }
        try {
            Hold hold = work.hold();
            StripeClient.Intent intent =
                    hold.providerRef() == null
                            ? providerCall(
                                    "create",
                                    () ->
                                            stripe.create(
                                                    hold.amount(),
                                                    hold.currency(),
                                                    tripId.toString(),
                                                    hold.id().toString(),
                                                    hold.key()))
                            : providerCall("retrieve", () -> stripe.retrieve(hold.providerRef()));
            requireMatchingAmount(intent, hold.amount());
            if (hold.providerRef() == null
                    && !saveProviderRef(new HoldClaim(hold.id(), hold.leaseOwner()), intent))
                return;
            String statusBeforeCancel = intent.status();
            if (!"canceled".equals(statusBeforeCancel)) {
                String intentId = intent.id();
                intent = providerCall("cancel", () -> stripe.cancel(intentId, work.releaseKey()));
                requireMatchingAmount(intent, hold.amount());
            }
            ReleaseSettlement outcome =
                    ReleaseSettlement.fromProviderStatusBeforeCancel(statusBeforeCancel);
            String holdStatus =
                    "SUCCEEDED".equals(hold.status()) ? "SUCCEEDED" : outcome.holdStatus();
            StripeClient.Intent settledIntent = intent;
            tx.executeWithoutResult(status -> {
                int holdChanged =
                        jdbc.sql(
                                        "UPDATE ledger_entry SET status=:holdStatus, provider_ref=:ref, provider_status=:providerStatus, settled_at=:now, lease_owner=NULL, lease_until=NULL WHERE id=:holdId AND status IN ('PENDING','SUCCEEDED') AND lease_owner=:owner AND lease_until > :now")
                                .param("holdStatus", holdStatus)
                                .param("ref", settledIntent.id())
                                .param("providerStatus", settledIntent.status())
                                .param("now", Timestamp.from(clock.instant()))
                                .param("holdId", hold.id())
                                .param("owner", hold.leaseOwner())
                                .update();
                if (holdChanged == 1) {
                    jdbc.sql(
                                    "UPDATE ledger_entry SET status=:releaseStatus, provider_ref=:ref, provider_status=:providerStatus, settled_at=:now WHERE id=:releaseId AND status='PENDING'")
                            .param("releaseStatus", outcome.releaseStatus())
                            .param("ref", settledIntent.id())
                            .param("providerStatus", settledIntent.status())
                            .param("now", Timestamp.from(clock.instant()))
                            .param("releaseId", work.releaseId())
                            .update();
                }
            });
        } catch (RestClientException | IllegalStateException e) {
            if (e instanceof RestClientResponseException response
                    && response.getStatusCode().value() == 429) {
                meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                        .increment();
            }
            releaseLease(new HoldClaim(work.hold().id(), work.hold().leaseOwner()));
        } finally {
            bulkhead.release();
        }
    }

    private boolean saveProviderRef(HoldClaim claim, StripeClient.Intent intent) {
        Integer changed =
                tx.execute(status ->
                        jdbc.sql(
                                        "UPDATE ledger_entry SET provider_ref=:ref, provider_status=:status WHERE id=:id AND status='PENDING' AND lease_owner=:owner AND lease_until > :now")
                                .param("ref", intent.id())
                                .param("status", intent.status())
                                .param("id", claim.entryId())
                                .param("owner", claim.leaseOwner())
                                .param("now", Timestamp.from(clock.instant()))
                                .update());
        return changed != null && changed == 1;
    }

    private static void requireMatchingAmount(StripeClient.Intent intent, long expectedAmount) {
        if (intent.amountCents() != expectedAmount) {
            throw new IllegalStateException("Stripe response amount did not match ledger");
        }
    }

    private <T> T providerCall(String operation, Supplier<T> call) {
        Timer.Sample sample = Timer.start(meters);
        String outcome = "SUCCESS";
        try {
            return call.get();
        } catch (RuntimeException e) {
            outcome =
                    e instanceof RestClientResponseException response
                            ? "HTTP_" + response.getStatusCode().value()
                            : "ERROR";
            throw e;
        } finally {
            sample.stop(
                    meters.timer(
                            "workwheels.billing.stripe.calls",
                            "operation",
                            operation,
                            "outcome",
                            outcome));
        }
    }

    private void settle(HoldClaim claim, String finalStatus, String providerStatus) {
        tx.executeWithoutResult(status ->
                jdbc.sql(
                                "UPDATE ledger_entry SET status=:status, provider_status=:providerStatus, settled_at=:now, lease_owner=NULL, lease_until=NULL WHERE id=:id AND status='PENDING' AND lease_owner=:owner AND lease_until > :now")
                        .param("status", finalStatus)
                        .param("providerStatus", providerStatus)
                        .param("now", Timestamp.from(clock.instant()))
                        .param("id", claim.entryId())
                        .param("owner", claim.leaseOwner())
                        .update());
    }

    private void releaseLease(HoldClaim claim) {
        tx.executeWithoutResult(status ->
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_owner=NULL, lease_until=NULL, next_attempt_at=:next WHERE id=:id AND status IN ('PENDING','SUCCEEDED') AND lease_owner=:owner")
                        .param("next", Timestamp.from(clock.instant().plusSeconds(5)))
                        .param("id", claim.entryId())
                        .param("owner", claim.leaseOwner())
                        .update());
    }

    private boolean releaseExists(UUID tripId) {
        return Boolean.TRUE.equals(
                tx.execute(status ->
                        jdbc.sql(
                                        "SELECT EXISTS(SELECT 1 FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE')")
                                .param(tripId)
                                .query(Boolean.class)
                                .single()));
    }

    private Hold hold(UUID tripId) {
        return jdbc.sql(
                        "SELECT id, trip_id, organization_id, department_id, amount_cents, currency, payment_method_ref, status, provider_ref, idempotency_key, lease_owner, lease_until, created_at FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD'")
                .param(tripId)
                .query((rs, row) ->
                        new Hold(
                                rs.getObject("id", UUID.class),
                                rs.getObject("trip_id", UUID.class),
                                rs.getObject("organization_id", UUID.class),
                                rs.getObject("department_id", UUID.class),
                                rs.getLong("amount_cents"),
                                rs.getString("currency"),
                                rs.getString("payment_method_ref"),
                                rs.getString("status"),
                                rs.getString("provider_ref"),
                                rs.getString("idempotency_key"),
                                rs.getObject("lease_owner", UUID.class),
                                rs.getTimestamp("lease_until"),
                                rs.getTimestamp("created_at")))
                .optional()
                .orElse(null);
    }

    private Hold holdById(UUID id) {
        return jdbc.sql(
                        "SELECT id, trip_id, organization_id, department_id, amount_cents, currency, payment_method_ref, status, provider_ref, idempotency_key, lease_owner, lease_until, created_at FROM ledger_entry WHERE id=?")
                .param(id)
                .query((rs, row) ->
                        new Hold(
                                rs.getObject("id", UUID.class),
                                rs.getObject("trip_id", UUID.class),
                                rs.getObject("organization_id", UUID.class),
                                rs.getObject("department_id", UUID.class),
                                rs.getLong("amount_cents"),
                                rs.getString("currency"),
                                rs.getString("payment_method_ref"),
                                rs.getString("status"),
                                rs.getString("provider_ref"),
                                rs.getString("idempotency_key"),
                                rs.getObject("lease_owner", UUID.class),
                                rs.getTimestamp("lease_until"),
                                rs.getTimestamp("created_at")))
                .optional()
                .orElse(null);
    }
}
