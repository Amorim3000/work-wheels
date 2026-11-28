package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class TenantScopeTest {
    @Test
    void requiresTheRequestedOrganizationToMatchTheCallersOrganization() {
        UUID organizationId = UUID.randomUUID();

        assertThat(TenantScope.requireSameOrganization(organizationId, organizationId))
                .isEqualTo(organizationId);
    }

    @Test
    void rejectsCrossTenantOrganizationRequests() {
        UUID callerOrganizationId = UUID.randomUUID();
        UUID requestedOrganizationId = UUID.randomUUID();

        assertThatThrownBy(() ->
                        TenantScope.requireSameOrganization(
                                callerOrganizationId, requestedOrganizationId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void rejectsMissingOrganizationIds() {
        assertThatThrownBy(() -> TenantScope.requireSameOrganization(null, UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> TenantScope.requireSameOrganization(UUID.randomUUID(), null))
                .isInstanceOf(AccessDeniedException.class);
    }
}
