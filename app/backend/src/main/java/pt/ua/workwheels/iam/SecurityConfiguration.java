package pt.ua.workwheels.iam;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                // Stateless bearer-token API: CSRF protection stays at its default. The resource server exempts requests that carry a
                // Bearer token (not forgeable cross-site); a CSRF rejection therefore means "no token" and is reported as 401 below.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .cors(Customizer.withDefaults())
                // Default deny: a new endpoint is unreachable until it is listed here with an explicit role.
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health", "/actuator/info", "/api/v1/status").permitAll()
                        // Operations endpoints: the PR #43 contract (fleet manager) plus ADMIN, the technical administration role.
                        .requestMatchers("/actuator/**").hasAnyRole("FLEET_MANAGER", "ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/me").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/demo/fleet").hasRole("FLEET_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/demo/client").hasRole("CLIENT_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/demo/employee").hasRole("EMPLOYEE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/demo/technician").hasRole("TECHNICIAN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/vehicles").hasRole("FLEET_MANAGER")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/vehicles/*").hasRole("FLEET_MANAGER")
                        // Client managers are further limited to their own organization inside the controller.
                        // HEAD is served by the GET handlers; it needs its own rule or any authenticated role could probe ids.
                        .requestMatchers(HttpMethod.GET, "/api/v1/vehicles", "/api/v1/vehicles/*").hasAnyRole("FLEET_MANAGER", "CLIENT_MANAGER")
                        .requestMatchers(HttpMethod.HEAD, "/api/v1/vehicles", "/api/v1/vehicles/*").hasAnyRole("FLEET_MANAGER", "CLIENT_MANAGER")
                        // Who may invite whom is decided by InvitationService; the route gate only keeps other roles out.
                        .requestMatchers(HttpMethod.POST, "/api/v1/invitations").hasAnyRole("ADMIN", "FLEET_MANAGER", "CLIENT_MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/organizations").hasRole("FLEET_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/organizations").hasAnyRole("FLEET_MANAGER", "CLIENT_MANAGER")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authentication ->
                                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(
                                        authentication, new AuthentikAuthoritiesConverter().convert(authentication))))
                        .authenticationEntryPoint((request, response, exception) -> writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHENTICATED"))
                        .accessDeniedHandler((request, response, exception) -> {
                            if (exception instanceof org.springframework.security.web.csrf.CsrfException) {
                                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHENTICATED");
                            } else {
                                writeError(response, HttpServletResponse.SC_FORBIDDEN, "ACCESS_DENIED");
                            }
                        }))
                .build();
    }

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${work-wheels.security.issuer-uri}") String issuer,
            @Value("${work-wheels.security.jwk-set-uri}") String jwkSetUri,
            @Value("${work-wheels.security.audience}") String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), new AudienceValidator(audience), new AccessTokenValidator()));
        return decoder;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${work-wheels.security.allowed-origin}") String allowedOrigin) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(allowedOrigin));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    private static void writeError(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"" + code + "\"}");
    }
}
