package pt.ua.workwheels.organization;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import pt.ua.workwheels.organization.AuthentikClient.DisableResult;

/**
 * WW-86 FR-012 / WW86-E02: after a deactivation commits locally, the Authentik user is disabled,
 * outside any database transaction; on failure the account stays deactivated (never re-enabled to
 * compensate) with {@code idp_sync = PENDING}, and this component retries until Authentik confirms.
 *
 * <p>State is in the {@code account} row only, so a restart loses nothing. Each attempt first
 * claims the row in a short transaction (attempt count and time, conditional on the row still being
 * due), then calls Authentik with no transaction or lock held, then records the outcome in a second
 * short transaction. The claim is a conditional UPDATE, so two workers or a repeated admin request
 * never call Authentik for the same account inside the lease. Disabling is idempotent, so a call
 * whose answer was lost (timeout) is simply repeated. Retries back off exponentially from {@code
 * base} up to {@code max}, then keep that bounded interval.
 */
@Component
public class AccountIdentitySync {
    private static final Logger LOG = LoggerFactory.getLogger(AccountIdentitySync.class);

    /** The synchronization state the admin sees (WW86-E05). */
    public enum State {
        PENDING,
        DONE
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AuthentikClient authentik;
    private final Clock clock;
    private final Duration lease;
    private final Duration base;
    private final Duration max;

    @Value("${work-wheels.identity-sync.scheduler-enabled:true}")
    private boolean enabled = true;

    AccountIdentitySync(
            JdbcClient jdbc,
            TransactionTemplate tx,
            AuthentikClient authentik,
            Clock clock,
            @Value("${work-wheels.identity-sync.lease:PT60S}") Duration lease,
            @Value("${work-wheels.identity-sync.backoff-base:PT30S}") Duration base,
            @Value("${work-wheels.identity-sync.backoff-max:PT30M}") Duration max) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.authentik = authentik;
        this.clock = clock;
        this.lease = lease;
        this.base = base;
        this.max = max;
    }

    /**
     * One attempt now, unless another attempt for this account started less than a lease ago.
     * Returns the state after it. Never inside a transaction: the HTTP call must not hold one.
     */
    public State attemptNow(String subject) {
        Instant now = clock.instant();
        boolean claimed = claim(subject, now.minus(lease), null, now);
        return claimed ? call(subject) : stateOf(subject);
    }

    /**
     * The persistent retry (one scheduled job; no broker, queue or distributed lock). Picks the
     * pending accounts whose backoff has elapsed, oldest attempt first, a bounded batch per run.
     */
    @Scheduled(
            fixedDelayString = "${work-wheels.identity-sync.interval:PT30S}",
            initialDelayString = "${work-wheels.identity-sync.initial-delay:PT20S}")
    public void retryDue() {
        if (!enabled) {
            return;
        }
        retryDueNow();
    }

    /** The body of the scheduled job; tests call it directly. Returns how many were attempted. */
    public int retryDueNow() {
        Instant now = clock.instant();
        List<Due> pending =
                jdbc.sql(
                                """
                                SELECT subject, idp_attempts, idp_last_attempt_at FROM account
                                WHERE idp_sync = 'PENDING'
                                  AND (idp_last_attempt_at IS NULL
                                       OR idp_last_attempt_at <= CAST(:now AS timestamptz) - make_interval(secs =>
                                            GREATEST(:lease, CASE WHEN idp_attempts <= 0 THEN 0
                                                     ELSE LEAST(:max, :base * power(2, LEAST(idp_attempts - 1, 30))) END)))
                                ORDER BY idp_last_attempt_at NULLS FIRST, subject LIMIT 50\
                                """)
                        // Only rows that are due fill the batch, so rows failing at the cap never
                        // starve newer ones (the Java check below stays as the claim's guard).
                        .param("now", java.sql.Timestamp.from(now))
                        .param("lease", (double) lease.toSeconds())
                        .param("base", (double) base.toSeconds())
                        .param("max", (double) max.toSeconds())
                        .query((rs, n) ->
                                new Due(
                                        rs.getString(1),
                                        rs.getInt(2),
                                        rs.getTimestamp(3) == null
                                                ? null
                                                : rs.getTimestamp(3).toInstant()))
                        .list();
        int attempted = 0;
        for (Due due : pending) {
            Duration wait = backoff(due.attempts());
            if (wait.compareTo(lease) < 0) {
                wait = lease;
            }
            if (due.lastAttempt() != null && due.lastAttempt().plus(wait).isAfter(now)) {
                continue;
            }
            if (claim(due.subject(), now.minus(wait), due.attempts(), now)) {
                attempted++;
                call(due.subject());
            }
        }
        return attempted;
    }

