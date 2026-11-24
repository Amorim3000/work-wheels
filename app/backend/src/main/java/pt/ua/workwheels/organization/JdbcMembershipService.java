package pt.ua.workwheels.organization;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/** Memberships keyed by the Authentik `sub` (the user's immutable UUID), never by username or email. */
@Service
public class JdbcMembershipService implements MembershipService {
    private static final String SELECT = """
            SELECT m.subject, m.role, m.organization_id, m.department_id, o.name AS organization_name, d.name AS department_name
            FROM membership m
            LEFT JOIN organization o ON o.id = m.organization_id
            LEFT JOIN department d ON d.id = m.department_id
            WHERE m.subject = ?""";
    private final JdbcClient jdbc;
    private final Clock clock;

    public JdbcMembershipService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Optional<Membership> findBySubject(String subject) {
        return jdbc.sql(SELECT).param(subject).query((rs, n) -> new Membership(
                rs.getString("subject"), Role.valueOf(rs.getString("role")), rs.getObject("organization_id", UUID.class), rs.getObject("department_id", UUID.class),
                rs.getString("organization_name"), rs.getString("department_name"))).optional();
    }

    @Override
    public Membership requireMembership(String subject, UUID organizationId) {
        Membership membership = findBySubject(subject)
                .orElseThrow(() -> new AccessDeniedException("No local membership exists for the authenticated subject"));
        if (membership.organizationId() == null || !membership.organizationId().equals(organizationId)) {
            throw new AccessDeniedException("The authenticated subject does not belong to the requested organization");
        }
        return membership;
    }

    @Override
    @Transactional
    public Optional<Membership> bindInvitation(String subject, String invitationId, String role, String email) {
        UUID id;
        try {
            id = UUID.fromString(invitationId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        // Single-use: only a PENDING, unexpired invitation whose role and email match the token's claims can be consumed.
        int consumed = jdbc.sql("""
                UPDATE invitation SET status = 'ACCEPTED', accepted_subject = :subject
                WHERE id = :id AND status = 'PENDING' AND role = :role AND lower(email) = lower(:email) AND expires_at > :now""")
                .param("subject", subject).param("id", id).param("role", role).param("email", email)
                .param("now", java.sql.Timestamp.from(clock.instant())).update();
        if (consumed != 1) {
            return Optional.empty();
        }
        jdbc.sql("""
                INSERT INTO membership (subject, role, organization_id, department_id)
                SELECT :subject, role, organization_id, department_id FROM invitation WHERE id = :id""")
                .param("subject", subject).param("id", id).update();
        return findBySubject(subject);
    }

    @Override
    @Transactional
    public Optional<Membership> provisionAdmin(String subject) {
        jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN') ON CONFLICT (subject) DO NOTHING").param(subject).update();
        return findBySubject(subject);
    }
}
