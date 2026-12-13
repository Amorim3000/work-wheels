package pt.ua.workwheels.iam;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Duration;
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
 *
 * <p>The claims themselves (groups, {@code ww_role}) stay those of the sign-in, so a session also
 * has a maximum age from that sign-in: after it the request is anonymous and the browser signs in
 * again, with fresh claims. The idle timeout alone would let an active session keep a claim that
 * was removed in Authentik for as long as it is used.
 */
final class ProvisionedSessionFilter extends OncePerRequestFilter {
    private final ProvisionedJwtConverter converter;

    private final Duration maxAge;

    ProvisionedSessionFilter(ProvisionedJwtConverter converter, Duration maxAge) {
        this.converter = converter;
        this.maxAge = maxAge;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current instanceof OAuth2AuthenticationToken session
                && session.getPrincipal() instanceof OidcUser user) {
            if (tooOld(user.getIdToken().getIssuedAt())) {
                SecurityContextHolder.clearContext();
                HttpSession http = request.getSession(false);
                if (http != null) {
                    http.invalidate();
                }
                chain.doFilter(request, response);
                return;
            }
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

    /** A sign-in of unknown time is treated as too old. */
    private boolean tooOld(Instant signedInAt) {
        return signedInAt == null || signedInAt.plus(maxAge).isBefore(Instant.now());
    }

    static Jwt asJwt(OidcIdToken idToken) {
        Instant issuedAt = idToken.getIssuedAt() != null ? idToken.getIssuedAt() : Instant.now();
        return Jwt.withTokenValue(idToken.getTokenValue())
                .header("alg", "none")
                .claims(claims -> claims.putAll(idToken.getClaims()))
                .issuedAt(issuedAt)
                .expiresAt(idToken.getExpiresAt() != null ? idToken.getExpiresAt() : issuedAt)
                .build();
    }
}
