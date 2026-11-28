package pt.ua.workwheels.iam;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.ClaimAccessor;

/**
 * Who the caller is, whichever way they arrived: a bearer token (principal is the access-token
 * `Jwt`) or the browser session (principal is the `OidcUser` built from the ID token). Both expose
 * the same verified Authentik claims.
 */
public final class Identity {
    private Identity() {}

    public static String subject(Authentication authentication) {
        return claim(authentication, "sub");
    }

    public static String claim(Authentication authentication, String name) {
        if (authentication != null
                && authentication.getPrincipal() instanceof ClaimAccessor claims) {
            return claims.getClaimAsString(name);
        }
        throw new IllegalStateException("The authenticated principal does not carry OIDC claims");
    }
}
