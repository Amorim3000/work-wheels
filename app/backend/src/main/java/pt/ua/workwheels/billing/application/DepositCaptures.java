package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
import pt.ua.workwheels.billing.api.ReleaseOutcome;

/**
 * WW-118 FR-006, FR-007: capture of the deposit hold of an overdue trip closed without a confirmed
 * fault (BR12). The intent is recorded in the closure transaction; the reconciler captures the
 * existing PaymentIntent after commit with the stable key {@code trip:<id>:DEPOSIT_CAPTURE}.
 * Release and capture exclude each other: under the hold's row lock in code, and by the index
 * {@code uq_ledger_deposit_outcome} in the database (SC-007).
 */
@Service
public class DepositCaptures {
    private final JdbcClient jdbc;
    private final StripeClient stripe;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;
    private final Duration lease;

    public DepositCaptures(
            JdbcClient jdbc,
            StripeClient stripe,
            Clock clock,
            PlatformTransactionManager transactions,
            MeterRegistry meters,
            @Value("${work-wheels.billing.lease:PT45S}") Duration lease) {
        this.jdbc = jdbc;
        this.stripe = stripe;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.meters = meters;
        this.lease = lease;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ReleaseOutcome request(UUID tripId) {
        Map<String, Object> hold =
                jdbc
                        .sql(
                                "SELECT organization_id, department_id, amount_cents, currency, payment_method_ref, status FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_HOLD' FOR UPDATE")
                        .param(tripId)
                        .query()
                        .listOfRows()
                        .stream()
                        .findFirst()
                        .orElse(null);
        if (hold == null
                || !("PENDING".equals(hold.get("status"))
                        || "SUCCEEDED".equals(hold.get("status"))))
            return ReleaseOutcome.NOTHING_HELD;
        int inserted =
                jdbc.sql(
                                "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status)"
                                        + " SELECT :id,:org,:dept,:trip,'DEPOSIT_CAPTURE',:key,:amount,:currency,:method,'PENDING'"
                                        + " WHERE NOT EXISTS (SELECT 1 FROM ledger_entry WHERE trip_id=:trip AND kind IN ('DEPOSIT_RELEASE','DEPOSIT_CAPTURE'))")
                        .param("id", UUID.randomUUID())
                        .param("org", hold.get("organization_id"))
                        .param("dept", hold.get("department_id"))
                        .param("trip", tripId)
                        .param("key", "trip:" + tripId + ":DEPOSIT_CAPTURE")
                        .param("amount", hold.get("amount_cents"))
                        .param("currency", hold.get("currency"))
                        .param("method", hold.get("payment_method_ref"))
                        .update();
        if (inserted == 1) meters.counter("workwheels.billing.capture.recorded").increment();
        return inserted == 1 ? ReleaseOutcome.QUEUED : ReleaseOutcome.ALREADY_QUEUED;
    }

    private record Work(
            UUID captureId, String key, long amount, String holdStatus, String intent) {}

    /** One idempotent capture attempt, called by the reconciler under the trip's tenant scope. */
    public void execute(UUID tripId) {
        if (!stripe.configured()) return;
        UUID owner = UUID.randomUUID();
        Work work =
                tx.execute(
                                status -> {
                                    int claimed =
                                            jdbc.sql(
                                                            "UPDATE ledger_entry SET lease_owner=?, lease_until=?, attempts=attempts+1 WHERE trip_id=? AND kind='DEPOSIT_CAPTURE' AND status='PENDING' AND (lease_until IS NULL OR lease_until<=?)")
                                                    .params(
                                                            owner,
                                                            Timestamp.from(
                                                                    clock.instant().plus(lease)),
                                                            tripId,
                                                            Timestamp.from(clock.instant()))
                                                    .update();
                                    if (claimed == 0) return Optional.<Work>empty();
                                    return jdbc.sql(
                                                    "SELECT c.id, c.idempotency_key, c.amount_cents, h.status AS hold_status, h.provider_ref FROM ledger_entry c JOIN ledger_entry h ON h.trip_id=c.trip_id AND h.kind='DEPOSIT_HOLD' WHERE c.trip_id=? AND c.kind='DEPOSIT_CAPTURE'")
                                            .param(tripId)
                                            .query((rs, n) ->
                                                    new Work(
                                                            rs.getObject("id", UUID.class),
                                                            rs.getString("idempotency_key"),
                                                            rs.getLong("amount_cents"),
                                                            rs.getString("hold_status"),
                                                            rs.getString("provider_ref")))
                                            .optional();
                                })
                        .orElse(null);
        if (work == null) return;
        if ("FAILED".equals(work.holdStatus()) || "CLOSED".equals(work.holdStatus())) {
            settle(work, owner, "CLOSED", null, "nothing_held");
            return;
        }
        if (!"SUCCEEDED".equals(work.holdStatus()) || work.intent() == null) {
            unlease(work, owner); // the hold itself is still unknown: wait for it
            return;
        }
        try {
            StripeClient.Intent intent = stripe.retrieve(work.intent());
            if ("requires_capture".equals(intent.status()))
                intent = stripe.capture(work.intent(), work.key());
            if (intent.amountCents() != work.amount())
                throw new IllegalStateException("Stripe amount did not match the ledger");
            if (intent.charged()) settle(work, owner, "SUCCEEDED", work.intent(), intent.status());
            else if ("canceled".equals(intent.status()))
                settle(work, owner, "FAILED", work.intent(), intent.status());
            else unlease(work, owner);
        } catch (RestClientResponseException e) {
            unlease(work, owner);
        } catch (RestClientException | IllegalStateException e) {
            unlease(work, owner);
        }
    }

    private void settle(Work work, UUID owner, String status, String ref, String providerStatus) {
        tx.executeWithoutResult(s ->
                jdbc.sql(
                                "UPDATE ledger_entry SET status=?, provider_ref=coalesce(?, provider_ref), provider_status=?, settled_at=?, lease_owner=NULL, lease_until=NULL WHERE id=? AND status='PENDING' AND lease_owner=?")
                        .params(
                                status,
                                ref,
                                providerStatus,
                                Timestamp.from(clock.instant()),
                                work.captureId(),
                                owner)
                        .update());
        meters.counter("workwheels.billing.capture.settled", "status", status).increment();
    }

    private void unlease(Work work, UUID owner) {
        tx.executeWithoutResult(s ->
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_owner=NULL, lease_until=NULL WHERE id=? AND lease_owner=?")
                        .params(work.captureId(), owner)
                        .update());
    }
}
