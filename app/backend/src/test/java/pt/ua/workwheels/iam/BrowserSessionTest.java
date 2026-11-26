package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.api.MeController;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/** The browser-session chain of the BFF (ADR 0014): cookie session, CSRF, membership gate, redirects and logout. */
@WebMvcTest(controllers = MeController.class)
@Import({SecurityConfiguration.class, BrowserSecurityConfiguration.class, BrowserSessionTest.MutatingEndpoint.class})
class BrowserSessionTest {
    /** Stands in for any mutating, role-gated endpoint (the real one is route-gated to FLEET_MANAGER). */
    @RestController
    static class MutatingEndpoint {
        @PostMapping("/api/v1/vehicles")
        String create() {
            return "created";
        }
    }

    private static final UUID ORGANIZATION = UUID.fromString("1b7dc391-42ea-4c20-b19a-88d922a32c11");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository registrations;
    @MockitoBean
    private MembershipService memberships;
    @MockitoBean
    private JwtDecoder jwtDecoder;

    private static Membership fleetManager(String subject) {
        return new Membership(subject, Role.FLEET_MANAGER, ORGANIZATION, UUID.randomUUID(), "Work Wheels", "Fleet Operations");
    }

    /** What the session holds after a real sign-in: an OIDC principal built from Authentik's ID token claims. */
    private RequestPostProcessor signedIn(String subject, String... groups) {
        return oidcLogin().clientRegistration(registrations.findByRegistrationId("authentik")).oidcUser(new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
                List.of(new SimpleGrantedAuthority("OIDC_USER")),
                new org.springframework.security.oauth2.core.oidc.OidcIdToken("id-token", java.time.Instant.now(), java.time.Instant.now().plusSeconds(60),
                        java.util.Map.of("sub", subject, "name", "Ines Duarte", "email", "ines@example.test", "groups", List.of(groups)))));
    }

    /**
     * The real double-submit pair a browser sends. Not the csrf() test processor: it swaps the token repository of the shared
     * filter chain for the rest of the test class, which would hide the cookie behaviour tested below.
     */
    private static RequestPostProcessor csrfToken() {
        return request -> {
            request.setCookies(new Cookie("XSRF-TOKEN", "test-csrf-token"));
            request.addHeader("X-XSRF-TOKEN", "test-csrf-token");
            return request;
        };
    }

    @Test
    void noCookieAndNoTokenIsRefusedWith401Json() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void aSessionResolvesRolesThroughTheMembershipGate() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));

        mvc.perform(get("/api/v1/me").with(signedIn("ines", "work-wheels-fleet-manager", "work-wheels-client-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("ines"))
                .andExpect(jsonPath("$.name").value("Ines Duarte"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_FLEET_MANAGER"))
                .andExpect(jsonPath("$.organization.name").value("Work Wheels"));
    }

    @Test
    void aSessionWhoseMembershipWasRevokedLosesItsRolesOnTheNextRequest() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of());

        mvc.perform(post("/api/v1/vehicles").with(signedIn("ines", "work-wheels-fleet-manager")).with(csrfToken()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void aCookieAuthenticatedMutationWithoutTheCsrfTokenIsRefused() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));

        mvc.perform(post("/api/v1/vehicles").with(signedIn("ines", "work-wheels-fleet-manager")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_TOKEN_REQUIRED"));
        mvc.perform(post("/api/v1/vehicles").with(signedIn("ines", "work-wheels-fleet-manager")).cookie(new Cookie("XSRF-TOKEN", "real")).header("X-XSRF-TOKEN", "forged"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_TOKEN_REQUIRED"));
        mvc.perform(post("/api/v1/vehicles").with(signedIn("ines", "work-wheels-fleet-manager")).with(csrfToken()))
                .andExpect(status().isOk());
    }

    @Test
    void anUnauthenticatedMutationIsA401NotACsrfError() throws Exception {
        mvc.perform(post("/api/v1/vehicles")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void theCsrfTokenIsHandedOutInAReadableCookieWithoutTheHttpOnlyFlag() throws Exception {
        Cookie cookie = mvc.perform(get("/api/v1/status")).andReturn().getResponse().getCookie("XSRF-TOKEN");

        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).as("the SPA must be able to read it").isFalse();
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(cookie.getPath()).isEqualTo("/");
    }

    @Test
    void aMatchingCsrfCookieAndHeaderAreAccepted() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));
        String token = "abc123-token-value";

        mvc.perform(post("/api/v1/vehicles").with(signedIn("ines", "work-wheels-fleet-manager"))
                        .cookie(new Cookie("XSRF-TOKEN", token)).header("X-XSRF-TOKEN", token))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/vehicles").with(signedIn("ines", "work-wheels-fleet-manager"))
                        .cookie(new Cookie("XSRF-TOKEN", token)).header("X-XSRF-TOKEN", "forged"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aBearerRequestNeedsNoCsrfTokenAndNeverCreatesASession() throws Exception {
        // Invalid token: the bearer chain answers (401 from the resource server), not the CSRF filter of the browser chain.
        given(jwtDecoder.decode("not-a-jwt")).willThrow(new org.springframework.security.oauth2.jwt.BadJwtException("malformed"));
        var result = mvc.perform(post("/api/v1/vehicles").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED")).andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void signInRedirectsToTheAuthorizationEndpointWithPkceAndAFixedRedirectUri() throws Exception {
        String location = mvc.perform(get("/oauth2/authorization/authentik").header(HttpHeaders.HOST, "evil.example"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost:3000/application/o/authorize/?")))
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        assertThat(location).contains("response_type=code").contains("client_id=work-wheels-api").contains("scope=openid%20profile%20email")
                .contains("code_challenge_method=S256").contains("code_challenge=").contains("state=").contains("nonce=")
                .contains("redirect_uri=http://localhost:3000/login/oauth2/code/authentik")
                .doesNotContain("evil.example");
    }

    @Test
    void logoutNeedsTheCsrfTokenThenEndsTheSessionAndTheAuthentikSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/logout").with(signedIn("ines", "work-wheels-fleet-manager")).session(session)).andExpect(status().isForbidden());
        assertThat(session.isInvalid()).as("a forged logout must not end the session").isFalse();

        mvc.perform(post("/logout").with(signedIn("ines", "work-wheels-fleet-manager")).with(csrfToken()).session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost:9000/application/o/work-wheels/end-session/?")))
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("id_token_hint=id-token")))
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("post_logout_redirect_uri=http://localhost:3000/login")));
        assertThat(session.isInvalid()).isTrue();
    }
}
