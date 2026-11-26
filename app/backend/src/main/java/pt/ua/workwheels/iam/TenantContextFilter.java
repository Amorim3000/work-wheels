package pt.ua.workwheels.iam;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;

/**
 * Derives the database tenant scope (row-level security, ADR 0016) from the authenticated caller, after Spring Security has
 * run: operator roles act across organizations, organization roles only within their membership's organization, and anyone
 * else gets no scope and therefore no tenant rows.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE) // Spring Security's filter chain is registered earlier (order -100), so the context is populated.
class TenantContextFilter extends OncePerRequestFilter {
    private static final Set<String> OPERATOR = Set.of(Role.FLEET_MANAGER.authority(), Role.TECHNICIAN.authority());
    private static final Set<String> ORGANIZATION = Set.of(Role.CLIENT_MANAGER.authority(), Role.EMPLOYEE.authority());
    private final MembershipService memberships;

    TenantContextFilter(MembershipService memberships) {
        this.memberships = memberships;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        Optional<Scope> scope = scopeOf(SecurityContextHolder.getContext().getAuthentication());
        if (scope.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        try (TenantContext.Binding ignored = TenantContext.open(scope.get())) {
            chain.doFilter(request, response);
        }
    }

    private Optional<Scope> scopeOf(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return Optional.empty();
        }
        Set<String> authorities = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
        if (authorities.stream().anyMatch(OPERATOR::contains)) {
            return Optional.of(Scope.ALL);
        }
        if (authorities.stream().anyMatch(ORGANIZATION::contains)) {
            // A membership without an organization yields no scope: never "all organizations".
            return memberships.findBySubject(jwt.getSubject()).map(m -> m.organizationId()).map(Scope::of);
        }
        return Optional.empty();
    }
}
