package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class AuthentikAuthoritiesConverterTest {
    @Test
    void convertsOnlyKnownAuthentikGroupsToApplicationRoles() {
        Jwt token =
                Jwt.withTokenValue("token")
                        .header("alg", "RS256")
                        .subject("marta.oliveira")
                        .claim("groups", List.of("work-wheels-employee", "untrusted-group"))
                        .build();

        assertThat(new AuthentikAuthoritiesConverter().convert(token))
                .extracting(authority -> authority.getAuthority())
                .containsExactly("ROLE_EMPLOYEE");
    }

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("2f1c0f0e-0000-4000-8000-000000000001");
    }

    @Test
    void invitationRoleClaimGrantsThatRole() {
        assertThat(
                        new AuthentikAuthoritiesConverter()
                                .convert(token().claim("ww_role", "EMPLOYEE").build()))
                .extracting(a -> a.getAuthority())
                .containsExactly("ROLE_EMPLOYEE");
    }

    @Test
    void roleClaimCanNeverGrantAdminOrUnknownRoles() {
        assertThat(
                        new AuthentikAuthoritiesConverter()
                                .convert(token().claim("ww_role", "ADMIN").build()))
                .isEmpty();
        assertThat(
                        new AuthentikAuthoritiesConverter()
                                .convert(token().claim("ww_role", "ROOT").build()))
                .isEmpty();
    }

    @Test
    void adminComesOnlyFromTheAuthentikGroup() {
        assertThat(
                        new AuthentikAuthoritiesConverter()
                                .convert(
                                        token().claim("groups", List.of("work-wheels-admin"))
                                                .build()))
                .extracting(a -> a.getAuthority())
                .containsExactly("ROLE_ADMIN");
    }
}
