package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;

class JwtValidationTest {
    @Test
    void rejectsTokenWithoutWorkWheelsAudience() {
        var validator = new AudienceValidator("work-wheels-api");
        var token =
                Jwt.withTokenValue("token")
                        .header("alg", "RS256")
                        .subject("marta.oliveira")
                        .audience(List.of("other-api"))
                        .issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(60))
                        .build();

        assertThat(validator.validate(token).hasErrors()).isTrue();
    }

    @Test
    void acceptsTokenWithWorkWheelsAudience() {
        var validator = new AudienceValidator("work-wheels-api");
        var token =
                Jwt.withTokenValue("token")
                        .header("alg", "RS256")
                        .subject("marta.oliveira")
                        .audience(List.of("work-wheels-api"))
                        .issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(60))
                        .build();

        assertThat(validator.validate(token).hasErrors()).isFalse();
    }

    @Test
    void rejectsExpiredTokenOrUnexpectedIssuer() {
        var validator =
                new DelegatingOAuth2TokenValidator<Jwt>(
                        JwtValidators.createDefaultWithIssuer("https://issuer.example.test"),
                        new AudienceValidator("work-wheels-api"));
        var expiredWrongIssuer =
                Jwt.withTokenValue("token")
                        .header("alg", "RS256")
                        .issuer("https://other-issuer.example.test")
                        .subject("marta.oliveira")
                        .audience(List.of("work-wheels-api"))
                        .issuedAt(Instant.now().minusSeconds(120))
                        .expiresAt(Instant.now().minusSeconds(60))
                        .build();

        assertThat(validator.validate(expiredWrongIssuer).hasErrors()).isTrue();
    }
}
