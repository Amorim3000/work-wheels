package pt.ua.workwheels.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.organization.api.MembershipService;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {
    /**
     * Machine clients (tests, k6, Xray tooling): any request that carries a Bearer token.
     * Stateless, no cookie, no CSRF (a forged cross-site request cannot set the header).
     */
    @Bean
    @Order(1)
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            MembershipService memberships,
            @org.springframework.beans.factory.annotation.Value(
                            "${work-wheels.security.business-role-authority:CLAIMS_AND_MEMBERSHIPS}")
                    BusinessRoleAuthority authority)
            throws Exception {
        return http.securityMatcher(SecurityConfiguration::carriesBearerToken)
                // Stateless bearer-token API: CSRF protection stays at its default. The resource
                // server exempts requests that carry a
                // Bearer token (not forgeable cross-site); a CSRF rejection therefore means "no
                // token" and is reported as 401 below.
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(SecurityConfiguration::routes)
                .oauth2ResourceServer(oauth2 ->
                        oauth2.jwt(jwt ->
                                        jwt.jwtAuthenticationConverter(
                                                new ProvisionedJwtConverter(
                                                        memberships, authority)))
                                .authenticationEntryPoint((request, response, exception) ->
                                        writeError(
                                                response,
                                                HttpServletResponse.SC_UNAUTHORIZED,
                                                "UNAUTHENTICATED"))
                                .accessDeniedHandler((request, response, exception) -> {
                                    if (exception
                                            instanceof
                                            org.springframework.security.web.csrf.CsrfException) {
                                        writeError(
                                                response,
                                                HttpServletResponse.SC_UNAUTHORIZED,
                                                "UNAUTHENTICATED");
                                    } else {
                                        writeError(
                                                response,
                                                HttpServletResponse.SC_FORBIDDEN,
                                                "ACCESS_DENIED");
                                    }
                                }))
                .build();
    }

    /**
     * Default deny, shared by the bearer chain and the browser-session chain: a new endpoint is
     * unreachable until it is listed here with an explicit role, whichever way the caller
     * authenticated.
     */
    static void routes(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
                    authorize) {
        authorize
                .requestMatchers("/actuator/health", "/actuator/info", "/api/v1/status")
                .permitAll()
                // OpenAPI contract and Swagger UI (ADR 0016): read-only and public by decision;
                // they describe routes, never data.
                // Switch off with OPENAPI_ENABLED=false where even the route map should stay
                // private.
                .requestMatchers(
                        HttpMethod.GET,
                        "/v3/api-docs",
                        "/v3/api-docs/**",
                        "/swagger-ui.html",
                        "/swagger-ui/**")
                .permitAll()
                // WW-77: Prometheus scrape. Exposed (management.endpoints.web.exposure) only with a
                // separate, unpublished management port in the deployment overlay, so it is
                // reachable inside the Compose network and nowhere else.
                .requestMatchers(EndpointRequest.to("prometheus"))
                .permitAll()
                // Operations endpoints: the PR #43 contract (fleet manager) plus ADMIN, the
                // technical administration role.
                .requestMatchers("/actuator/**")
                .hasAnyRole("FLEET_MANAGER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/me")
                .authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/demo/fleet")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.GET, "/api/v1/demo/client")
                .hasRole("CLIENT_MANAGER")
                .requestMatchers(HttpMethod.GET, "/api/v1/demo/employee")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.GET, "/api/v1/demo/technician")
                .hasRole("TECHNICIAN")
                // WW-89 "My mobility": the employee's own trips, bookings and charges.
                .requestMatchers(HttpMethod.GET, "/api/v1/me/mobility", "/api/v1/me/trips")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/me/mobility", "/api/v1/me/trips")
                .hasRole("EMPLOYEE")
                // WW-90 business KPIs: the client manager's own organization only.
                .requestMatchers(HttpMethod.GET, "/api/v1/business-kpis")
                .hasRole("CLIENT_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/business-kpis")
                .hasRole("CLIENT_MANAGER")
                // WW-24 department usage is backed by WW-87/WW-88 completed-trip facts.
                .requestMatchers(HttpMethod.GET, "/api/v1/department-usage")
                .hasRole("CLIENT_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/department-usage")
                .hasRole("CLIENT_MANAGER")
                // WW-34: a technician's own tickets. HEAD is served by the GET handlers and needs
                // its
                // own rule. Which tickets are theirs is decided by the subject, not by the route.
                .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/technician/tickets",
                        "/api/v1/technician/tickets/*")
                .hasRole("TECHNICIAN")
                .requestMatchers(
                        HttpMethod.HEAD,
                        "/api/v1/technician/tickets",
                        "/api/v1/technician/tickets/*")
                .hasRole("TECHNICIAN")
                // WW-35: start or resolve the caller's ticket (PUT is allowed by CORS) and read
                // its history. Whose ticket it is, is decided by the subject, not by the route.
                .requestMatchers(HttpMethod.PUT, "/api/v1/technician/tickets/*/status")
                .hasRole("TECHNICIAN")
                .requestMatchers(HttpMethod.GET, "/api/v1/technician/tickets/*/history")
                .hasRole("TECHNICIAN")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/technician/tickets/*/history")
                .hasRole("TECHNICIAN")
                // WW-33: the fleet manager creates relocations; a technician only reads the ones
                // assigned to them (decided by the subject in the service).
                .requestMatchers(HttpMethod.POST, "/api/v1/relocations")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.GET, "/api/v1/relocations/*")
                .hasAnyRole("FLEET_MANAGER", "TECHNICIAN")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/relocations/*")
                .hasAnyRole("FLEET_MANAGER", "TECHNICIAN")
                // WW-32: an employee reports a fault on a vehicle of their organization (W32-D1);
                // which vehicles count as theirs is decided by FaultReportService, not the route.
                .requestMatchers(HttpMethod.POST, "/api/v1/fault-reports")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.GET, "/api/v1/fault-reports/categories")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/fault-reports/categories")
                .hasRole("EMPLOYEE")
                // WW-28 AC6 vehicle alerts: fleet manager only, like the dashboard (W26-D7).
                .requestMatchers(HttpMethod.GET, "/api/v1/telemetry-alerts")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/telemetry-alerts")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.POST, "/api/v1/telemetry-alerts/*/dismiss")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.POST, "/api/v1/vehicles")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.PUT, "/api/v1/vehicles/*")
                .hasRole("FLEET_MANAGER")
                // WW-91 lifecycle operations: fleet manager only (contract C1).
                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/vehicles/*/activate",
                        "/api/v1/vehicles/*/deactivate",
                        "/api/v1/vehicles/*/retire",
                        "/api/v1/vehicles/*/confirm-removal")
                .hasRole("FLEET_MANAGER")
                // WW-105 initial placement and hub management: fleet manager only (D-WW105-17).
                .requestMatchers(HttpMethod.PUT, "/api/v1/vehicles/*/current-hub")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.POST, "/api/v1/hubs")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.PUT, "/api/v1/hubs/*/capacity")
                .hasRole("FLEET_MANAGER")
                // Reads: operator roles see every hub, client roles their organization's (row-level
                // security on hub); ADMIN alone has no business permission (XD-15).
                .requestMatchers(HttpMethod.GET, "/api/v1/hubs", "/api/v1/hubs/*")
                .hasAnyRole("FLEET_MANAGER", "TECHNICIAN", "CLIENT_MANAGER", "EMPLOYEE")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/hubs", "/api/v1/hubs/*")
                .hasAnyRole("FLEET_MANAGER", "TECHNICIAN", "CLIENT_MANAGER", "EMPLOYEE")
                // Client managers are further limited to their own organization inside the
                // controller.
                // HEAD is served by the GET handlers; it needs its own rule or any authenticated
                // role could probe ids.
                .requestMatchers(HttpMethod.GET, "/api/v1/vehicles", "/api/v1/vehicles/*")
                .hasAnyRole("FLEET_MANAGER", "CLIENT_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/vehicles", "/api/v1/vehicles/*")
                .hasAnyRole("FLEET_MANAGER", "CLIENT_MANAGER")
                // WW-29 availability search: EMPLOYEE only; HEAD follows GET. The inventory route
                // above keeps its own roles and semantics (FR-018).
                .requestMatchers(
                        HttpMethod.GET, "/api/v1/availability", "/api/v1/availability/options")
                .hasRole("EMPLOYEE")
                .requestMatchers(
                        HttpMethod.HEAD, "/api/v1/availability", "/api/v1/availability/options")
                .hasRole("EMPLOYEE")
                // WW-30 bookings: EMPLOYEE only; HEAD follows GET.
                .requestMatchers(HttpMethod.POST, "/api/v1/bookings")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.GET, "/api/v1/bookings", "/api/v1/bookings/*")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/bookings", "/api/v1/bookings/*")
                .hasRole("EMPLOYEE")
                // WW-31: the owner changes or cancels their booking. PATCH is not in the CORS
                // methods: the web application is same-origin.
                .requestMatchers(HttpMethod.PATCH, "/api/v1/bookings/*")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.POST, "/api/v1/bookings/*/cancel")
                .hasRole("EMPLOYEE")
                // WW-118: the operator closes an overdue trip after recovering the vehicle.
                .requestMatchers(HttpMethod.POST, "/api/v1/trips/*/recovery")
                .hasRole("FLEET_MANAGER")
                // WW-87/WW-88: employee-owned trip start, end and read routes.
                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/bookings/*/trip",
                        "/api/v1/trips",
                        "/api/v1/trips/*/end")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.GET, "/api/v1/trips/*")
                .hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/trips/*")
                .hasRole("EMPLOYEE")
                // WW-116 maintenance tickets: operator only. PUT (not PATCH) assigns, because CORS
                // allows only
                // GET/POST/PUT; HEAD is served by the GET handlers and needs its own rule.
                .requestMatchers(HttpMethod.POST, "/api/v1/tickets")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.PUT, "/api/v1/tickets/*/assignee")
                .hasRole("FLEET_MANAGER")
                // WW-35: the operator reads any ticket's history (HEAD needs its own rule).
                .requestMatchers(HttpMethod.GET, "/api/v1/tickets/*/history")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/tickets/*/history")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/tickets",
                        "/api/v1/tickets/categories",
                        "/api/v1/technicians")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(
                        HttpMethod.HEAD,
                        "/api/v1/tickets",
                        "/api/v1/tickets/categories",
                        "/api/v1/technicians")
                .hasRole("FLEET_MANAGER")
                // WW-26 operator dashboard: read-only, fleet manager only (W26-D7); HEAD too.
                .requestMatchers(
                        HttpMethod.GET, "/api/v1/dashboard/fleet", "/api/v1/dashboard/tickets")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(
                        HttpMethod.HEAD, "/api/v1/dashboard/fleet", "/api/v1/dashboard/tickets")
                .hasRole("FLEET_MANAGER")
                // WW-117 technical metrics (RQ7): employees and technicians are refused; what each
                // allowed role sees is resolved by TenantContextFilter. HEAD too.
                .requestMatchers(HttpMethod.GET, "/api/v1/reporting/technical-metrics")
                .hasAnyRole("CLIENT_MANAGER", "FLEET_MANAGER", "ADMIN")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/reporting/technical-metrics")
                .hasAnyRole("CLIENT_MANAGER", "FLEET_MANAGER", "ADMIN")
                // Who may invite whom is decided by InvitationService; the route gate only keeps
                // other roles out.
                .requestMatchers(HttpMethod.POST, "/api/v1/invitations")
                .hasAnyRole("ADMIN", "FLEET_MANAGER", "CLIENT_MANAGER")
                // WW-22 departments and members: client manager of the caller's own organization
                // only (FR-017, DEC-15). Fleet managers and admins change roles through WW-86's
                // own route. HEAD needs its own rule (see the vehicle routes).
                .requestMatchers(
                        "/api/v1/departments", "/api/v1/memberships", "/api/v1/memberships/*")
                .hasRole("CLIENT_MANAGER")
                // WW-23 rules of use, quotas, vehicle-type restrictions and hub rule capacity:
                // client manager only, reads included (Jira AC6, RQ-12); the organization comes
                // from the caller's membership. No method given, so HEAD is covered as well.
                .requestMatchers(
                        "/api/v1/rules-of-use",
                        "/api/v1/organizations/*/rules",
                        "/api/v1/departments/*/quota",
                        "/api/v1/departments/*/vehicle-types",
                        "/api/v1/hubs/*/rule-capacity")
                .hasRole("CLIENT_MANAGER")
                // WW-86 platform administration (contracts/admin-accounts.md). The role-change
                // route admits FLEET_MANAGER as well and is declared first; the shared membership
                // policy then limits each actor to its own rows. Everything else under
                // /api/v1/admin is ADMIN only (Jira AC4).
                .requestMatchers(HttpMethod.PUT, "/api/v1/admin/accounts/*/roles")
                .hasAnyRole("ADMIN", "FLEET_MANAGER")
                .requestMatchers("/api/v1/admin/**")
                .hasRole("ADMIN")
                // WW-86: a Fleet Manager chooses whom to change roles for; not the admin list.
                .requestMatchers(HttpMethod.GET, "/api/v1/role-targets")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/role-targets")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.POST, "/api/v1/organizations")
                .hasRole("FLEET_MANAGER")
                // WW-13 allocation of pool vehicles to a client organization, and the count of
                // what the pool could give (HEAD needs its own rule).
                .requestMatchers(HttpMethod.GET, "/api/v1/vehicle-pool")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.HEAD, "/api/v1/vehicle-pool")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.POST, "/api/v1/organizations/*/vehicle-allocations")
                .hasRole("FLEET_MANAGER")
                // WW-90 Q-06 (PO, 20 Dec 2026): the operator sets each client's contract
                // availability target. No method given, so GET, HEAD and PUT are covered.
                .requestMatchers("/api/v1/organizations/*/availability-target")
                .hasRole("FLEET_MANAGER")
                .requestMatchers(HttpMethod.GET, "/api/v1/organizations")
                .hasAnyRole("ADMIN", "FLEET_MANAGER", "CLIENT_MANAGER")
                .anyRequest()
                .denyAll();
    }

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${work-wheels.security.issuer-uri}") String issuer,
            @Value("${work-wheels.security.jwk-set-uri}") String jwkSetUri,
            @Value("${work-wheels.security.audience}") String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(issuer),
                        new AudienceValidator(audience),
                        new AccessTokenValidator()));
        return decoder;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${work-wheels.security.allowed-origin}") String allowedOrigin) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(allowedOrigin));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    static boolean carriesBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        // The scheme alone (an empty token) is a bearer request too: refused, never served from a
        // session cookie that comes with it.
        return header != null
                && header.regionMatches(true, 0, "Bearer", 0, 6)
                && (header.length() == 6 || Character.isWhitespace(header.charAt(6)));
    }

    static void writeError(HttpServletResponse response, int status, String code)
            throws IOException {
        Problems.write(response, HttpStatus.valueOf(status), code);
    }
}
