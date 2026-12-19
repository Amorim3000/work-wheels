package pt.ua.workwheels.organization.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipService {
    /**
     * Every role the identity holds, one membership each: a person may hold several (e.g.
     * FLEET_MANAGER and ADMIN). Empty when the subject is not provisioned.
     */
    List<Membership> findBySubject(String subject);

    /** The subject's membership in that organization; AccessDenied when it holds none there. */
    Membership requireMembership(String subject, UUID organizationId);

    /**
     * WW-85 AC5: whether an account exists for this subject and is deactivated, whatever the state
     * of its synchronization with the identity provider. False for a subject without an account (an
     * invited person at the first sign-in). Asked at the sign-in callback, because {@link
     * #findBySubject} is empty both for a deactivated and for a never provisioned person.
     *
     * <p>Abstract on purpose: a default answer of false would let a deactivated person sign in. A
     * failed read throws, and the caller must then refuse the sign-in.
     */
    boolean isDeactivated(String subject);

    /**
     * WW-22, BR19: the department a booking accepted now for this subject is attributed to. Empty
     * when the subject has no EMPLOYEE role. Booking (WW-30) stores it at acceptance and never
     * changes it (contracts/organization-api.md).
     */
    default Optional<UUID> bookingDepartmentOf(String subject) {
        return findBySubjectAndRole(subject, Role.EMPLOYEE).map(Membership::departmentId);
    }

    /**
     * Every membership with this role, for pickers (e.g. the technicians a ticket can be assigned
     * to). Empty by default; implementations backed by storage override it.
     */
    default List<Membership> findByRole(Role role) {
        return List.of();
    }

    /**
     * Like {@link #findByRole} but only members of the operator organization: technicians work for
     * the operator, so a technician of a client organization is never offered or accepted.
     */
    default List<Membership> findOperatorMembersByRole(Role role) {
        return List.of();
    }

    default Optional<Membership> findBySubjectAndRole(String subject, Role role) {
        return findBySubject(subject).stream().filter(m -> m.role() == role).findFirst();
    }

    /**
     * Binds a first-time identity to the membership its invitation prescribed. The role and
     * organization come from the stored invitation, never from the caller; the token only proves
     * which invitation and which email were used.
     */
    default Optional<Membership> bindInvitation(
            String subject, String invitationId, String role, String email) {
        return Optional.empty();
    }

    /**
     * ADMIN is technical and has no organization: Authentik's admin group is its only provisioning
     * source. Returns the ADMIN membership. Rule in force (ADR 0014): added to a new subject or to
     * an active operator account that lacks it; never to a deactivated account (WW-86 FR-011) nor
     * to a client account (WW-22 invariant).
     */
    default Optional<Membership> provisionAdmin(String subject) {
        return Optional.empty();
    }

    /**
     * WW-86 Q12, option A (Open, team decision with the ADR 0014 amendment; used only under {@code
     * business-role-authority=MEMBERSHIPS}): ADMIN from the Authentik group only when the subject
     * has no account yet, so a removed ADMIN is never re-created by a stale claim.
     */
    default Optional<Membership> provisionFirstAdmin(String subject) {
        return Optional.empty();
    }

    /**
     * Stores the profile (name, e-mail) of a verified sign-in on the subject's existing account,
     * for the admin list (WW-86 Q16, proposal A). Never creates an account.
     */
    default void recordProfile(String subject, String email, String name) {}
}
