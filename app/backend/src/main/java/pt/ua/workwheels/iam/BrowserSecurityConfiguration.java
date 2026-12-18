package pt.ua.workwheels.iam;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.client.RestClient;
import pt.ua.workwheels.organization.api.MembershipService;

/**
 * Backend-for-frontend (ADR 0014). The browser signs in through Spring's OAuth2 login as a
 * confidential client; tokens stay in the server-side session, and the browser only holds an
 * HttpOnly session cookie plus a readable CSRF token. Machine clients keep using the bearer chain
 * in {@link SecurityConfiguration}; this chain takes every request without a Bearer token.
 */
@Configuration
public class BrowserSecurityConfiguration {
    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(BrowserSecurityConfiguration.class);
    static final String REGISTRATION_ID = "authentik";

    @Bean
    @Order(2)
    SecurityFilterChain browserFilterChain(
            HttpSecurity http,
            ClientRegistrationRepository registrations,
            OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient,
            MembershipService memberships,
            @Value("${work-wheels.public-url}") String publicUrl,
            @Value("${work-wheels.security.business-role-authority:CLAIMS_AND_MEMBERSHIPS}")
                    BusinessRoleAuthority authority,
            // The claims of a session are those of its sign-in; 8 h is the Authentik session.
            @Value("${work-wheels.security.browser-session-max-age:PT8H}") Duration sessionMaxAge,
            @Value("${server.servlet.session.cookie.secure:true}") boolean secureCookie)
            throws Exception {
        var authorizationRequests =
                new DefaultOAuth2AuthorizationRequestResolver(
                        registrations, "/oauth2/authorization");
        authorizationRequests.setAuthorizationRequestCustomizer(
                OAuth2AuthorizationRequestCustomizers.withPkce());

        var logoutHandler = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        logoutHandler.setPostLogoutRedirectUri(publicUrl + "/login");
        logoutHandler.setDefaultTargetUrl("/login");

        // A refused person leaves the identity provider too and comes back to the message; both
        // addresses are registered in the Authentik blueprint.
        var refusedHandler = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        refusedHandler.setPostLogoutRedirectUri(publicUrl + "/login?error");
        refusedHandler.setDefaultTargetUrl("/login?error");

        // The CSRF token lives in the server-side session, so the browser holds no cookie readable
        // by scripts (Sonar S3330).
        // The SPA reads it from GET /api/v1/csrf and sends it in X-XSRF-TOKEN (or `_csrf` in the
        // logout form).
        var csrfTokens = new HttpSessionCsrfTokenRepository();
        csrfTokens.setHeaderName("X-XSRF-TOKEN");

        return http.cors(Customizer.withDefaults())
                // The session holds the tokens and the authentication; a new session id is issued
                // at sign-in (fixation protection).
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                                .sessionFixation(fixation -> fixation.changeSessionId()))
                // Session-held token, sent back in the X-XSRF-TOKEN header; plain (non-masked)
                // handler because the SPA echoes the endpoint's value.
                .csrf(csrf ->
                        csrf.csrfTokenRepository(csrfTokens)
                                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                                // Without a session there is no cookie authentication to forge: the
                                // rules answer 401, and no session is created to hold a token.
                                .requireCsrfProtectionMatcher(request ->
                                        CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)
                                                && request.getSession(false) != null))
                // The SPA always lands on /app: no refused request is remembered, so a call without
                // a credential leaves no session behind.
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(authorize -> {
                    // Browser chain only: the bearer chain neither needs nor serves a CSRF token.
                    authorize.requestMatchers(HttpMethod.GET, "/api/v1/csrf").permitAll();
                    SecurityConfiguration.routes(authorize);
                })
                .oauth2Login(login ->
                        login.authorizationEndpoint(endpoint ->
                                        endpoint.authorizationRequestResolver(
                                                authorizationRequests))
                                .tokenEndpoint(
                                        endpoint -> endpoint.accessTokenResponseClient(tokenClient))
                                .successHandler(
                                        refusingDeactivated(
                                                memberships,
                                                secureCookie,
                                                refusedHandler,
                                                profileRecordingSuccess(
                                                        memberships,
                                                        new ProvisionedJwtConverter(
                                                                memberships, authority))))
                                .failureHandler((request, response, exception) -> {
                                    // The reason (invalid state, token exchange, ID-token
                                    // validation) is for operators; the browser only learns that
                                    // sign-in failed.
                                    LOG.warn("Browser sign-in failed: {}", exception.toString());
                                    response.sendRedirect("/login?error");
                                }))
                .logout(logout ->
                        logout.logoutUrl("/logout")
                                .logoutSuccessHandler(logoutHandler)
                                .invalidateHttpSession(true)
                                .clearAuthentication(true)
                                .deleteCookies("ww_session"))
                .exceptionHandling(exceptions ->
                        exceptions
                                // The SPA decides where to go on 401 (it navigates to
                                // /oauth2/authorization/authentik); never redirect an XHR.
                                .authenticationEntryPoint((request, response, exception) ->
                                        SecurityConfiguration.writeError(
                                                response,
                                                HttpServletResponse.SC_UNAUTHORIZED,
                                                "UNAUTHENTICATED"))
                                .accessDeniedHandler((request, response, exception) -> {
                                    Authentication current =
                                            SecurityContextHolder.getContext().getAuthentication();
                                    boolean signedIn =
                                            current != null
                                                    && !(current
                                                            instanceof
                                                            AnonymousAuthenticationToken);
                                    if (exception instanceof CsrfException && !signedIn) {
                                        SecurityConfiguration.writeError(
                                                response,
                                                HttpServletResponse.SC_UNAUTHORIZED,
                                                "UNAUTHENTICATED");
                                    } else if (exception instanceof CsrfException) {
                                        SecurityConfiguration.writeError(
                                                response,
                                                HttpServletResponse.SC_FORBIDDEN,
                                                "CSRF_TOKEN_REQUIRED");
                                    } else {
                                        SecurityConfiguration.writeError(
                                                response,
                                                HttpServletResponse.SC_FORBIDDEN,
                                                "ACCESS_DENIED");
                                    }
                                }))
                // Run before CsrfFilter so an expired (>8h) session is cleared and treated as
                // unauthenticated (401) rather than failing CSRF (403 CSRF_TOKEN_REQUIRED).
                .addFilterBefore(
                        new ProvisionedSessionFilter(
                                new ProvisionedJwtConverter(memberships, authority), sessionMaxAge),
                        CsrfFilter.class)
                .build();
    }

    /**
     * WW-85 AC5 (PO decision W85-Q9, option B): a deactivated account cannot sign in, even while
     * the identity provider still accepts its password because the deactivation has not reached it.
     * Asked before anything else happens to the account. A status that cannot be read refuses as
     * well. The session the callback created ends here and the one of the identity provider right
     * after, or "Sign in" would silently bring the same person back. The browser only learns that
     * the sign-in failed.
     */
    private static AuthenticationSuccessHandler refusingDeactivated(
            MembershipService memberships,
            boolean secureCookie,
            LogoutSuccessHandler refused,
            AuthenticationSuccessHandler accepted) {
        return (request, response, authentication) -> {
            if (maySignIn(memberships, authentication)) {
                accepted.onAuthenticationSuccess(request, response, authentication);
                return;
            }
            SecurityContextHolder.clearContext();
            var session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            var expired = new Cookie("ww_session", "");
            expired.setPath("/");
            expired.setHttpOnly(true);
            expired.setSecure(secureCookie);
            expired.setMaxAge(0);
            response.addCookie(expired);
            refused.onLogoutSuccess(request, response, authentication);
        };
    }

    private static boolean maySignIn(MembershipService memberships, Authentication authentication) {
        try {
            if (memberships.isDeactivated(Identity.subject(authentication))) {
                LOG.warn("Browser sign-in refused: the account is deactivated");
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            LOG.error("Browser sign-in refused: the account status could not be read", e);
            return false;
        }
    }

    /**
     * After a browser sign-in, the verified ID-token profile (name, e-mail) is stored on the
     * account for the admin list (WW-86 Q16, proposal A), then the user lands on /app. Best effort:
     * a failure is logged and never blocks the sign-in.
     */
    private static AuthenticationSuccessHandler profileRecordingSuccess(
            MembershipService memberships, ProvisionedJwtConverter gate) {
        var landing =
                new org.springframework.security.web.authentication
                        .SimpleUrlAuthenticationSuccessHandler("/app");
        landing.setAlwaysUseDefaultTargetUrl(true);
        return (request, response, authentication) -> {
            if (authentication.getPrincipal()
                    instanceof org.springframework.security.oauth2.core.oidc.user.OidcUser user) {
                try {
                    // Resolve the identity first, exactly as the session filter does on every
                    // request: a first sign-in binds its invitation here, so the account exists
                    // before its profile is stored (Codex review 2026-12-12).
                    gate.authorities(ProvisionedSessionFilter.asJwt(user.getIdToken()));
                    // A signed claim is not a verified one: users may edit their Authentik
                    // e-mail, so it is stored only when Authentik marks it verified; otherwise
                    // the invitation's e-mail (V18, binding) stays (security review 2026-12-12).
                    String email =
                            Boolean.TRUE.equals(user.getEmailVerified()) ? user.getEmail() : null;
                    memberships.recordProfile(user.getSubject(), email, user.getFullName());
                } catch (RuntimeException e) {
                    LOG.warn("Could not record the sign-in profile: {}", e.toString());
                }
            }
            landing.onAuthenticationSuccess(request, response, authentication);
        };
    }

    /**
     * The authorization-code token call goes to Authentik inside the network but must see the
     * public host, or `iss` would differ.
     */
    @Bean
    OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest>
            authorizationCodeTokenClient(@Value("${work-wheels.public-url}") String publicUrl) {
        URI uri = URI.create(publicUrl);
        String host = uri.getPort() == -1 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
        var client = new RestClientAuthorizationCodeTokenResponseClient();
        // The JDK client offers an h2c upgrade over plain http that Authentik's server answers with
        // 400; Authentik in the network speaks HTTP/1.1.
        client.setRestClient(
                RestClient.builder()
                        .requestFactory(
                                new JdkClientHttpRequestFactory(
                                        HttpClient.newBuilder()
                                                .version(HttpClient.Version.HTTP_1_1)
                                                .build()))
                        .configureMessageConverters(converters ->
                                converters
                                        .addCustomConverter(new FormHttpMessageConverter())
                                        .addCustomConverter(
                                                new OAuth2AccessTokenResponseHttpMessageConverter()))
                        .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                        .build());
        client.addHeadersConverter(request -> {
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Forwarded-Host", host);
            headers.set("X-Forwarded-Proto", uri.getScheme());
            return headers;
        });
        return client;
    }

    @Bean
    ClientRegistrationRepository clientRegistrations(
            @Value("${work-wheels.public-url}") String publicUrl,
            @Value("${work-wheels.security.issuer-uri}") String issuer,
            @Value("${work-wheels.security.token-uri}") String tokenUri,
            @Value("${work-wheels.security.jwk-set-uri}") String jwkSetUri,
            @Value("${work-wheels.security.audience}") String clientId,
            @Value("${work-wheels.security.client-secret}") String clientSecret) {
        ClientRegistration registration =
                ClientRegistration.withRegistrationId(REGISTRATION_ID)
                        .clientName("Authentik")
                        .clientId(clientId)
                        .clientSecret(clientSecret)
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        // Fixed, never derived from the Host header: Authentik matches it strictly
                        // against the provider's redirect URIs.
                        .redirectUri(publicUrl + "/login/oauth2/code/" + REGISTRATION_ID)
                        .scope("openid", "profile", "email")
                        .issuerUri(issuer)
                        .authorizationUri(publicUrl + "/application/o/authorize/")
                        .tokenUri(tokenUri)
                        .jwkSetUri(jwkSetUri)
                        .userNameAttributeName("sub")
                        .providerConfigurationMetadata(
                                Map.of("end_session_endpoint", issuer + "end-session/"))
                        .build();
        return new InMemoryClientRegistrationRepository(registration);
    }
}
