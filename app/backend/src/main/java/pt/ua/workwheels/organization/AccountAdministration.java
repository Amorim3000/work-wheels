package pt.ua.workwheels.organization;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;

/**
 * WW-86 platform administration of accounts (contracts/admin-accounts.md): the platform-wide list,
 * deactivation and the ADMIN / FLEET_MANAGER role change over WW-22's shared service.
 *
 * <p>Scope (research R4, XD-16): the route and role checks have already run when these methods are
 * called. The list and the target lookups are bounded, read-only system-scope reads opened here,
 * before any write transaction; the write transaction runs under the target's own organization
 * scope, set before it begins (TenantTransactionManager binds the scope at begin). System scope is
 * never authorization: it only lets an already authorized admin read identity data that has no
 * tenant of its own.
 *
 * <p>Locks follow XD-17: account FOR UPDATE, then (last-Client-Manager guard) the organization FOR
 * UPDATE, then the booking rows the WW-31 operation takes. Nothing here takes a department, so the
 * WW-23 {@code lockQuota} (organization FOR SHARE, then department) cannot invert it.
 */
@Service
public class AccountAdministration {
    /**
     * Platform administration rows of the shared policy: the WW-86 endpoint acts only with these.
     */
    private static final Set<Role> ADMIN_ROUTE_ROLES = EnumSet.of(Role.ADMIN, Role.FLEET_MANAGER);

    private static final int MAX_PAGE_SIZE = 100;

    /**
     * One entry of the admin list: an account (identified by its {@code subject}) or an invitation
     * (by its {@code id}), never both (WW86-E05, contracts/admin-accounts.md). Absent fields are
     * left out of the JSON.
     */
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record Entry(
            String kind,
            String id,
            String subject,
            String email,
            String name,
            List<Role> roles,
            UUID organizationId,
            String organizationName,
            /** OPERATOR or CLIENT: which roles can apply to this account at all. */
            String organizationKind,
            String status,
            Instant expiresAt) {}

    public record Page(List<Entry> items, int page, int size, long total) {}

    /** Result of a deactivation; {@code cancelledBookings} is 0 on a repeat. */
    public record Deactivation(String subject, String status, int cancelledBookings) {}

    /** Result of a role change: every role the account now holds in its organization. */
    public record RoleChange(String subject, List<Role> roles) {}

    private record Target(String status, UUID organizationId, boolean holdsAdmin) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final MembershipAdministration memberships;
    private final ObjectProvider<PersonBookingsPort> bookings;
    private final AccountIdentitySync sync;
    private final Clock clock;

    AccountAdministration(
            JdbcClient jdbc,
            TransactionTemplate tx,
            MembershipAdministration memberships,
            ObjectProvider<PersonBookingsPort> bookings,
            AccountIdentitySync sync,
            Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.memberships = memberships;
        this.bookings = bookings;
        this.sync = sync;
        this.clock = clock;
    }

    // ---- list (US1) ----

    /**
     * Accounts and pending invitations, filtered and paged in one database query; no Authentik call
     * (FR-003). Name and e-mail are the account profile (Q16, proposal A) or the invitation e-mail.
     */
    public Page list(String query, String status, int page, int size) {
        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int pageNumber = Math.max(page, 0);
        String pattern = query == null || query.isBlank() ? null : likePattern(query);
        List<Entry> items = new ArrayList<>();
        long[] total = {0};
        systemRead(() ->
                jdbc.sql(
                                """
                                WITH entries AS (
                                  SELECT 'ACCOUNT' AS kind, a.subject AS id, a.email, a.display_name AS name,
                                         ARRAY(SELECT m.role FROM membership m WHERE m.subject = a.subject ORDER BY m.role) AS roles,
                                         a.organization_id, o.name AS organization_name, o.kind AS organization_kind,
                                         CASE WHEN a.status = 'ACTIVE' THEN 'ACTIVE'
                                              WHEN a.idp_sync = 'DONE' THEN 'DEACTIVATED'
                                              ELSE 'DEACTIVATED_SYNC_PENDING' END AS status,
                                         CAST(NULL AS timestamptz) AS expires_at
                                  FROM account a LEFT JOIN organization o ON o.id = a.organization_id
                                  UNION ALL
                                  SELECT 'INVITATION', i.id::text, i.email, NULL, ARRAY[i.role],
                                         i.organization_id, o.name, o.kind,
                                         CASE WHEN i.expires_at > :now THEN 'PENDING' ELSE 'EXPIRED' END,
                                         i.expires_at
                                  FROM invitation i LEFT JOIN organization o ON o.id = i.organization_id
                                  WHERE i.status = 'PENDING'
                                )
                                SELECT *, count(*) OVER () AS total FROM entries
                                WHERE (CAST(:pattern AS varchar) IS NULL
                                       OR lower(coalesce(name, '')) LIKE :pattern ESCAPE '\\'
                                       OR lower(coalesce(email, '')) LIKE :pattern ESCAPE '\\')
                                  AND (CAST(:status AS varchar) IS NULL OR status = :status)
                                ORDER BY lower(coalesce(name, email, id)), id
                                LIMIT :limit OFFSET :offset\
                                """)
                        .param("now", Timestamp.from(clock.instant()))
                        .param("pattern", pattern, java.sql.Types.VARCHAR)
                        .param("status", status, java.sql.Types.VARCHAR)
                        .param("limit", pageSize)
                        .param("offset", (long) pageNumber * pageSize)
                        .query((rs, n) -> {
                            total[0] = rs.getLong("total");
                            items.add(entry(rs));
                            return null;
                        })
                        .list());
        if (items.isEmpty() && pageNumber > 0) {
            // Past the last page: the window function gave no row to read the total from.
            total[0] = count(pattern, status);
        }
        return new Page(List.copyOf(items), pageNumber, pageSize, total[0]);
    }

