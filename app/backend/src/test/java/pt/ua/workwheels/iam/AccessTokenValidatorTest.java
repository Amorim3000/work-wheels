package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class AccessTokenValidatorTest {
    private static Jwt.Builder token() {
        return Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .subject("b6c1a6cb-fbfe-4019-a910-d88b22d261fe");
    }

    @Test
    void acceptsAnAccessTokenCarryingScope() {
        assertThat(
                        new AccessTokenValidator()
                                .validate(token().claim("scope", "openid profile email").build())
                                .hasErrors())
                .isFalse();
    }

    @Test
    void rejectsAnIdTokenWhichHasNoScopeClaim() {
        assertThat(
                        new AccessTokenValidator()
                                .validate(
                                        token().claim("email", "ines.duarte@example.test").build())
                                .hasErrors())
                .isTrue();
        assertThat(
                        new AccessTokenValidator()
                                .validate(token().claim("scope", " ").build())
                                .hasErrors())
                .isTrue();
    }
}
