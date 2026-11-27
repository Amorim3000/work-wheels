package pt.ua.workwheels.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.workwheels.iam.AuthentikAuthoritiesConverter;
import pt.ua.workwheels.iam.BrowserSecurityConfiguration;
import pt.ua.workwheels.iam.SecurityConfiguration;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

@WebMvcTest(
        controllers = {StatusController.class, MeController.class, DemoDashboardController.class})
@Import({SecurityConfiguration.class, BrowserSecurityConfiguration.class})
class SecurityApiTest {
    private static final UUID ORGANIZATION =
            UUID.fromString("1b7dc391-42ea-4c20-b19a-88d922a32c11");
    private static final UUID DEPARTMENT = UUID.fromString("71f61a1b-68bb-4b81-a6a0-9e17a8790b32");

    @Autowired private MockMvc mvc;

    @MockitoBean private MembershipService membershipService;

    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void publicStatusDoesNotRequireAToken() throws Exception {
        mvc.perform(get("/api/v1/status")).andExpect(status().isOk());
    }

    @Test
    void meRejectsMissingTokenWithJson401() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void meReturnsRolesAndLocallyResolvedMembership() throws Exception {
        org.mockito.BDDMockito.given(membershipService.findBySubject("marta.oliveira"))
                .willReturn(
                        java.util.List.of(
                                new Membership(
                                        "marta.oliveira",
                                        Role.EMPLOYEE,
                                        ORGANIZATION,
                                        DEPARTMENT,
                                        "Hospital da Ria",
                                        "Rehabilitation")));

        mvc.perform(
                        get("/api/v1/me")
                                .with(
                                        jwt().jwt(token ->
                                                        token.subject("marta.oliveira")
                                                                .claim(
                                                                        "email",
                                                                        "marta.oliveira@example.test")
                                                                .claim("name", "Marta Oliveira")
                                                                .claim(
                                                                        "groups",
                                                                        java.util.List.of(
                                                                                "work-wheels-employee")))
                                                .authorities(new AuthentikAuthoritiesConverter())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("marta.oliveira"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_EMPLOYEE"))
                .andExpect(jsonPath("$.organization.name").value("Hospital da Ria"));
    }

    @Test
    void meReturnsEveryHeldRoleAndTheOrganizationOfTheHighestPrecedenceMembership()
            throws Exception {
        org.mockito.BDDMockito.given(membershipService.findBySubject("ines"))
                .willReturn(
                        java.util.List.of(
                                new Membership("ines", Role.ADMIN, null, null, null, null),
                                new Membership(
                                        "ines",
                                        Role.FLEET_MANAGER,
                                        ORGANIZATION,
                                        DEPARTMENT,
                                        "Work Wheels",
                                        "Fleet Operations")));

        mvc.perform(
                        get("/api/v1/me")
                                .with(
                                        jwt().jwt(token -> token.subject("ines"))
                                                .authorities(
                                                        new org.springframework.security.core
                                                                .authority.SimpleGrantedAuthority(
                                                                "ROLE_ADMIN"),
                                                        new org.springframework.security.core
                                                                .authority.SimpleGrantedAuthority(
                                                                "ROLE_FLEET_MANAGER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(2))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_ADMIN"))
                .andExpect(jsonPath("$.roles[1]").value("ROLE_FLEET_MANAGER"))
                .andExpect(jsonPath("$.organization.name").value("Work Wheels"));
    }

    @Test
    void employeeCannotReadFleetManagerDemonstration() throws Exception {
        mvc.perform(
                        get("/api/v1/demo/fleet")
                                .with(
                                        jwt().jwt(token ->
                                                token.subject("marta.oliveira")
                                                        .claim(
                                                                "groups",
                                                                java.util.List.of(
                                                                        "work-wheels-employee")))))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void operationalMetricsAreRestrictedToTheFleetManager() throws Exception {
        mvc.perform(
                        get("/actuator/metrics")
                                .with(
                                        jwt().jwt(token ->
                                                        token.subject("marta.oliveira")
                                                                .claim(
                                                                        "groups",
                                                                        java.util.List.of(
                                                                                "work-wheels-employee")))
                                                .authorities(new AuthentikAuthoritiesConverter())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(
            String... groups) {
        return jwt().jwt(token ->
                        token.subject("sub-1")
                                .claim("scope", "openid")
                                .claim("groups", java.util.List.of(groups)))
                .authorities(new AuthentikAuthoritiesConverter());
    }

    @Test
    void adminDoesNotInheritBusinessPermissions() throws Exception {
        for (String path :
                new String[] {
                    "/api/v1/demo/fleet",
                    "/api/v1/demo/client",
                    "/api/v1/demo/employee",
                    "/api/v1/demo/technician",
                    "/api/v1/vehicles"
                }) {
            mvc.perform(get(path).with(as("work-wheels-admin"))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/actuator/metrics").with(as("work-wheels-admin")))
                .andExpect(status().isNotFound());
    }

    @Test
    void operationsEndpointsStayOpenToTheFleetManagerAsInPr43() throws Exception {
        mvc.perform(get("/actuator/metrics").with(as("work-wheels-fleet-manager")))
                .andExpect(status().isNotFound());
    }

    @Test
    void unlistedEndpointsAreDeniedByDefault() throws Exception {
        mvc.perform(get("/api/v1/not-listed").with(as("work-wheels-fleet-manager")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/not-listed")).andExpect(status().isUnauthorized());
    }

    @Test
    void employeeAndTechnicianCannotInviteOrCreateOrganizations() throws Exception {
        for (String group : new String[] {"work-wheels-employee", "work-wheels-technician"}) {
            mvc.perform(
                            org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                    .post("/api/v1/invitations")
                                    .with(as(group))
                                    .with(
                                            org.springframework.security.test.web.servlet.request
                                                    .SecurityMockMvcRequestPostProcessors.csrf())
                                    .contentType("application/json")
                                    .content("{}"))
                    .andExpect(status().isForbidden());
            mvc.perform(
                            org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                    .post("/api/v1/organizations")
                                    .with(as(group))
                                    .with(
                                            org.springframework.security.test.web.servlet.request
                                                    .SecurityMockMvcRequestPostProcessors.csrf())
                                    .contentType("application/json")
                                    .content("{}"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void meDeniesAnUnboundIdentityWithoutInvitationClaims() throws Exception {
        org.mockito.BDDMockito.given(membershipService.findBySubject("stranger"))
                .willReturn(java.util.List.of());
        mvc.perform(
                        get("/api/v1/me")
                                .with(
                                        jwt().jwt(t ->
                                                        t.subject("stranger")
                                                                .claim("scope", "openid")
                                                                .claim("email", "x@example.test")
                                                                .claim(
                                                                        "groups",
                                                                        java.util.List.of(
                                                                                "work-wheels-employee")))
                                                .authorities(new AuthentikAuthoritiesConverter())))
                .andExpect(status().isForbidden());
    }
}
