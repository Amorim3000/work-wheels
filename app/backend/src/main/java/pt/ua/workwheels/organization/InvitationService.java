package pt.ua.workwheels.organization;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.web.Conflict;

/**
 * Provisioning policy. The inviter's role decides which roles may be invited and where; role and
 * organization are never read from the invitee's side, and the invitation's fixed data is only
 * writable by this service.
 */
@Service
public class InvitationService {
    static final Duration VALIDITY = Duration.ofHours(72);
    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(InvitationService.class);

    public record Command(
            String email, String name, Role role, UUID organizationId, UUID departmentId) {}

    public record Created(UUID id, String email, Role role, Instant expiresAt) {}

    private final JdbcClient jdbc;
    private final AuthentikClient authentik;
    private final Organizations organizations;
    private final MembershipService memberships;
    private final InvitationMailer mailer;
    private final Clock clock;

    InvitationService(
            JdbcClient jdbc,
            AuthentikClient authentik,
            Organizations organizations,
            MembershipService memberships,
            InvitationMailer mailer,
            Clock clock) {
        this.jdbc = jdbc;
        this.authentik = authentik;
        this.organizations = organizations;
        this.memberships = memberships;
        this.mailer = mailer;
        this.clock = clock;
    }

    @Transactional
    public Created invite(String inviterSubject, Set<Role> inviterRoles, Command command) {
        Target target = authorize(inviterSubject, inviterRoles, command);
        String email = command.email().strip().toLowerCase(java.util.Locale.ROOT);
        if (authentik.userExists(email)) {
            throw new Conflict("IDENTITY_EXISTS");
        }
        retireExpired(email);
        UUID id = UUID.randomUUID();
        Instant expires = clock.instant().plus(VALIDITY);
        try {
            jdbc.sql(
                            """
                            INSERT INTO invitation (id, authentik_invitation, email, role, organization_id, department_id, invited_by, status, expires_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)\
                            """)
                    .params(
                            id,
                            id,
                            email,
                            command.role().name(),
                            target.organizationId(),
                            target.departmentId(),
                            inviterSubject,
                            java.sql.Timestamp.from(expires))
                    .update();
        } catch (DuplicateKeyException e) {
            throw new Conflict("INVITATION_PENDING");
        }
        // Authentik is not part of the local transaction: if it rolls back for any reason (mail
        // failure, a failed commit after
        // the mail went out, a lost response to the create call), the invitation is withdrawn there
        // too, so no live link points
        // at a row that does not exist. Registered before the call: the token is not known when the
        // response is lost, then the
        // deterministic name finds it.
        String name = "ww-" + id;
        AtomicReference<UUID> created = new AtomicReference<>();
        withdrawOnRollback(name, created);
        // Fixed data is the only source of the new account's identity, role and invitation link.
        UUID token =
                authentik.createInvitation(
                        name,
                        expires,
                        Map.of(
                                "username",
                                email,
                                "email",
                                email,
                                "name",
                                command.name().strip(),
                                "attributes.ww_role",
                                command.role().name(),
                                "attributes.ww_invite",
                                id.toString()));
        created.set(token);
        jdbc.sql("UPDATE invitation SET authentik_invitation = ? WHERE id = ?")
                .params(token, id)
                .update();
        mailer.send(email, command.name().strip(), token);
        return new Created(id, email, command.role(), expires);
    }

    /**
     * An expired PENDING invitation must not block the address forever: it is revoked, here and in
     * Authentik, before a new one is issued.
     */
    private void retireExpired(String email) {
        var now = java.sql.Timestamp.from(clock.instant());
        var expired =
                jdbc.sql(
                                "SELECT authentik_invitation FROM invitation WHERE lower(email) = ? AND status = 'PENDING' AND expires_at <= ?")
                        .params(email, now)
                        .query(UUID.class)
                        .list();
        if (expired.isEmpty()) {
            return;
        }
        jdbc.sql(
                        "UPDATE invitation SET status = 'REVOKED' WHERE lower(email) = ? AND status = 'PENDING' AND expires_at <= ?")
                .params(email, now)
                .update();
        // Authentik is not part of this transaction: delete there only once the revocation is
        // committed.
        afterCommit(() -> expired.forEach(authentik::deleteInvitation));
    }

