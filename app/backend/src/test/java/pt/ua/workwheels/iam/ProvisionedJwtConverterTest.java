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
        // The rule in force (ADR 0014). Whether the service adds it is its own decision: never for
        // a deactivated or client account.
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
    void underLocalAuthorityAStaleAdminClaimNeverRecreatesAdminForAnExistingAccount() {
        // Q12 option A (open, with the ADR 0014 amendment): ADMIN from the group only at first
        // provisioning; an account that exists without ADMIN does not get it back.
        var local = new ProvisionedJwtConverter(memberships, BusinessRoleAuthority.MEMBERSHIPS);
        given(memberships.findBySubject("ines"))
                .willReturn(List.of(membership("ines", Role.FLEET_MANAGER)));
        var token =
                jwt(
                        "ines",
                        b ->
                                b.claim(
                                        "groups",
                                        List.of("work-wheels-fleet-manager", "work-wheels-admin")));
        assertThat(local.authorities(token).stream().map(a -> a.getAuthority()))
                .containsExactly("ROLE_FLEET_MANAGER");
        verify(memberships, never()).provisionAdmin("ines");
        verify(memberships, never()).provisionFirstAdmin("ines");
    }

    @Test
    void anIdentityWithoutMembershipsNeitherBindsNorProvisionsWhenTheServiceRefuses() {
        // A deactivated account: the lookup hides its memberships and both provisioning paths
        // refuse inside their own transaction, whatever the token claims (FR-011).
        given(memberships.findBySubject("gone")).willReturn(List.of());
        given(memberships.bindInvitation("gone", "inv-9", "EMPLOYEE", "g@example.test"))
                .willReturn(Optional.empty());
        given(memberships.provisionAdmin("gone")).willReturn(Optional.empty());
        assertThat(
                        roles(
                                jwt(
                                        "gone",
                                        b ->
                                                b.claim("ww_invite", "inv-9")
                                                        .claim("ww_role", "EMPLOYEE")
                                                        .claim("email", "g@example.test")
                                                        .claim(
                                                                "groups",
                                                                List.of(
                                                                        "work-wheels-admin",
                                                                        "work-wheels-employee")))))
                .isEmpty();
    }

    @Test
    void underLocalAuthorityABusinessRoleHeldLocallyIsGrantedWithoutAClaim() {
        // WW86-D01, isolated behind business-role-authority=memberships until the ADR 0014
        // amendment is approved: a role added by an administrator applies from the next request.
        var local = new ProvisionedJwtConverter(memberships, BusinessRoleAuthority.MEMBERSHIPS);
        given(memberships.findBySubject("rui"))
                .willReturn(
                        List.of(
                                membership("rui", Role.EMPLOYEE),
                                membership("rui", Role.CLIENT_MANAGER)));
        assertThat(
                        local
                                .convert(
                                        jwt(
                                                "rui",
                                                b ->
                                                        b.claim(
                                                                "groups",
                                                                List.of("work-wheels-employee"))))
                                .getAuthorities()
                                .stream()
                                .map(GrantedAuthority::getAuthority))
                .containsExactlyInAnyOrder("ROLE_EMPLOYEE", "ROLE_CLIENT_MANAGER");
    }

    @Test
    void underLocalAuthorityAdminStillNeedsBothTheMembershipAndTheGroupClaim() {
        var local = new ProvisionedJwtConverter(memberships, BusinessRoleAuthority.MEMBERSHIPS);
        given(memberships.findBySubject("root"))
                .willReturn(
                        List.of(
                                membership("root", Role.FLEET_MANAGER),
                                new Membership("root", Role.ADMIN, null, null, null, null)));
        assertThat(
                        local
                                .convert(jwt("root", b -> b.claim("groups", List.of())))
                                .getAuthorities()
                                .stream()
                                .map(GrantedAuthority::getAuthority))
                .containsExactly("ROLE_FLEET_MANAGER");
        assertThat(
                        local
                                .convert(
                                        jwt(
                                                "root",
                                                b ->
                                                        b.claim(
                                                                "groups",
                                                                List.of("work-wheels-admin"))))
                                .getAuthorities()
                                .stream()
                                .map(GrantedAuthority::getAuthority))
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
