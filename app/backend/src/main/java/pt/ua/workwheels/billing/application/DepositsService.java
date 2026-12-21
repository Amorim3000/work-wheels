package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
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
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import pt.ua.workwheels.billing.api.DepositRequest;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.HoldClaim;
import pt.ua.workwheels.billing.api.HoldExecutionOutcome;
import pt.ua.workwheels.billing.api.HoldPreparation;
import pt.ua.workwheels.billing.api.HoldStatus;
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
            Timestamp createdAt) {
        Hold withProviderRef(String ref) {
            return new Hold(
                    id,
                    tripId,
                    organizationId,
                    departmentId,
                    amount,
                    currency,
                    paymentMethod,
                    status,
                    ref,
                    key,
                    leaseOwner,
                    leaseUntil,
                    createdAt);
        }
    }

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
            @Value("${work-wheels.billing.stripe.deposit-payment-method:pm_card_visa}")
                    String paymentMethod,
            @Value("${work-wheels.billing.lease:PT45S}") Duration leaseDuration,
            @Value("${work-wheels.billing.stripe.max-concurrent-calls:4}") int bulkheadSize,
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
        Hold hold = tx.execute(status -> holdById(claim.entryId())).orElse(null);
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
            return callProvider(claim, hold);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 429) {
                meters.counter("workwheels.billing.provider.calls", "outcome", "RATE_LIMITED")
                        .increment();
            }
            if (e.getStatusCode().value() == 402) {
                return settled(claim, "FAILED", "refused", HoldExecutionOutcome.REFUSED);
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

    /** Classification of every provider answer: contract stripe-usage-and-test-layers.md §4. */
    private HoldExecutionOutcome callProvider(HoldClaim claim, Hold hold) {
        StripeClient.Intent intent;
        if (hold.providerRef() == null) {
            try {
                intent =
                        providerCall(
                                "create",
                                () ->
                                        stripe.create(
                                                hold.amount(),
                                                hold.currency(),
                                                hold.tripId().toString(),
                                                hold.id().toString(),
                                                hold.key()));
            } catch (HttpServerErrorException e) {
                return HoldExecutionOutcome.UNRESOLVED;
            }
            requireMatchingAmount(intent, hold.amount());
            if (!saveProviderRef(claim, intent)) return HoldExecutionOutcome.PENDING;
        } else {
            // A lost or failed answer may hide an executed confirmation, and the provider replays a
            // saved 5xx for the same key: its current state decides, not another confirmation.
            intent = retrieve(hold);
            Optional<HoldExecutionOutcome> known = settleKnown(claim, intent);
            if (known.isPresent()) return known.get();
        }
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
            return releaseExists(hold.tripId())
                    ? HoldExecutionOutcome.RELEASE_REQUESTED
                    : HoldExecutionOutcome.PENDING;
        }
        String intentId = intent.id();
        try {
            intent =
                    providerCall(
                            "confirm",
                            () -> stripe.confirm(intentId, hold.paymentMethod(), hold.key()));
        } catch (HttpServerErrorException e) {
            StripeClient.Intent current = retrieve(hold.withProviderRef(intentId));
            Optional<HoldExecutionOutcome> known = settleKnown(claim, current);
            if (known.isPresent()) return known.get();
            if (current.unconfirmed()) return HoldExecutionOutcome.UNRESOLVED;
            releaseLease(claim);
            return HoldExecutionOutcome.PENDING;
        }
        requireMatchingAmount(intent, hold.amount());
        Optional<HoldExecutionOutcome> known = settleKnown(claim, intent);
        if (known.isPresent()) return known.get();
        if ("requires_payment_method".equals(intent.status()))
            return settled(claim, "FAILED", intent.status(), HoldExecutionOutcome.REFUSED);
        releaseLease(claim);
        return HoldExecutionOutcome.PENDING;
    }

    private StripeClient.Intent retrieve(Hold hold) {
        StripeClient.Intent intent =
                providerCall("retrieve", () -> stripe.retrieve(hold.providerRef()));
        requireMatchingAmount(intent, hold.amount());
        return intent;
    }

    private Optional<HoldExecutionOutcome> settleKnown(
            HoldClaim claim, StripeClient.Intent intent) {
        if (intent.held())
            return Optional.of(
                    settled(claim, "SUCCEEDED", intent.status(), HoldExecutionOutcome.SUCCEEDED));
        if (intent.refused())
            return Optional.of(
                    settled(claim, "FAILED", intent.status(), HoldExecutionOutcome.REFUSED));
        return Optional.empty();
    }

    /** The outcome counts only when this flow still owned the lease and recorded it. */
    private HoldExecutionOutcome settled(
            HoldClaim claim,
            String finalStatus,
            String providerStatus,
            HoldExecutionOutcome outcome) {
        return settle(claim, finalStatus, providerStatus) ? outcome : HoldExecutionOutcome.PENDING;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public HoldStatus holdStatus(UUID tripId) {
        Hold hold = hold(tripId);
        return hold == null ? HoldStatus.NONE : HoldStatus.valueOf(hold.status());
    }

    /**
     * Records the outcome of a confirmation whose answer was lost (plan §7), so a user who never
     * comes back does not leave it unknown. It reads only: it never confirms and never activates.
     */
    public void reconcileLostConfirmation(UUID tripId) {
        if (!stripe.configured()) return;
        Optional<HoldClaim> claimed =
                tx.execute(status -> {
                    Hold hold = hold(tripId);
                    if (hold == null || hold.providerRef() == null) return Optional.empty();
                    UUID owner = UUID.randomUUID();
                    int updated =
                            jdbc.sql(
                                            "UPDATE ledger_entry SET lease_owner=:owner, lease_until=:until WHERE id=:id AND status='PENDING' AND confirm_requested_at IS NOT NULL AND (lease_until IS NULL OR lease_until <= :now) AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.trip_id=:trip AND r.kind='DEPOSIT_RELEASE')")
                                    .param("owner", owner)
                                    .param(
                                            "until",
                                            Timestamp.from(clock.instant().plus(leaseDuration)))
                                    .param("now", Timestamp.from(clock.instant()))
                                    .param("id", hold.id())
                                    .param("trip", tripId)
                                    .update();
                    return updated == 1
                            ? Optional.of(new HoldClaim(hold.id(), owner))
                            : Optional.empty();
                });
        if (claimed.isEmpty()) return;
        HoldClaim claim = claimed.get();
        if (!bulkhead.tryAcquire()) {
            releaseLease(claim);
            return;
        }
        try {
            Optional<Hold> hold = tx.execute(status -> holdById(claim.entryId()));
            if (hold.isEmpty() || settleKnown(claim, retrieve(hold.get())).isEmpty())
                releaseLease(claim);
        } catch (RestClientException | IllegalStateException e) {
            releaseLease(claim);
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
                                        "SELECT EXISTS(SELECT 1 FROM ledger_entry WHERE trip_id=? AND kind IN ('DEPOSIT_RELEASE','DEPOSIT_CAPTURE'))")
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
                    // The 24-hour sweep only: a hold settled since the listing belongs to its trip.
                    boolean unresolvedForADay =
                            "PENDING".equals(hold.status())
                                    && !hold.createdAt()
                                            .toInstant()
                                            .isAfter(clock.instant().minus(Duration.ofHours(24)));
                    if (releaseId == null && unresolvedForADay) {
                        // WW-118 SC-007: never a release next to a recorded capture.
                        jdbc.sql(
                                        "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status) SELECT :id,:org,:dept,:trip,'DEPOSIT_RELEASE',:key,:amount,:currency,:method,'PENDING' WHERE NOT EXISTS (SELECT 1 FROM ledger_entry WHERE trip_id=:trip AND kind='DEPOSIT_CAPTURE') ON CONFLICT (trip_id, kind) DO NOTHING")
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
                                        .optional()
                                        .orElse(null);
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

    private boolean settle(HoldClaim claim, String finalStatus, String providerStatus) {
        Integer changed =
                tx.execute(status ->
                        jdbc.sql(
                                        "UPDATE ledger_entry SET status=:status, provider_status=:providerStatus, settled_at=:now, lease_owner=NULL, lease_until=NULL WHERE id=:id AND status='PENDING' AND lease_owner=:owner AND lease_until > :now")
                                .param("status", finalStatus)
                                .param("providerStatus", providerStatus)
                                .param("now", Timestamp.from(clock.instant()))
                                .param("id", claim.entryId())
                                .param("owner", claim.leaseOwner())
                                .update());
        return changed != null && changed == 1;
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

    private Optional<Hold> holdById(UUID id) {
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
                .optional();
    }
}
