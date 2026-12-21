package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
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

/**
 * WW-118 FR-002: the one {@code OVERTIME} operation of a trip. The intent is recorded in the trip
 * end (or closure) transaction, before any provider call (P-1, D-08); the reconciler executes it
 * after commit with the stable key {@code trip:<id>:OVERTIME}, so retries and timeouts never
 * duplicate it (SLO7). Billed to the trip's department (ADR 0007, 0009); sandbox only (ADR 0012).
 */
@Service
public class OvertimeCharges {
    public static final String CURRENCY = "EUR";

    private final JdbcClient jdbc;
    private final StripeClient stripe;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;
    private final String paymentMethod;
    private final Duration lease;

    public OvertimeCharges(
            JdbcClient jdbc,
            StripeClient stripe,
            Clock clock,
            PlatformTransactionManager transactions,
            MeterRegistry meters,
            @Value("${work-wheels.billing.stripe.deposit-payment-method:pm_card_visa}")
                    String paymentMethod,
            @Value("${work-wheels.billing.lease:PT45S}") Duration lease) {
        this.jdbc = jdbc;
        this.stripe = stripe;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.meters = meters;
        this.paymentMethod = paymentMethod;
        this.lease = lease;
    }

    /**
     * Records the intent once; a repeat is a no-op. Returns true when a row now exists for the
     * trip. An amount of 0 records nothing (the ledger refuses it; WW-89 reads "no charge").
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean record(UUID tripId, UUID organizationId, UUID departmentId, long amountCents) {
        if (amountCents <= 0) return false;
        jdbc.sql(
                        "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status)"
                                + " VALUES (:id,:org,:dept,:trip,'OVERTIME',:key,:amount,:currency,:method,'PENDING')"
                                + " ON CONFLICT (trip_id, kind) DO NOTHING")
                .param("id", UUID.randomUUID())
                .param("org", organizationId)
                .param("dept", departmentId)
                .param("trip", tripId)
                .param("key", "trip:" + tripId + ":OVERTIME")
                .param("amount", amountCents)
                .param("currency", CURRENCY)
                .param(
                        "method",
                        paymentMethod == null || paymentMethod.isBlank()
                                ? "unconfigured"
                                : paymentMethod)
                .update();
        meters.counter("workwheels.billing.overtime.recorded").increment();
        return true;
    }

    private record Charge(
            UUID id,
            UUID tripId,
            long amount,
            String currency,
            String method,
            String key,
            String providerRef) {}

    /**
     * One idempotent execution attempt, called by the reconciler under the trip's tenant scope.
     * Never inside a business transaction. A lost answer is resolved by reading the intent again.
     */
    public void execute(UUID tripId) {
        if (!stripe.configured()) return;
        UUID owner = UUID.randomUUID();
        Charge charge =
                tx.execute(
                                status -> {
                                    int claimed =
                                            jdbc.sql(
                                                            "UPDATE ledger_entry SET lease_owner=?, lease_until=?, attempts=attempts+1"
                                                                    + " WHERE trip_id=? AND kind='OVERTIME' AND status='PENDING'"
                                                                    + " AND (lease_until IS NULL OR lease_until<=?)")
                                                    .params(
                                                            owner,
                                                            Timestamp.from(
                                                                    clock.instant().plus(lease)),
                                                            tripId,
                                                            Timestamp.from(clock.instant()))
                                                    .update();
                                    if (claimed == 0) return Optional.<Charge>empty();
                                    return jdbc.sql(
                                                    "SELECT id, trip_id, amount_cents, currency, payment_method_ref, idempotency_key, provider_ref"
                                                            + " FROM ledger_entry WHERE trip_id=? AND kind='OVERTIME'")
                                            .param(tripId)
                                            .query((rs, n) ->
                                                    new Charge(
                                                            rs.getObject("id", UUID.class),
                                                            rs.getObject("trip_id", UUID.class),
                                                            rs.getLong("amount_cents"),
                                                            rs.getString("currency"),
                                                            rs.getString("payment_method_ref"),
                                                            rs.getString("idempotency_key"),
                                                            rs.getString("provider_ref")))
                                            .optional();
                                })
                        .orElse(null);
        if (charge == null) return;
        try {
            StripeClient.Intent intent =
                    charge.providerRef() == null
                            ? stripe.createCharge(
                                    charge.amount(),
                                    charge.currency(),
                                    charge.tripId().toString(),
                                    charge.id().toString(),
                                    charge.key())
                            : stripe.retrieve(charge.providerRef());
            if (intent.amountCents() != charge.amount())
                throw new IllegalStateException("Stripe amount did not match the ledger");
            if (charge.providerRef() == null && !saveRef(charge, owner, intent)) {
                // The lease was lost while the provider answered: another attempt owns the row now.
                // Do not confirm; the owner, or the next attempt with the same key, finishes it.
                meters.counter("workwheels.billing.overtime.lease_lost").increment();
                return;
            }
            if (intent.unconfirmed() && !intent.declined()) {
                intent = stripe.confirm(intent.id(), charge.method(), charge.key());
            }
            if (intent.charged()) {
                settle(charge, owner, "SUCCEEDED", intent.status());
            } else if (intent.declined() || intent.refused()) {
                settle(charge, owner, "FAILED", intent.status());
            } else {
                unlease(charge, owner);
            }
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 402) {
                settle(charge, owner, "FAILED", "card_declined");
            } else {
                unlease(charge, owner);
            }
        } catch (RestClientException | IllegalStateException e) {
            unlease(charge, owner);
        }
    }

    /** Saves the intent while this attempt still holds the lease; false when it was lost. */
    private boolean saveRef(Charge charge, UUID owner, StripeClient.Intent intent) {
        return Boolean.TRUE.equals(
                tx.execute(status ->
                        jdbc.sql(
                                                "UPDATE ledger_entry SET provider_ref=?, provider_status=? WHERE id=? AND lease_owner=? AND provider_ref IS NULL")
                                        .params(intent.id(), intent.status(), charge.id(), owner)
                                        .update()
                                == 1));
    }

    private void settle(Charge charge, UUID owner, String status, String providerStatus) {
        tx.executeWithoutResult(s ->
                jdbc.sql(
                                "UPDATE ledger_entry SET status=?, provider_status=?, settled_at=?, lease_owner=NULL, lease_until=NULL"
                                        + " WHERE id=? AND status='PENDING' AND lease_owner=?")
                        .params(
                                status,
                                providerStatus,
                                Timestamp.from(clock.instant()),
                                charge.id(),
                                owner)
                        .update());
        meters.counter("workwheels.billing.overtime.settled", "status", status).increment();
    }

    private void unlease(Charge charge, UUID owner) {
        meters.counter("workwheels.billing.overtime.retried").increment();
        tx.executeWithoutResult(s ->
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_owner=NULL, lease_until=NULL WHERE id=? AND lease_owner=?")
                        .params(charge.id(), owner)
                        .update());
    }
}
