package pt.ua.workwheels.organization.api;

import java.util.Optional;
import java.util.UUID;

public interface MembershipService {
    Optional<Membership> findBySubject(String subject);
    Membership requireMembership(String subject, UUID organizationId);
}
