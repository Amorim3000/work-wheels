package pt.ua.workwheels.iam;

import java.util.List;
import java.util.Optional;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;

/**
 * The single place where a valid token becomes application authorities. A signed token only says who the caller is and
 * which roles Authentik claims; business roles are granted solely when a local membership with that same role exists
 * (or is created here from a valid invitation, or from Authentik's admin group). No membership: no authorities, so every
 * endpoint but the public ones denies the call, whether it arrives through the frontend, `/api/v1/me` or directly.
 */
public final class ProvisionedJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final MembershipService memberships;
    private final AuthentikAuthoritiesConverter claims = new AuthentikAuthoritiesConverter();

    public ProvisionedJwtConverter(MembershipService memberships) {
        this.memberships = memberships;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        List<GrantedAuthority> claimed = List.copyOf(claims.convert(jwt));
        List<GrantedAuthority> granted = membership(jwt, claimed)
                .map(m -> claimed.stream().filter(a -> a.getAuthority().equals(m.role().authority())).toList())
                .orElse(List.of());
        return new JwtAuthenticationToken(jwt, granted);
    }

    private Optional<Membership> membership(Jwt jwt, List<GrantedAuthority> claimed) {
        String subject = jwt.getSubject();
        return memberships.findBySubject(subject)
                .or(() -> invitation(jwt))
                .or(() -> claimed.stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")) ? memberships.provisionAdmin(subject) : Optional.empty());
    }

    /** First login after an invitation: the claims only name the invitation; role and organization come from the stored row. */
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
