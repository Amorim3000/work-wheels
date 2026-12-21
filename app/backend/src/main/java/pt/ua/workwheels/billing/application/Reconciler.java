package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.TenantContext;

/** Durable ledger release retry worker. Provider calls are outside its listing transaction. */
@Component
public class Reconciler {
    private static final Logger LOG = LoggerFactory.getLogger(Reconciler.class);

    private record Candidate(UUID tripId, UUID organizationId) {}

    private final JdbcClient jdbc;
    private final DepositsService deposits;
    private final OvertimeCharges overtime;
    private final DepositCaptures captures;
    private final Clock clock;
    private final TransactionTemplate read;
    private final AtomicLong oldestPendingAgeSeconds = new AtomicLong();

    public Reconciler(
            JdbcClient jdbc,
            DepositsService deposits,
            OvertimeCharges overtime,
            DepositCaptures captures,
            Clock clock,
            PlatformTransactionManager transactions,
            MeterRegistry meters) {
        this.jdbc = jdbc;
        this.deposits = deposits;
        this.overtime = overtime;
        this.captures = captures;
        this.clock = clock;
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
        Gauge.builder(
                        "workwheels.billing.pending.oldest_age",
                        oldestPendingAgeSeconds,
                        AtomicLong::get)
                .description("Age in seconds of the oldest pending ledger entry")
                .baseUnit("seconds")
                .register(meters);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        runOnce();
    }

    @Scheduled(fixedDelayString = "${work-wheels.billing.reconcile-interval-ms:60000}")
    public void runOnce() {
        Long age =
                TenantContext.system(() ->
                        read.execute(status ->
                                jdbc.sql(
                                                "SELECT COALESCE(EXTRACT(EPOCH FROM (? - min(created_at))), 0)::bigint FROM ledger_entry WHERE status='PENDING'")
                                        .param(Timestamp.from(clock.instant()))
                                        .query(Long.class)
                                        .single()));
        oldestPendingAgeSeconds.set(age == null ? 0 : Math.max(0, age));
        List<Candidate> rows =
                TenantContext.system(() ->
                        read.execute(status ->
                                jdbc.sql(
                                                "SELECT DISTINCT trip_id, organization_id FROM ledger_entry WHERE (kind='DEPOSIT_RELEASE' AND status='PENDING') OR (kind='DEPOSIT_HOLD' AND status='PENDING' AND created_at<=?) ORDER BY organization_id,trip_id LIMIT 500")
                                        .param(
                                                Timestamp.from(
                                                        clock.instant()
                                                                .minus(
                                                                        java.time.Duration.ofHours(
                                                                                24))))
                                        .query((rs, row) ->
                                                new Candidate(
                                                        rs.getObject("trip_id", UUID.class),
                                                        rs.getObject(
                                                                "organization_id", UUID.class)))
                                        .list()));
        process(rows, deposits::reconcileRelease);
        process(lostConfirmations(), deposits::reconcileLostConfirmation);
        process(pendingOvertime(), overtime::execute);
        process(pending("DEPOSIT_CAPTURE"), captures::execute);
    }

    private List<Candidate> pending(String kind) {
        return TenantContext.system(() ->
                read.execute(status ->
                        jdbc.sql(
                                        "SELECT trip_id, organization_id FROM ledger_entry WHERE kind=? AND status='PENDING' AND (lease_until IS NULL OR lease_until<=?) ORDER BY created_at, trip_id LIMIT 500")
                                .params(kind, Timestamp.from(clock.instant()))
                                .query((rs, row) ->
                                        new Candidate(
                                                rs.getObject("trip_id", UUID.class),
                                                rs.getObject("organization_id", UUID.class)))
                                .list()));
    }

    /** WW-118: OVERTIME charges recorded at trip end or closure and not settled yet. */
    private List<Candidate> pendingOvertime() {
        return TenantContext.system(() ->
                read.execute(status ->
                        jdbc.sql(
                                        "SELECT trip_id, organization_id FROM ledger_entry WHERE kind='OVERTIME' AND status='PENDING' AND (lease_until IS NULL OR lease_until<=?) ORDER BY created_at, trip_id LIMIT 500")
                                .param(Timestamp.from(clock.instant()))
                                .query((rs, row) ->
                                        new Candidate(
                                                rs.getObject("trip_id", UUID.class),
                                                rs.getObject("organization_id", UUID.class)))
                                .list()));
    }

    private List<Candidate> lostConfirmations() {
        return TenantContext.system(() ->
                read.execute(status ->
                        jdbc.sql(
                                        "SELECT h.trip_id, h.organization_id FROM ledger_entry h WHERE h.kind='DEPOSIT_HOLD' AND h.status='PENDING' AND h.confirm_requested_at IS NOT NULL AND (h.lease_until IS NULL OR h.lease_until<=?) AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.trip_id=h.trip_id AND r.kind='DEPOSIT_RELEASE') ORDER BY h.organization_id,h.trip_id LIMIT 500")
                                .param(Timestamp.from(clock.instant()))
                                .query((rs, row) ->
                                        new Candidate(
                                                rs.getObject("trip_id", UUID.class),
                                                rs.getObject("organization_id", UUID.class)))
                                .list()));
    }

    private void process(List<Candidate> rows, Consumer<UUID> operation) {
        if (rows == null) return;
        for (Candidate row : rows) {
            try {
                TenantContext.call(
                        TenantContext.Scope.of(row.organizationId()),
                        () -> {
                            operation.accept(row.tripId());
                            return null;
                        });
            } catch (RuntimeException e) {
                LOG.warn(
                        "Billing reconciliation failed for ledger trip {} ({})",
                        row.tripId(),
                        e.getClass().getSimpleName());
            }
        }
    }
}
