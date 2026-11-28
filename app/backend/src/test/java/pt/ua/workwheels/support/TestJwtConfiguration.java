package pt.ua.workwheels.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import pt.ua.workwheels.iam.AudienceValidator;

/**
 * Replaces only the key source: signature, expiry, issuer and audience are still validated as in
 * production.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestJwtConfiguration {
    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TestTokens.PUBLIC_KEY).build();
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(TestTokens.ISSUER),
                        new AudienceValidator(TestTokens.AUDIENCE),
                        new pt.ua.workwheels.iam.AccessTokenValidator()));
        return decoder;
    }
}
