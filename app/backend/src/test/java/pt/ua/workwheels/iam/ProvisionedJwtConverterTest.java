package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * The converter is the single authorization source: no provisioning, no authorities, whatever the
 * token claims.
 */
class ProvisionedJwtConverterTest {
    private final MembershipService memberships = mock(MembershipService.class);
    private final ProvisionedJwtConverter converter = new ProvisionedJwtConverter(memberships);

    private static Jwt jwt(String subject, java.util.function.Consumer<Jwt.Builder> customize) {
        Jwt.Builder builder =
                Jwt.withTokenValue("t")
                        .header("alg", "none")
                        .subject(subject)
                        .issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(60));
        customize.accept(builder);
        return builder.build();
    }

    private List<String> roles(Jwt jwt) {
        return converter.convert(jwt).getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
    }

    private static Membership membership(String subject, Role role) {
        return new Membership(subject, role, UUID.randomUUID(), UUID.randomUUID(), "Org", "Dept");
    }

    @Test
    void aTokenWithAKnownGroupButNoMembershipGetsNoAuthorities() {
        given(memberships.findBySubject("ghost")).willReturn(List.of());
        assertThat(
                        roles(
                                jwt(
                                        "ghost",
                                        b ->
                                                b.claim(
                                                        "groups",
                                                        List.of(
                                                                "work-wheels-fleet-manager",
                                                                "work-wheels-client-manager")))))
                .isEmpty();
        verify(memberships, never()).provisionAdmin("ghost");
    }

    @Test
    void onlyTheRoleOfTheLocalMembershipIsGranted() {
        given(memberships.findBySubject("ines"))
                .willReturn(List.of(membership("ines", Role.EMPLOYEE)));
        assertThat(
                        roles(
                                jwt(
                                        "ines",
                                        b ->
                                                b.claim(
                                                        "groups",
                                                        List.of(
                                                                "work-wheels-employee",
                                                                "work-wheels-fleet-manager")))))
                .containsExactly("ROLE_EMPLOYEE");
    }

    @Test
    void aMembershipDoesNotGrantARoleTheTokenDoesNotClaim() {
        given(memberships.findBySubject("rui"))
                .willReturn(List.of(membership("rui", Role.CLIENT_MANAGER)));
        assertThat(roles(jwt("rui", b -> b.claim("groups", List.of("work-wheels-employee")))))
                .isEmpty();
    }

    @Test
    void aFirstLoginBindsTheInvitationHereAndGrantsItsStoredRole() {
        given(memberships.findBySubject("new")).willReturn(List.of());
        given(memberships.bindInvitation("new", "inv-1", "EMPLOYEE", "n@example.test"))
                .willReturn(Optional.of(membership("new", Role.EMPLOYEE)));
        assertThat(
                        roles(
                                jwt(
                                        "new",
                                        b ->
                                                b.claim("ww_invite", "inv-1")
                                                        .claim("ww_role", "EMPLOYEE")
                                                        .claim("email", "n@example.test"))))
                .containsExactly("ROLE_EMPLOYEE");
    }

    @Test
    void anInvalidOrReusedInvitationGrantsNothing() {
        given(memberships.findBySubject("late")).willReturn(List.of());
        given(memberships.bindInvitation("late", "inv-1", "EMPLOYEE", "l@example.test"))
                .willReturn(Optional.empty());
        assertThat(
                        roles(
                                jwt(
                                        "late",
                                        b ->
                                                b.claim("ww_invite", "inv-1")
                                                        .claim("ww_role", "EMPLOYEE")
                                                        .claim("email", "l@example.test"))))
                .isEmpty();
    }

    @Test
    void adminComesOnlyFromTheAuthentikGroupAndIsProvisionedOnFirstUse() {
        given(memberships.findBySubject("root")).willReturn(List.of());
        given(memberships.provisionAdmin("root"))
                .willReturn(
                        Optional.of(new Membership("root", Role.ADMIN, null, null, null, null)));
        assertThat(roles(jwt("root", b -> b.claim("groups", List.of("work-wheels-admin")))))
                .containsExactly("ROLE_ADMIN");
        // The invitation claim can never mint an ADMIN.
        given(memberships.findBySubject("sneaky")).willReturn(List.of());
        assertThat(
                        roles(
                                jwt(
                                        "sneaky",
                                        b ->
                                                b.claim("ww_role", "ADMIN")
                                                        .claim("ww_invite", "x")
                                                        .claim("email", "s@example.test"))))
                .isEmpty();
        verify(memberships, never()).provisionAdmin("sneaky");
    }

    @Test
    void anIdentityWithTwoMembershipsGetsBothRolesItIsClaimedFor() {
        given(memberships.findBySubject("ines"))
                .willReturn(
                        List.of(
                                membership("ines", Role.FLEET_MANAGER),
                                new Membership("ines", Role.ADMIN, null, null, null, null)));
        assertThat(
                        roles(
                                jwt(
                                        "ines",
                                        b ->
                                                b.claim(
                                                        "groups",
                                                        List.of(
                                                                "work-wheels-fleet-manager",
                                                                "work-wheels-admin")))))
                .containsExactlyInAnyOrder("ROLE_FLEET_MANAGER", "ROLE_ADMIN");
    }

    @Test
    void aSecondMembershipThatTheTokenDoesNotClaimIsNotGranted() {
        given(memberships.findBySubject("ines"))
                .willReturn(
                        List.of(
                                membership("ines", Role.FLEET_MANAGER),
                                membership("ines", Role.CLIENT_MANAGER)));
        assertThat(roles(jwt("ines", b -> b.claim("groups", List.of("work-wheels-fleet-manager")))))
                .containsExactly("ROLE_FLEET_MANAGER");
    }

    @Test
    void adminIsNeverImpliedByAnotherRole() {
        given(memberships.findBySubject("ines"))
                .willReturn(List.of(membership("ines", Role.FLEET_MANAGER)));
        assertThat(roles(jwt("ines", b -> b.claim("groups", List.of("work-wheels-fleet-manager")))))
                .containsExactly("ROLE_FLEET_MANAGER");
        verify(memberships, never()).provisionAdmin("ines");
    }

    @Test
    void theAuthentikAdminGroupAddsAdminToAnIdentityThatAlreadyHoldsAnotherRole() {
        given(memberships.findBySubject("ines"))
                .willReturn(List.of(membership("ines", Role.FLEET_MANAGER)));
        given(memberships.provisionAdmin("ines"))
                .willReturn(
                        Optional.of(new Membership("ines", Role.ADMIN, null, null, null, null)));
        assertThat(
                        roles(
                                jwt(
                                        "ines",
                                        b ->
                                                b.claim(
                                                        "groups",
                                                        List.of(
                                                                "work-wheels-fleet-manager",
                                                                "work-wheels-admin")))))
                .containsExactlyInAnyOrder("ROLE_FLEET_MANAGER", "ROLE_ADMIN");
    }

    @Test
    void aTokenClaimingARoleWithoutThatMembershipGetsOnlyTheRolesItHolds() {
        given(memberships.findBySubject("rui"))
                .willReturn(List.of(membership("rui", Role.EMPLOYEE)));
        assertThat(
                        roles(
                                jwt(
                                        "rui",
                                        b ->
                                                b.claim(
                                                        "groups",
                                                        List.of(
                                                                "work-wheels-employee",
                                                                "work-wheels-client-manager",
                                                                "work-wheels-technician")))))
                .containsExactly("ROLE_EMPLOYEE");
    }
}
