package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class LocalMembershipServiceTest {
    @Test
    void rejectsSubjectFromAnotherOrganization() {
        var memberships = new LocalMembershipService();

        assertThatThrownBy(() -> memberships.requireMembership(
                        "marta.oliveira", UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531")))
                .isInstanceOf(AccessDeniedException.class);
    }
}
