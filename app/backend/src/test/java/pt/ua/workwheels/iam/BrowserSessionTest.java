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

/**
 * The browser-session chain of the BFF (ADR 0014): cookie session, CSRF, membership gate, redirects
 * and logout.
 */
@WebMvcTest(controllers = {MeController.class, CsrfTokenController.class})
@Import({
    SecurityConfiguration.class,
    BrowserSecurityConfiguration.class,
    BrowserSessionTest.MutatingEndpoint.class
})
class BrowserSessionTest {
    /**
     * Stands in for any mutating, role-gated endpoint (the real one is route-gated to
     * FLEET_MANAGER).
     */
    @RestController
    static class MutatingEndpoint {
        @PostMapping("/api/v1/vehicles")
        String create() {
            return "created";
        }
    }

    private static final UUID ORGANIZATION =
            UUID.fromString("1b7dc391-42ea-4c20-b19a-88d922a32c11");

    @Autowired private MockMvc mvc;

    @Autowired
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
            registrations;

    @MockitoBean private MembershipService memberships;
    @MockitoBean private JwtDecoder jwtDecoder;

    private static Membership fleetManager(String subject) {
        return new Membership(
                subject,
                Role.FLEET_MANAGER,
                ORGANIZATION,
                UUID.randomUUID(),
                "Work Wheels",
                "Fleet Operations");
    }

