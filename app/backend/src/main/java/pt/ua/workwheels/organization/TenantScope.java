package pt.ua.workwheels.organization;

import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;

/** Explicitly checks that a requested organization is within the caller's tenant. */
final class TenantScope {
    private TenantScope() {}

    static UUID requireSameOrganization(UUID callerOrganizationId, UUID requestedOrganizationId) {
        if (callerOrganizationId == null
                || requestedOrganizationId == null
                || !callerOrganizationId.equals(requestedOrganizationId)) {
            throw new AccessDeniedException(
                    "The requested organization is outside the caller's tenant");
        }
        return requestedOrganizationId;
    }
}
