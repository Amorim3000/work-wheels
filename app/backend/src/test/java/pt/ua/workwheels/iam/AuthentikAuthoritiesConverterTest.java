package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class AuthentikAuthoritiesConverterTest {
    @Test
    void convertsOnlyKnownAuthentikGroupsToApplicationRoles() {
        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("marta.oliveira")
                .claim("groups", List.of("work-wheels-employee", "untrusted-group"))
                .build();

        assertThat(new AuthentikAuthoritiesConverter().convert(token))
                .extracting(authority -> authority.getAuthority())
                .containsExactly("ROLE_EMPLOYEE");
    }
}