    private static Entry entry(java.sql.ResultSet rs) throws java.sql.SQLException {
        List<Role> roles = new ArrayList<>();
        for (Object r : (Object[]) rs.getArray("roles").getArray()) {
            roles.add(Role.valueOf(r.toString()));
        }
        Timestamp expires = rs.getTimestamp("expires_at");
        boolean invitation = "INVITATION".equals(rs.getString("kind"));
        return new Entry(
                rs.getString("kind"),
                invitation ? rs.getString("id") : null,
                invitation ? null : rs.getString("id"),
                rs.getString("email"),
                rs.getString("name"),
                List.copyOf(roles),
                rs.getObject("organization_id", UUID.class),
                rs.getString("organization_name"),
                rs.getString("organization_kind"),
                rs.getString("status"),
                expires == null ? null : expires.toInstant());
    }

    /**
     * The accounts whose roles a Fleet Manager may change (the {@code PUT .../roles} endpoint), for
     * choosing one. Deliberately not the administrator's list: only a search, only active accounts
     * of an organization, never an ADMIN account, the caller or an invitation.
     */
    public Page roleTargets(String actor, String query, int page, int size) {
        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int pageNumber = Math.max(page, 0);
        String pattern = likePattern(query);
        List<Entry> items = new ArrayList<>();
        long[] total = {0};
        systemRead(() ->
                jdbc.sql(
                                """
                                SELECT 'ACCOUNT' AS kind, a.subject AS id, a.email, a.display_name AS name,
                                       ARRAY(SELECT m.role FROM membership m WHERE m.subject = a.subject ORDER BY m.role) AS roles,
                                       a.organization_id, o.name AS organization_name, o.kind AS organization_kind,
                                       'ACTIVE' AS status, CAST(NULL AS timestamptz) AS expires_at,
                                       count(*) OVER () AS total
                                FROM account a JOIN organization o ON o.id = a.organization_id
                                WHERE a.status = 'ACTIVE' AND NOT a.holds_admin AND a.subject <> :actor
                                  AND (lower(coalesce(a.display_name, '')) LIKE :pattern ESCAPE '\\'
                                       OR lower(split_part(coalesce(a.email, ''), '@', 1)) LIKE :pattern ESCAPE '\\'
                                       OR lower(a.email) = :exact)
                                ORDER BY lower(coalesce(a.display_name, a.email, a.subject)), a.subject
                                LIMIT :limit OFFSET :offset\
                                """)
                        .param("actor", actor)
                        .param("pattern", pattern)
                        .param("exact", query.strip().toLowerCase(Locale.ROOT))
                        .param("limit", pageSize)
                        .param("offset", (long) pageNumber * pageSize)
                        .query((rs, n) -> {
                            total[0] = rs.getLong("total");
                            items.add(entry(rs));
                            return null;
                        })
                        .list());
        return new Page(List.copyOf(items), pageNumber, pageSize, total[0]);
    }

    /** Case-insensitive "contains", with the wildcards of the search text taken literally. */
    private static String likePattern(String query) {
        return "%"
                + query.strip()
                        .toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                + "%";
    }

