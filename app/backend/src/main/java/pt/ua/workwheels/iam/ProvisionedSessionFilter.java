package pt.ua.workwheels.iam;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Browser-session counterpart of the bearer path's {@link ProvisionedJwtConverter}: on every
 * request the session's ID-token claims go through the same membership gate, so a revoked or
 * changed membership applies immediately instead of at the next sign-in. The refreshed
 * authentication lives for this request only; the session keeps the original sign-in result.
 */
final class ProvisionedSessionFilter extends OncePerRequestFilter {
    private final ProvisionedJwtConverter converter;

    ProvisionedSessionFilter(ProvisionedJwtConverter converter) {
        this.converter = converter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current instanceof OAuth2AuthenticationToken session
                && session.getPrincipal() instanceof OidcUser user) {
            SecurityContext refreshed = SecurityContextHolder.createEmptyContext();
            refreshed.setAuthentication(
                    new OAuth2AuthenticationToken(
                            user,
                            converter.authorities(asJwt(user.getIdToken())),
                            session.getAuthorizedClientRegistrationId()));
            SecurityContextHolder.setContext(refreshed);
        }
        chain.doFilter(request, response);
    }

    private static Jwt asJwt(OidcIdToken idToken) {
        Instant issuedAt = idToken.getIssuedAt() != null ? idToken.getIssuedAt() : Instant.now();
        return Jwt.withTokenValue(idToken.getTokenValue())
                .header("alg", "none")
                .claims(claims -> claims.putAll(idToken.getClaims()))
                .issuedAt(issuedAt)
                .expiresAt(idToken.getExpiresAt() != null ? idToken.getExpiresAt() : issuedAt)
                .build();
    }
}
