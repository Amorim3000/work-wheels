package pt.ua.workwheels.support;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

/**
 * The session the web application has after signing in: its principal is an OidcUser built from
 * ID-token claims, and there is no Bearer token.
 */
public final class BrowserLogin {
    private BrowserLogin() {}

    public static MockHttpSession employee(String subject) {
        var authorities = List.of(new SimpleGrantedAuthority("OIDC_USER"));
        var idToken =
                new OidcIdToken(
                        "id-token",
                        Instant.now(),
                        Instant.now().plusSeconds(300),
                        Map.of("sub", subject, "groups", List.of("work-wheels-employee")));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(
                        new OAuth2AuthenticationToken(
                                new DefaultOidcUser(authorities, idToken),
                                authorities,
                                "authentik")));
        return session;
    }
}