    private long count(String pattern, String status) {
        return systemRead(() ->
                jdbc.sql(
                                """
                                SELECT count(*) FROM (
                                  SELECT a.display_name AS name, a.email,
                                         CASE WHEN a.status = 'ACTIVE' THEN 'ACTIVE' WHEN a.idp_sync = 'DONE' THEN 'DEACTIVATED'
                                              ELSE 'DEACTIVATED_SYNC_PENDING' END AS status
                                  FROM account a
                                  UNION ALL
                                  SELECT NULL, i.email, CASE WHEN i.expires_at > :now THEN 'PENDING' ELSE 'EXPIRED' END
                                  FROM invitation i WHERE i.status = 'PENDING') e
                                WHERE (CAST(:pattern AS varchar) IS NULL
                                       OR lower(coalesce(name, '')) LIKE :pattern ESCAPE '\\'
                                       OR lower(coalesce(email, '')) LIKE :pattern ESCAPE '\\')
                                  AND (CAST(:status AS varchar) IS NULL OR status = :status)\
                                """)
                        .param("now", Timestamp.from(clock.instant()))
                        .param("pattern", pattern, java.sql.Types.VARCHAR)
                        .param("status", status, java.sql.Types.VARCHAR)
                        .query(Long.class)
                        .single());
    }

    // ---- deactivation (US2) ----

    /**
     * Deactivates {@code subject} on behalf of the admin {@code actor} (WW86-E02). One local
     * transaction under the target's organization scope: account lock, last-Client-Manager guard,
     * active trip, cancellation of bookings without trip, status. The Authentik disable runs after
     * the commit, outside any transaction. Idempotent: a repeat returns the current state, cancels
     * nothing and may trigger one more synchronization attempt.
     */
    public Deactivation deactivate(String actor, String subject) {
        requireNoTransaction();
        Target target = lookup(subject);
        if (target.holdsAdmin() || subject.equals(actor)) {
            throw new MembershipRefusal(
                    Code.TARGET_NOT_ALLOWED, "This account cannot be deactivated here");
        }
        Deactivation local = null;
        for (int attempt = 0; local == null; attempt++) {
            UUID scope = target.organizationId();
            try {
                local = inScopeOf(scope, () -> deactivateLocally(actor, subject, scope));
            } catch (ScopeChanged e) {
                // The account joined an organization between the lookup and the lock (an account
                // without one gets it at its first membership, V17): run again in the right scope,
                // so the last-Client-Manager guard and the booking effects see its rows.
                if (attempt == 2) {
                    throw new IllegalStateException(
                            "organization of " + subject + " kept changing");
                }
                target = lookup(subject);
            }
        }
        if ("DEACTIVATED".equals(local.status())) {
            return local;
        }
        AccountIdentitySync.State state = sync.attemptNow(subject);
        return new Deactivation(
                subject,
                state == AccountIdentitySync.State.DONE
                        ? "DEACTIVATED"
                        : "DEACTIVATED_SYNC_PENDING",
                local.cancelledBookings());
    }

    /** The account's organization differs from the scope the transaction was opened with. */
    private static final class ScopeChanged extends RuntimeException {
        ScopeChanged() {
            super(null, null, false, false);
        }
    }

    private Deactivation deactivateLocally(String actor, String subject, UUID scope) {
        return tx.execute(status -> {
            Target locked =
                    jdbc.sql(
                                    "SELECT status, organization_id, holds_admin, idp_sync FROM account WHERE subject = ? FOR UPDATE")
                            .param(subject)
                            .query((rs, n) ->
                                    new Target(
                                            "DEACTIVATED".equals(rs.getString(1))
                                                    ? ("DONE".equals(rs.getString(4))
                                                            ? "DEACTIVATED"
                                                            : "DEACTIVATED_SYNC_PENDING")
                                                    : "ACTIVE",
                                            rs.getObject(2, UUID.class),
                                            rs.getBoolean(3)))
                            .optional()
                            .orElseThrow(() -> notFound());
            if (locked.holdsAdmin()) {
                throw new MembershipRefusal(
                        Code.TARGET_NOT_ALLOWED, "This account cannot be deactivated here");
            }
            if (!"ACTIVE".equals(locked.status())) {
                return new Deactivation(subject, locked.status(), 0);
            }
            // Once set, the organization never changes (V17); it can still go from none to one
            // before this lock, and then this scope would hide the account's rows.
            if (!java.util.Objects.equals(locked.organizationId(), scope)) {
                throw new ScopeChanged();
            }
            if (locked.organizationId() != null && holdsClientManager(subject)) {
                // D-WW22-02 (Pending PO approval): locks the organization after the account.
                memberships.requireAnotherActiveClientManager(locked.organizationId(), subject);
            }
            int cancelled = bookingEffects(subject);
            jdbc.sql(
                            """
                            UPDATE account SET status = 'DEACTIVATED', deactivated_at = :now, deactivated_by = :actor,
                                   idp_sync = 'PENDING', idp_attempts = 0, idp_last_attempt_at = NULL,
                                   idp_last_error = NULL, version = version + 1
                            WHERE subject = :subject\
                            """)
                    .param("now", Timestamp.from(clock.instant()))
                    .param("actor", actor)
                    .param("subject", subject)
                    .update();
            return new Deactivation(subject, "DEACTIVATED_SYNC_PENDING", cancelled);
        });
    }

