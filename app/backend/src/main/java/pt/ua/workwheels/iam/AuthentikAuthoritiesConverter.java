package pt.ua.workwheels.iam;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Roles come from two Authentik sources: group membership (seeded and administered accounts) and
 * the `ww_role` claim that invitation enrollment writes. Both are signed by Authentik; unknown
 * groups and roles are ignored.
 */
public final class AuthentikAuthoritiesConverter
        implements Converter<Jwt, Collection<GrantedAuthority>> {
    private static final Map<String, String> GROUPS_TO_ROLES =
            Map.of(
                    "work-wheels-admin", "ROLE_ADMIN",
                    "work-wheels-fleet-manager", "ROLE_FLEET_MANAGER",
                    "work-wheels-client-manager", "ROLE_CLIENT_MANAGER",
                    "work-wheels-employee", "ROLE_EMPLOYEE",
                    "work-wheels-technician", "ROLE_TECHNICIAN");
    private static final Set<String> INVITABLE_ROLES =
            Set.of("FLEET_MANAGER", "CLIENT_MANAGER", "EMPLOYEE", "TECHNICIAN");

    @Override
    public Collection<GrantedAuthority> convert(Jwt source) {
        Set<String> roles = new LinkedHashSet<>();
        var groups = source.getClaimAsStringList("groups");
        if (groups != null) {
            groups.forEach(group -> {
                String role = GROUPS_TO_ROLES.get(group);
                if (role != null) {
                    roles.add(role);
                }
            });
        }
        // ADMIN is never granted through an invitation claim, only through the Authentik group.
        String claimed = source.getClaimAsString("ww_role");
        if (claimed != null && INVITABLE_ROLES.contains(claimed)) {
            roles.add("ROLE_" + claimed);
        }
        return roles.stream().<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
    }
}
