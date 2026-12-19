package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.InMemoryMemberships;

/**
 * The database tenant scope must be derived for both ways in: a bearer token (Jwt principal) and
 * the browser session (OidcUser).
 */
class TenantContextFilterTest {
    private final TenantContextFilter filter = new TenantContextFilter(new InMemoryMemberships());

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Scope scopeFor(Object principal, String... roles) throws Exception {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new TestingAuthenticationToken(
                                principal,
                                "n/a",
                                java.util.Arrays.stream(roles)
                                        .map(SimpleGrantedAuthority::new)
                                        .toList()));
        AtomicReference<Scope> seen = new AtomicReference<>();
        filter.doFilter(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                new MockFilterChain() {
                    @Override
                    public void doFilter(
                            jakarta.servlet.ServletRequest request,
                            jakarta.servlet.ServletResponse response) {
                        seen.set(TenantContext.current());
                    }
                });
        return seen.get();
    }

    private static Jwt jwt(String subject) {
        return Jwt.withTokenValue("t")
                .header("alg", "none")
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();
    }

    private static DefaultOidcUser oidc(String subject) {
        OidcIdToken token =
                new OidcIdToken(
                        "t",
                        Instant.now(),
                        Instant.now().plusSeconds(60),
                        java.util.Map.of("sub", subject));
        return new DefaultOidcUser(List.of(), token);
    }

    @Test
    void clientManagerGetsTheirOrganizationFromEitherPrincipalType() throws Exception {
        Scope viaBearer = scopeFor(jwt("rui.tavares"), "ROLE_CLIENT_MANAGER");
        Scope viaSession = scopeFor(oidc("rui.tavares"), "ROLE_CLIENT_MANAGER");

        assertThat(viaBearer).isNotNull().isEqualTo(viaSession);
        assertThat(viaBearer.allOrganizations()).isFalse();
    }

    @Test
    void operatorRoleGetsAllOrganizationsForABrowserSession() throws Exception {
        assertThat(scopeFor(oidc("ines.duarte"), "ROLE_FLEET_MANAGER")).isEqualTo(Scope.ALL);
    }

    @Test
    void adminAloneAndUnknownSubjectsGetNoScope() throws Exception {
        assertThat(scopeFor(oidc("ines.duarte"), "ROLE_ADMIN")).isNull();
        assertThat(scopeFor(oidc("nobody"), "ROLE_CLIENT_MANAGER")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/department-usage", "/api/v1/business-kpis"})
    void clientManagerReportsGetTheResolvedOrganization(String route) throws Exception {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new TestingAuthenticationToken(
                                jwt(InMemoryMemberships.FLEET_AND_CLIENT_MANAGER),
                                "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_CLIENT_MANAGER"))));
        var request = new MockHttpServletRequest("GET", route);
        AtomicReference<Object> managedOrganization = new AtomicReference<>();

        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                new MockFilterChain() {
                    @Override
                    public void doFilter(
                            jakarta.servlet.ServletRequest request,
                            jakarta.servlet.ServletResponse response) {
                        managedOrganization.set(
                                request.getAttribute(ReportingAccess.MANAGED_ORGANIZATION));
                    }
                });

        assertThat(managedOrganization.get())
                .isEqualTo(
                        new InMemoryMemberships()
                                .findBySubjectAndRole(
                                        InMemoryMemberships.FLEET_AND_CLIENT_MANAGER,
                                        Role.CLIENT_MANAGER)
                                .orElseThrow()
                                .organizationId());
    }

    /**
     * Product rule: an account belongs to at most one client organization. If data ever says
     * otherwise, no tenant rows are visible.
     */
    @Test
    void anAccountInTwoClientOrganizationsGetsNoScopeAndNeverAllOrganizations() throws Exception {
        UUID hospital = UUID.randomUUID();
        UUID university = UUID.randomUUID();
        var filterForTwoOrganizations =
                new TenantContextFilter(
                        new pt.ua.workwheels.organization.api.MembershipService() {
                            @Override
                            public List<Membership> findBySubject(String subject) {
                                return List.of(
                                        new Membership(
                                                subject,
                                                Role.CLIENT_MANAGER,
                                                hospital,
                                                null,
                                                "Hospital",
                                                null),
                                        new Membership(
                                                subject,
                                                Role.EMPLOYEE,
                                                university,
                                                null,
                                                "University",
                                                null));
                            }

                            @Override
                            public Membership requireMembership(
                                    String subject, UUID organizationId) {
                                throw new UnsupportedOperationException();
                            }

                            @Override
                            public boolean isDeactivated(String subject) {
                                throw new UnsupportedOperationException();
                            }
                        });
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new TestingAuthenticationToken(
                                jwt("two.orgs"),
                                "n/a",
                                List.of(
                                        new SimpleGrantedAuthority("ROLE_CLIENT_MANAGER"),
                                        new SimpleGrantedAuthority("ROLE_EMPLOYEE"))));
        AtomicReference<Scope> seen = new AtomicReference<>(Scope.ALL);
        filterForTwoOrganizations.doFilter(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                new MockFilterChain() {
                    @Override
                    public void doFilter(
                            jakarta.servlet.ServletRequest request,
                            jakarta.servlet.ServletResponse response) {
                        seen.set(TenantContext.current());
                    }
                });

        assertThat(seen.get()).isNull();
    }
}
