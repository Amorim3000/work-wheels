package pt.ua.workwheels.iam;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * The single place where verified claims become application authorities. A signed token only says
 * who the caller is and which roles Authentik claims; a business role is granted solely when a
 * local membership with that same role exists (or is created here from a valid invitation, or from
 * Authentik's admin group). An identity may hold several roles, each a separate membership, and
 * gets every role that is both held locally and claimed by Authentik: no role implies another,
 * ADMIN least of all. No membership: no authorities, so every endpoint but the public ones denies
 * the call, whether it arrives through the browser session, a bearer token, `/api/v1/me` or
 * directly.
 */
public final class ProvisionedJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final MembershipService memberships;
    private final AuthentikAuthoritiesConverter claims = new AuthentikAuthoritiesConverter();

    public ProvisionedJwtConverter(MembershipService memberships) {
        this.memberships = memberships;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        return new JwtAuthenticationToken(jwt, authorities(jwt));
    }

    /**
     * Authorities for a verified claim set: an access token on the bearer path, the ID token at
     * browser sign-in.
     */
    public List<GrantedAuthority> authorities(Jwt jwt) {
        List<GrantedAuthority> claimed = List.copyOf(claims.convert(jwt));
        Set<String> held =
                membershipsOf(jwt, claimed).stream()
                        .map(m -> m.role().authority())
                        .collect(Collectors.toSet());
        return claimed.stream().filter(a -> held.contains(a.getAuthority())).toList();
    }

    private List<Membership> membershipsOf(Jwt jwt, List<GrantedAuthority> claimed) {
        String subject = jwt.getSubject();
        List<Membership> held = new ArrayList<>(memberships.findBySubject(subject));
        if (held.isEmpty()) {
            invitation(jwt).ifPresent(held::add);
        }
        // The Authentik admin group is the explicit assignment; ADMIN never follows from another
        // role.
        boolean claimsAdmin =
                claimed.stream().anyMatch(a -> a.getAuthority().equals(Role.ADMIN.authority()));
        if (claimsAdmin && held.stream().noneMatch(m -> m.role() == Role.ADMIN)) {
            memberships.provisionAdmin(subject).ifPresent(held::add);
        }
        return held;
    }

    /**
     * First login after an invitation: the claims only name the invitation; role and organization
     * come from the stored row.
     */
    private Optional<Membership> invitation(Jwt jwt) {
        String invitation = jwt.getClaimAsString("ww_invite");
        String role = jwt.getClaimAsString("ww_role");
        String email = jwt.getClaimAsString("email");
        if (invitation == null || role == null || email == null) {
            return Optional.empty();
        }
        return memberships.bindInvitation(jwt.getSubject(), invitation, role, email);
    }
}