    private static void afterCommit(Runnable action) {
        register(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        action.run();
                    }
                });
    }

    private void withdrawOnRollback(String name, AtomicReference<UUID> token) {
        register(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        // Only a known rollback: with STATUS_UNKNOWN the row may have committed and
                        // the mailed link must stay valid.
                        if (status == STATUS_ROLLED_BACK) {
                            UUID known = token.get();
                            if (known != null) {
                                authentik.deleteInvitation(known);
                            } else {
                                authentik.deleteInvitationNamed(name);
                            }
                        } else if (status == STATUS_UNKNOWN) {
                            LOG.warn(
                                    "Invitation transaction outcome unknown; Authentik invitation {} was kept and may need manual cleanup",
                                    name);
                        }
                    }
                });
    }

    /**
     * invite() is @Transactional: without synchronization the Authentik calls could not follow the
     * local outcome.
     */
    private static void register(TransactionSynchronization synchronization) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Invitations must be issued inside a transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(synchronization);
    }

    private record Target(UUID organizationId, UUID departmentId) {}

    private Target authorize(String inviterSubject, Set<Role> inviterRoles, Command command) {
        Role role = command.role();
        if (role == null || role == Role.ADMIN) {
            throw new AccessDeniedException("This role cannot be invited");
        }
        if (inviterRoles.contains(Role.ADMIN)
                && (role == Role.FLEET_MANAGER || role == Role.CLIENT_MANAGER)) {
            return role == Role.FLEET_MANAGER ? operatorTarget() : clientTarget(command);
        }
        if (inviterRoles.contains(Role.FLEET_MANAGER) && role == Role.CLIENT_MANAGER) {
            return clientTarget(command);
        }
        if (inviterRoles.contains(Role.FLEET_MANAGER) && role == Role.TECHNICIAN) {
            return operatorTarget();
        }
        if (inviterRoles.contains(Role.CLIENT_MANAGER) && role == Role.EMPLOYEE) {
            Membership own =
                    memberships
                            .findBySubjectAndRole(inviterSubject, Role.CLIENT_MANAGER)
                            .filter(m -> m.organizationId() != null)
                            .orElseThrow(() ->
                                    new AccessDeniedException("The inviter has no organization"));
            if (command.organizationId() != null) {
                TenantScope.requireSameOrganization(own.organizationId(), command.organizationId());
            }
            UUID department =
                    command.departmentId() != null ? command.departmentId() : own.departmentId();
            if (department == null
                    || !organizations.departmentBelongsTo(department, own.organizationId())) {
                throw new AccessDeniedException(
                        "The department is not part of the inviter's organization");
            }
            return new Target(own.organizationId(), department);
        }
        throw new AccessDeniedException("This role cannot invite the requested role");
    }

    private Target operatorTarget() {
        UUID org = organizations.operatorOrganization();
        UUID department =
                organizations
                        .find(org)
                        .map(Organizations.OrganizationView::defaultDepartmentId)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "The operator organization has no default department"));
        return new Target(org, department);
    }

    private Target clientTarget(Command command) {
        if (command.organizationId() == null) {
            throw new IllegalArgumentException("organizationId is required for a client manager");
        }
        var org =
                organizations
                        .find(command.organizationId())
                        .filter(o -> "CLIENT".equals(o.kind()))
                        .orElseThrow(
                                () -> new IllegalArgumentException("unknown client organization"));
        if (org.defaultDepartmentId() == null) {
            throw new IllegalStateException("The client organization has no default department");
        }
        return new Target(org.id(), org.defaultDepartmentId());
    }

    /**
     * Resolves the membership for a token's invitation claims, consuming the invitation exactly
     * once.
     */
    public Optional<Membership> bind(
            String subject, String invitationId, String role, String email) {
        return memberships.bindInvitation(subject, invitationId, role, email);
    }
}
