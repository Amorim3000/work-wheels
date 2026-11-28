package pt.ua.workwheels.iam;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Authentik signs ID tokens and access tokens with the same key, issuer and audience. Only access
 * tokens carry the `scope` claim, so an ID token (which the SPA holds for logout hints) is rejected
 * as an API credential.
 */
public final class AccessTokenValidator implements OAuth2TokenValidator<Jwt> {
    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String scope = token.getClaimAsString("scope");
        if (scope != null && !scope.isBlank()) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "Only access tokens are accepted", null));
    }
}
