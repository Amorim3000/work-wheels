package pt.ua.workwheels.organization.api;

import java.util.Optional;
import java.util.UUID;

public interface MembershipService {
    Optional<Membership> findBySubject(String subject);
    Membership requireMembership(String subject, UUID organizationId);

    /**
     * Binds a first-time identity to the membership its invitation prescribed. The role and organization come from the
     * stored invitation, never from the caller; the token only proves which invitation and which email were used.
     */
    default Optional<Membership> bindInvitation(String subject, String invitationId, String role, String email) {
        return Optional.empty();
    }

    /** ADMIN is technical and has no organization: Authentik's admin group is its only provisioning source. */
    default Optional<Membership> provisionAdmin(String subject) {
        return Optional.empty();
    }
}