    /**
     * D-10 / WW86-D03 through the booking contract (WW-30/31/87), in this transaction after the
     * account and organization locks. Without a booking module no booking or trip can exist, so
     * nothing is called and nothing is pretended: there is no production no-op implementation, and
     * {@code ArchitectureTest} fails as soon as booking classes exist without one.
     */
    private int bookingEffects(String subject) {
        PersonBookingsPort port = bookings.getIfAvailable();
        if (port == null) {
            return 0;
        }
        if (port.hasActiveTrip(subject)) {
            throw new MembershipRefusal(Code.ACTIVE_TRIP, "The person has a trip in progress");
        }
        return port.cancelBookingsWithoutTrip(subject);
    }

    private boolean holdsClientManager(String subject) {
        return jdbc.sql(
                                "SELECT count(*) FROM membership WHERE subject = ? AND role = 'CLIENT_MANAGER'")
                        .param(subject)
                        .query(Long.class)
                        .single()
                > 0;
    }

    // ---- role change (US3) ----

    /**
     * {@code PUT /api/v1/admin/accounts/{subject}/roles}: the actor's admin-route rows of the
     * shared policy (ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER,
     * TECHNICIAN), applied by WW-22's shared service in the target's own organization. Never moves
     * the account and never touches ADMIN; the shared service's codes pass through unchanged.
     */
    public RoleChange changeRoles(
            String actor, Set<Role> actorRoles, String subject, Set<Role> roles) {
        requireNoTransaction();
        Target target = lookup(subject);
        if (target.organizationId() == null && !target.holdsAdmin()) {
            throw notFound();
        }
        if (target.holdsAdmin()) {
            throw new MembershipRefusal(
                    Code.TARGET_NOT_ALLOWED, "This change is outside the caller's authority");
        }
        Set<Role> acting = EnumSet.noneOf(Role.class);
        actorRoles.stream().filter(ADMIN_ROUTE_ROLES::contains).forEach(acting::add);
        MembershipAdministration.Member member =
                TenantContext.call(
                        Scope.of(target.organizationId()),
                        () ->
                                memberships.apply(
                                        actor,
                                        acting,
                                        target.organizationId(),
                                        subject,
                                        null,
                                        roles));
        return new RoleChange(subject, member.roles());
    }

    // ---- shared ----

    /** The bounded system-scope target read (research R4, reads 2 and 4), before any write. */
    private Target lookup(String subject) {
        return systemRead(() ->
                        jdbc.sql(
                                        "SELECT status, organization_id, holds_admin FROM account WHERE subject = ?")
                                .param(subject)
                                .query((rs, n) ->
                                        new Target(
                                                rs.getString(1),
                                                rs.getObject(2, UUID.class),
                                                rs.getBoolean(3)))
                                .optional())
                .orElseThrow(AccountAdministration::notFound);
    }

    private <T> T systemRead(Supplier<T> work) {
        requireNoTransaction();
        return TenantContext.system(() ->
                tx.execute(status -> {
                    status.setRollbackOnly();
                    return work.get();
                }));
    }

    private <T> T inScopeOf(UUID organization, Supplier<T> work) {
        return organization == null ? work.get() : TenantContext.call(Scope.of(organization), work);
    }

    private static MembershipRefusal notFound() {
        return new MembershipRefusal(Code.MEMBER_NOT_FOUND, "Member not found");
    }

    private static void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "Account administration opens its own scoped transactions");
        }
    }
}
