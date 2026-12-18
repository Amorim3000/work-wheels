package pt.ua.workwheels.iam;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * The single place where verified claims become application authorities, on the bearer path and,
 * through {@link ProvisionedSessionFilter}, on every browser-session request. A signed token only
 * says who the caller is and which roles Authentik claims; authority comes from the subject's local
 * account and memberships, read again on every request:
 *
 * <ul>
 *   <li>A deactivated account has no memberships for this lookup, and invitation binding and ADMIN
 *       provisioning refuse it inside their own transaction (WW-86 FR-011): stale claims, an old
 *       invitation or an old session give nothing.
 *   <li>An invitation is bound only for an identity with no membership. ADMIN comes from the
 *       Authentik admin group: under the rule in force it is added when the token claims the group
 *       and the account lacks it; under {@link BusinessRoleAuthority#MEMBERSHIPS} only when no
 *       account exists yet (Q12 option A, open with the ADR 0014 amendment), so a removed ADMIN is
 *       never re-created by a stale claim.
 *   <li>ADMIN needs both the local membership and the group claim; no role implies another.
 *   <li>Business roles follow {@link BusinessRoleAuthority}.
 * </ul>
 */
public final class ProvisionedJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final MembershipService memberships;
    private final BusinessRoleAuthority authority;
    private final AuthentikAuthoritiesConverter claims = new AuthentikAuthoritiesConverter();

    public ProvisionedJwtConverter(MembershipService memberships) {
        this(memberships, BusinessRoleAuthority.CLAIMS_AND_MEMBERSHIPS);
    }

    public ProvisionedJwtConverter(MembershipService memberships, BusinessRoleAuthority authority) {
        this.memberships = memberships;
        this.authority = authority;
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
        Set<String> claimed =
                claims.convert(jwt).stream()
                        .map(GrantedAuthority::getAuthority)
                        .collect(java.util.stream.Collectors.toSet());
        Set<Role> held = EnumSet.noneOf(Role.class);
        membershipsOf(jwt, claimed).forEach(m -> held.add(m.role()));
        List<GrantedAuthority> granted = new ArrayList<>();
        for (Role role : held) {
            boolean needsClaim =
                    role == Role.ADMIN || authority == BusinessRoleAuthority.CLAIMS_AND_MEMBERSHIPS;
            if (!needsClaim || claimed.contains(role.authority())) {
                granted.add(new SimpleGrantedAuthority(role.authority()));
            }
        }
        return granted;
    }

    private List<Membership> membershipsOf(Jwt jwt, Set<String> claimed) {
        String subject = jwt.getSubject();
        List<Membership> held = new ArrayList<>(memberships.findBySubject(subject));
        if (held.isEmpty()) {
            invitation(jwt).ifPresent(held::add);
        }
        // The Authentik admin group is the explicit assignment; ADMIN never follows from another
        // role.
        if (claimed.contains(Role.ADMIN.authority())
                && held.stream().noneMatch(m -> m.role() == Role.ADMIN)) {
            if (authority == BusinessRoleAuthority.MEMBERSHIPS) {
                if (held.isEmpty()) {
                    memberships.provisionFirstAdmin(subject).ifPresent(held::add);
                }
            } else {
                memberships.provisionAdmin(subject).ifPresent(held::add);
            }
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