    /**
     * What the session holds after a real sign-in: an OIDC principal built from Authentik's ID
     * token claims.
     */
    private RequestPostProcessor signedIn(String subject, String... groups) {
        return oidcLogin()
                .clientRegistration(registrations.findByRegistrationId("authentik"))
                .oidcUser(
                        new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
                                List.of(new SimpleGrantedAuthority("OIDC_USER")),
                                new org.springframework.security.oauth2.core.oidc.OidcIdToken(
                                        "id-token",
                                        java.time.Instant.now(),
                                        java.time.Instant.now().plusSeconds(60),
                                        java.util.Map.of(
                                                "sub",
                                                subject,
                                                "name",
                                                "Ines Duarte",
                                                "email",
                                                "ines@example.test",
                                                "groups",
                                                List.of(groups)))));
    }

    /**
     * The token a browser obtains from GET /api/v1/csrf for its session. (Not the csrf() test
     * processor: it replaces the repository of the shared chain.)
     */
    private String tokenFor(MockHttpSession session) throws Exception {
        String body =
                mvc.perform(get("/api/v1/csrf").session(session))
                        .andExpect(status().isOk())
                        .andExpect(
                                header().string(
                                                HttpHeaders.CACHE_CONTROL,
                                                containsString("no-store")))
                        .andExpect(jsonPath("$.headerName").value("X-XSRF-TOKEN"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.token");
    }

    @Test
    void noCookieAndNoTokenIsRefusedWith401Json() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void aSessionResolvesRolesThroughTheMembershipGate() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));

        mvc.perform(
                        get("/api/v1/me")
                                .with(
                                        signedIn(
                                                "ines",
                                                "work-wheels-fleet-manager",
                                                "work-wheels-client-manager")))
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

        MockHttpSession session = new MockHttpSession();
        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session)
                                .header("X-XSRF-TOKEN", tokenFor(session)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void aSessionAuthenticatedMutationWithoutAValidCsrfTokenIsRefused() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));
        MockHttpSession session = new MockHttpSession();
        String token = tokenFor(session);

        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_REQUIRED"));
        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session)
                                .header("X-XSRF-TOKEN", "forged"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_REQUIRED"));
        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session)
                                .header("X-XSRF-TOKEN", token))
                .andExpect(status().isOk());
    }

    @Test
    void aTokenOfAnotherSessionIsRefused() throws Exception {
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));
        String foreign = tokenFor(new MockHttpSession());
        MockHttpSession mine = new MockHttpSession();
        tokenFor(mine);

        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(mine)
                                .header("X-XSRF-TOKEN", foreign))
                .andExpect(status().isForbidden());
    }

    @Test
    void anUnauthenticatedMutationIsA401NotACsrfError() throws Exception {
        mvc.perform(post("/api/v1/vehicles"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void noCookieReadableByScriptsIsEverIssued() throws Exception {
        MockHttpSession session = new MockHttpSession();
        tokenFor(session);
        var responses =
                List.of(
                        mvc.perform(get("/api/v1/csrf").session(session)).andReturn().getResponse(),
                        mvc.perform(get("/api/v1/status")).andReturn().getResponse(),
                        mvc.perform(get("/oauth2/authorization/authentik"))
                                .andReturn()
                                .getResponse());

        responses.forEach(response ->
                assertThat(response.getCookies())
                        .as("every cookie is HttpOnly")
                        .allMatch(Cookie::isHttpOnly));
        assertThat(responses.get(0).getCookie("XSRF-TOKEN")).isNull();
    }

    @Test
    void theCsrfEndpointIsNotServedToBearerClients() throws Exception {
        given(jwtDecoder.decode("x"))
                .willThrow(
                        new org.springframework.security.oauth2.jwt.BadJwtException("malformed"));
        mvc.perform(get("/api/v1/csrf").header(HttpHeaders.AUTHORIZATION, "Bearer x"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aBearerRequestNeedsNoCsrfTokenAndNeverCreatesASession() throws Exception {
        // Invalid token: the bearer chain answers (401 from the resource server), not the CSRF
        // filter of the browser chain.
        given(jwtDecoder.decode("not-a-jwt"))
                .willThrow(
                        new org.springframework.security.oauth2.jwt.BadJwtException("malformed"));
        var result =
                mvc.perform(
                                post("/api/v1/vehicles")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{}"))
                        .andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                        .andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void signInRedirectsToTheAuthorizationEndpointWithPkceAndAFixedRedirectUri() throws Exception {
        String location =
                mvc.perform(
                                get("/oauth2/authorization/authentik")
                                        .header(HttpHeaders.HOST, "evil.example"))
                        .andExpect(status().is3xxRedirection())
                        .andExpect(
                                header().string(
                                                HttpHeaders.LOCATION,
                                                startsWith(
                                                        "http://localhost:3000/application/o/authorize/?")))
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.LOCATION);

        assertThat(location)
                .contains("response_type=code")
                .contains("client_id=work-wheels-api")
                .contains("scope=openid%20profile%20email")
                .contains("code_challenge_method=S256")
                .contains("code_challenge=")
                .contains("state=")
                .contains("nonce=")
                .contains("redirect_uri=http://localhost:3000/login/oauth2/code/authentik")
                .doesNotContain("evil.example");
    }

    @Test
    void logoutNeedsTheCsrfTokenThenEndsTheSessionAndTheAuthentikSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = tokenFor(session);
        mvc.perform(
                        post("/logout")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session))
                .andExpect(status().isForbidden());
        assertThat(session.isInvalid()).as("a forged logout must not end the session").isFalse();

        mvc.perform(
                        post("/logout")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session)
                                .param("_csrf", token))
                .andExpect(status().is3xxRedirection())
                .andExpect(
                        header().string(
                                        HttpHeaders.LOCATION,
                                        startsWith(
                                                "http://localhost:9000/application/o/work-wheels/end-session/?")))
                .andExpect(
                        header().string(
                                        HttpHeaders.LOCATION,
                                        containsString("id_token_hint=id-token")))
                .andExpect(
                        header().string(
                                        HttpHeaders.LOCATION,
                                        containsString(
                                                "post_logout_redirect_uri=http://localhost:3000/login")));
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void expiredSessionMutationWithoutCsrfReturns401WhileValidSessionWithoutCsrfReturns403()
            throws Exception {
        // 1. Expired (>8h) session without CSRF -> 401 UNAUTHENTICATED (not 403
        // CSRF_TOKEN_REQUIRED)
        java.time.Instant nineHoursAgo = java.time.Instant.now().minusSeconds(9 * 3600);
        var expiredToken =
                oidcLogin()
                        .clientRegistration(registrations.findByRegistrationId("authentik"))
                        .oidcUser(
                                new org.springframework.security.oauth2.core.oidc.user
                                        .DefaultOidcUser(
                                        List.of(new SimpleGrantedAuthority("OIDC_USER")),
                                        new org.springframework.security.oauth2.core.oidc
                                                .OidcIdToken(
                                                "expired-id-token",
                                                nineHoursAgo,
                                                nineHoursAgo.plusSeconds(60),
                                                java.util.Map.of(
                                                        "sub",
                                                        "ines",
                                                        "name",
                                                        "Ines Duarte",
                                                        "email",
                                                        "ines@example.test",
                                                        "groups",
                                                        List.of("work-wheels-fleet-manager")))));
        mvc.perform(post("/api/v1/vehicles").with(expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // 2. Valid session without CSRF -> 403 CSRF_TOKEN_REQUIRED
        given(memberships.findBySubject("ines")).willReturn(List.of(fleetManager("ines")));
        MockHttpSession session = new MockHttpSession();
        String csrfToken = tokenFor(session);
        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_REQUIRED"));

        // 3. Valid session with CSRF -> 200
        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("ines", "work-wheels-fleet-manager"))
                                .session(session)
                                .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk());

        // 4. Deactivated account (memberships empty) with valid session + CSRF -> 403 ACCESS_DENIED
        given(memberships.findBySubject("deactivated")).willReturn(List.of());
        mvc.perform(
                        post("/api/v1/vehicles")
                                .with(signedIn("deactivated", "work-wheels-fleet-manager"))
                                .session(session)
                                .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // 5. Bearer authentication -> 200 without CSRF
        given(jwtDecoder.decode("valid-bearer"))
                .willReturn(
                        org.springframework.security.oauth2.jwt.Jwt.withTokenValue("valid-bearer")
                                .header("alg", "none")
                                .subject("ines")
                                .claim("groups", List.of("work-wheels-fleet-manager"))
                                .build());
        mvc.perform(
                        post("/api/v1/vehicles")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-bearer"))
                .andExpect(status().isOk());
    }
}
