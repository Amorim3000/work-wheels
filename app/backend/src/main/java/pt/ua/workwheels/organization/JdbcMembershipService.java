package pt.ua.workwheels.organization;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * Memberships keyed by the Authentik `sub` (the user's immutable UUID) and role, never by username
 * or email: one row per role held.
 */
@Service
public class JdbcMembershipService implements MembershipService {
    private static final Logger log = LoggerFactory.getLogger(JdbcMembershipService.class);
    private static final String SELECT =
            """
            SELECT m.subject, m.role, m.organization_id, m.department_id, o.name AS organization_name, d.name AS department_name
            FROM membership m
            JOIN account a ON a.subject = m.subject AND a.status = 'ACTIVE'
            LEFT JOIN organization o ON o.id = m.organization_id
            LEFT JOIN department d ON d.id = m.department_id
            WHERE m.subject = ?
            ORDER BY m.role\
            """;
    private static final String SELECT_BY_ROLE =
            """
            SELECT m.subject, m.role, m.organization_id, m.department_id, o.name AS organization_name, d.name AS department_name
            FROM membership m
            JOIN account a ON a.subject = m.subject AND a.status = 'ACTIVE'
            LEFT JOIN organization o ON o.id = m.organization_id
            LEFT JOIN department d ON d.id = m.department_id
            WHERE m.role = ?
            ORDER BY d.name, m.subject\
            """;
    private static final String SELECT_OPERATOR_BY_ROLE =
            """
            SELECT m.subject, m.role, m.organization_id, m.department_id, o.name AS organization_name, d.name AS department_name
            FROM membership m
            JOIN organization o ON o.id = m.organization_id AND o.kind = 'OPERATOR'
            JOIN account a ON a.subject = m.subject AND a.status = 'ACTIVE'
            LEFT JOIN department d ON d.id = m.department_id
            WHERE m.role = ?
            ORDER BY d.name, m.subject\
            """;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public JdbcMembershipService(JdbcClient jdbc, Clock clock, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = tx;
    }

    /**
     * Authority lookup (role gate, tenant filter, /me): the memberships of an ACTIVE account only.
     * A deactivated account keeps its memberships (WW86-E01) but this lookup returns none, so it
     * gets no authority from the next request (WW-86 FR-011). Management reads that must still list
     * a deactivated person read the account status themselves.
     *
     * <p>Identity lookup keyed by the authenticated subject (research R6, XD-16). From
     * authentication, the tenant filter and /me it runs before any tenant is known, so it is a
     * bounded, read-only system-scope read of that one subject's rows. Inside a running transaction
     * it reads in the caller's scope instead (a client manager sees his own rows).
     */
    @Override
    public List<Membership> findBySubject(String subject) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            return select(subject);
        }
        return inSystemScope(() -> select(subject));
    }

    /**
     * The system scope opens its own transaction: never inside a running one, where the scope of
     * the running transaction would silently apply instead.
     */
    private <T> T inSystemScope(java.util.function.Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "Identity provisioning runs in its own system-scope transaction");
        }
        return TenantContext.system(() -> tx.execute(status -> work.get()));
    }

    private List<Membership> select(String subject) {
        return jdbc.sql(SELECT)
                .param(subject)
                .query((rs, n) ->
                        new Membership(
                                rs.getString("subject"),
                                Role.valueOf(rs.getString("role")),
                                rs.getObject("organization_id", UUID.class),
                                rs.getObject("department_id", UUID.class),
                                rs.getString("organization_name"),
                                rs.getString("department_name")))
                .list();
    }

    // A transaction, so the caller's tenant scope applies (row-level security since WW-22).
    @Override
    @Transactional(readOnly = true)
    public List<Membership> findByRole(Role role) {
        return jdbc.sql(SELECT_BY_ROLE)
                .param(role.name())
                .query((rs, n) ->
                        new Membership(
                                rs.getString("subject"),
                                Role.valueOf(rs.getString("role")),
                                rs.getObject("organization_id", UUID.class),
                                rs.getObject("department_id", UUID.class),
                                rs.getString("organization_name"),
                                rs.getString("department_name")))
                .list();
    }

    /**
     * Like {@link #findBySubject}: inside a transaction it reads in the caller's scope, otherwise
     * in its own system-scope transaction. Since V16 the membership table has row-level security,
     * so a read with no scope at all would see no rows (the technician picker and the assignment
     * check call this outside a transaction).
     */
    @Override
    public List<Membership> findOperatorMembersByRole(Role role) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            return selectOperatorMembersByRole(role);
        }
        return inSystemScope(() -> selectOperatorMembersByRole(role));
    }

    private List<Membership> selectOperatorMembersByRole(Role role) {
        return jdbc.sql(SELECT_OPERATOR_BY_ROLE)
                .param(role.name())
                .query((rs, n) ->
                        new Membership(
                                rs.getString("subject"),
                                Role.valueOf(rs.getString("role")),
                                rs.getObject("organization_id", UUID.class),
                                rs.getObject("department_id", UUID.class),
                                rs.getString("organization_name"),
                                rs.getString("department_name")))
                .list();
    }

    @Override
    public Membership requireMembership(String subject, UUID organizationId) {
        List<Membership> held = findBySubject(subject);
        if (held.isEmpty()) {
            throw new AccessDeniedException(
                    "No local membership exists for the authenticated subject");
        }
        return held.stream()
                .filter(m ->
                        m.organizationId() != null && m.organizationId().equals(organizationId))
                .findFirst()
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "The requested organization is outside the caller's tenant"));
    }

    /**
     * First sign-in after an invitation, before any tenant is known: a system-scope transaction
     * bounded to the invitation named by the verified token and to the token's subject (research
     * R6).
     */
    @Override
    public Optional<Membership> bindInvitation(
            String subject, String invitationId, String role, String email) {
        try {
            return inSystemScope(() -> bind(subject, invitationId, role, email));
        } catch (DataIntegrityViolationException e) {
            log.warn(
                    "Rejected invitation {} binding for subject {}: {}",
                    invitationId,
                    subject,
                    e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<Membership> bind(
            String subject, String invitationId, String role, String email) {
        UUID id;
        try {
            id = UUID.fromString(invitationId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        // WW-86 FR-011: an existing account is locked first (XD-17: account before anything else)
        // and a deactivated one is never provisioned again, whatever invitation the token names.
        // The lock also serializes this binding with a concurrent deactivation of the subject.
        if (lockedStatus(subject).filter("DEACTIVATED"::equals).isPresent()) {
            return Optional.empty();
        }
        // Single-use: only a PENDING, unexpired invitation whose role and email match the token's
        // claims can be consumed.
        int consumed =
                jdbc.sql(
                                """
                                UPDATE invitation SET status = 'ACCEPTED', accepted_subject = :subject
                                WHERE id = :id AND status = 'PENDING' AND role = :role AND lower(email) = lower(:email) AND expires_at > :now\
                                """)
                        .param("subject", subject)
                        .param("id", id)
                        .param("role", role)
                        .param("email", email)
                        .param("now", java.sql.Timestamp.from(clock.instant()))
                        .update();
        if (consumed != 1) {
            // Idempotent for the identity that already consumed it: concurrent first requests of a
            // new user race here, and the
            // loser (whose UPDATE re-checked the row after the winner committed) must see the
            // membership, not "not provisioned".
            boolean ownedBySubject =
                    jdbc.sql(
                                            """
                                            SELECT count(*) FROM invitation
                                            WHERE id = :id AND status = 'ACCEPTED' AND accepted_subject = :subject AND role = :role AND lower(email) = lower(:email)\
                                            """)
                                    .param("id", id)
                                    .param("subject", subject)
                                    .param("role", role)
                                    .param("email", email)
                                    .query(Long.class)
                                    .single()
                            > 0;
            return ownedBySubject
                    ? findBySubjectAndRole(subject, Role.valueOf(role))
                    : Optional.empty();
        }
        ensureAccount(subject, email);
        jdbc.sql(
                        """
                        INSERT INTO membership (subject, role, organization_id, department_id)
                        SELECT :subject, role, organization_id, department_id FROM invitation WHERE id = :id\
                        """)
                .param("subject", subject)
                .param("id", id)
                .update();
        return findBySubjectAndRole(subject, Role.valueOf(role));
    }

    /**
     * ADMIN has no organization (its row is visible only in the cross-organization scope): a
     * system-scope transaction bounded to the token's subject (research R6).
     */
    @Override
    public Optional<Membership> provisionAdmin(String subject) {
        try {
            return inSystemScope(() -> provisionAdminRow(subject, false));
        } catch (DataIntegrityViolationException e) {
            log.warn("Rejected ADMIN provisioning for subject {}: {}", subject, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<Membership> provisionFirstAdmin(String subject) {
        return inSystemScope(() -> provisionAdminRow(subject, true));
    }

    /**
     * A new subject gets its account and ADMIN in one transaction; two concurrent first requests
     * meet on the account key and the second finds what the first committed. For an existing
     * account the row is locked first (XD-17 order), so a concurrent deactivation either commits
     * before (nothing is added) or waits for this transaction; ADMIN is added only to an active
     * account outside any client organization, and only under the rule in force ({@code
     * firstOnly=false}, see {@link MembershipService#provisionFirstAdmin}).
     */
    private Optional<Membership> provisionAdminRow(String subject, boolean firstOnly) {
        int created =
                jdbc.sql(
                                "INSERT INTO account (subject) VALUES (?) ON CONFLICT (subject) DO NOTHING")
                        .param(subject)
                        .update();
        if (created == 1) {
            jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                    .param(subject)
                    .update();
        } else {
            boolean eligible =
                    jdbc.sql(
                                    """
                                    SELECT a.status = 'ACTIVE' AND coalesce(o.kind, 'OPERATOR') = 'OPERATOR'
                                    FROM account a LEFT JOIN organization o ON o.id = a.organization_id
                                    WHERE a.subject = ? FOR UPDATE OF a\
                                    """)
                            .param(subject)
                            .query(Boolean.class)
                            .single();
            if (eligible && !firstOnly) {
                jdbc.sql(
                                "INSERT INTO membership (subject, role) VALUES (?, 'ADMIN') ON CONFLICT (subject, role) DO NOTHING")
                        .param(subject)
                        .update();
            }
        }
        return findBySubjectAndRole(subject, Role.ADMIN);
    }

    /**
     * WW-86 foundation: every provisioned subject has its account (status ACTIVE), created in the
     * same transaction as its first membership; the membership's foreign key requires it. The
     * e-mail is the one the invitation was sent to and the verified token carries (Q16, proposal A:
     * profile from verified sources only).
     */
    private void ensureAccount(String subject, String email) {
        jdbc.sql(
                        "INSERT INTO account (subject, email) VALUES (?, ?) ON CONFLICT (subject) DO NOTHING")
                .params(subject, email)
                .update();
    }

    /** The account row locked FOR UPDATE, first in the XD-17 order; empty when none exists. */
    private Optional<String> lockedStatus(String subject) {
        return jdbc.sql("SELECT status FROM account WHERE subject = ? FOR UPDATE")
                .param(subject)
                .query(String.class)
                .optional();
    }

    /**
     * Q16, proposal A (Open, owner WW-85 with WW-86): the admin list shows the name and e-mail of
     * the last verified sign-in. Only claims of a token Authentik signed reach here; nothing is
     * written when they did not change, and a claim that is absent never erases a stored value.
     */
    @Override
    public void recordProfile(String subject, String email, String name) {
        if (email == null && name == null) {
            return;
        }
        inSystemScope(() ->
                jdbc.sql(
                                """
                                UPDATE account SET email = coalesce(:email, email), display_name = coalesce(:name, display_name)
                                WHERE subject = :subject
                                  AND (email IS DISTINCT FROM coalesce(:email, email) OR display_name IS DISTINCT FROM coalesce(:name, display_name))\
                                """)
                        .param("email", email)
                        .param("name", name)
                        .param("subject", subject)
                        .update());
    }
}
