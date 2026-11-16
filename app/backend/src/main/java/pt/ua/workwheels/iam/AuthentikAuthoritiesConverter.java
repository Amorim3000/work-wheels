package pt.ua.workwheels.iam;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

public final class AuthentikAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
    private static final Map<String, String> GROUPS_TO_ROLES = Map.of(
            "work-wheels-fleet-manager", "ROLE_FLEET_MANAGER",
            "work-wheels-client-manager", "ROLE_CLIENT_MANAGER",
            "work-wheels-employee", "ROLE_EMPLOYEE",
            "work-wheels-technician", "ROLE_TECHNICIAN");

    @Override
    public Collection<GrantedAuthority> convert(Jwt source) {
        return source.getClaimAsStringList("groups").stream()
                .flatMap(group -> Stream.ofNullable(GROUPS_TO_ROLES.get(group)))
                .map(SimpleGrantedAuthority::new)
                .map(GrantedAuthority.class::cast)
                .toList();
    }
}