    /** base × 2^(attempts − 1), capped at max; no wait before the first attempt. */
    Duration backoff(int attempts) {
        if (attempts <= 0) {
            return Duration.ZERO;
        }
        Duration wait = base;
        for (int i = 1; i < attempts && wait.compareTo(max) < 0; i++) {
            wait = wait.multipliedBy(2);
        }
        return wait.compareTo(max) > 0 ? max : wait;
    }

    private record Due(String subject, int attempts, Instant lastAttempt) {}

    /**
     * Claims the account for one attempt: still pending, last attempt older than the cutoff, and
     * (from the job) the attempt count it read, so a concurrent claim of the same row loses.
     */
    private boolean claim(String subject, Instant cutoff, Integer expectedAttempts, Instant now) {
        requireNoTransaction();
        Integer updated =
                tx.execute(status ->
                        jdbc.sql(
                                        """
                                        UPDATE account SET idp_attempts = idp_attempts + 1, idp_last_attempt_at = :now
                                        WHERE subject = :subject AND idp_sync = 'PENDING'
                                          AND (idp_last_attempt_at IS NULL OR idp_last_attempt_at <= :cutoff)
                                          AND (CAST(:attempts AS integer) IS NULL OR idp_attempts = :attempts)\
                                        """)
                                .param("now", Timestamp.from(now))
                                .param("subject", subject)
                                .param("cutoff", Timestamp.from(cutoff))
                                .param("attempts", expectedAttempts, java.sql.Types.INTEGER)
                                .update());
        return updated != null && updated == 1;
    }

    private State call(String subject) {
        String error;
        try {
            DisableResult result = authentik.disableUser(subject);
            record(subject, "DONE", result == DisableResult.NO_SUCH_USER ? "NO_SUCH_USER" : null);
            return State.DONE;
        } catch (RestClientResponseException e) {
            error = "HTTP_" + e.getStatusCode().value();
        } catch (ResourceAccessException e) {
            error = "UNREACHABLE";
        } catch (RuntimeException e) {
            error = "ERROR";
        }
        // The cause stays in the log; the row keeps a short code, never a token or a response body.
        LOG.warn("Authentik disable of account {} failed ({}); will retry", subject, error);
        record(subject, "PENDING", error);
        return State.PENDING;
    }

    private void record(String subject, String state, String error) {
        tx.executeWithoutResult(status ->
                jdbc.sql(
                                """
                                UPDATE account SET idp_sync = :state, idp_last_error = :error
                                WHERE subject = :subject AND idp_sync = 'PENDING'\
                                """)
                        .param("state", state)
                        .param("error", error)
                        .param("subject", subject)
                        .update());
    }

    private State stateOf(String subject) {
        String sync =
                jdbc.sql("SELECT idp_sync FROM account WHERE subject = ?")
                        .param(subject)
                        .query(String.class)
                        .optional()
                        .orElse("PENDING");
        return "DONE".equals(sync) ? State.DONE : State.PENDING;
    }

    private static void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "The Authentik call must not run inside a database transaction");
        }
    }
}
