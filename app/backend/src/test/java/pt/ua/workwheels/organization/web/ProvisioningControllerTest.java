package pt.ua.workwheels.organization.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mail.MailSendException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.RestClientException;
import pt.ua.workwheels.iam.AuthentikAuthoritiesConverter;
import pt.ua.workwheels.iam.BrowserSecurityConfiguration;
import pt.ua.workwheels.iam.SecurityConfiguration;
import pt.ua.workwheels.organization.InvitationService;
import pt.ua.workwheels.organization.Organizations;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

@WebMvcTest(controllers = ProvisioningController.class)
@Import({SecurityConfiguration.class, BrowserSecurityConfiguration.class})
class ProvisioningControllerTest {
    private static final String BODY =
            "{\"email\":\"new@example.test\",\"name\":\"New Person\",\"role\":\"EMPLOYEE\"}";
    @Autowired private MockMvc mvc;
    @MockitoBean private InvitationService invitations;
    @MockitoBean private Organizations organizations;
    @MockitoBean private MembershipService memberships;
    @MockitoBean private JwtDecoder jwtDecoder;

    private static RequestPostProcessor as(String subject, String... groups) {
        return jwt().jwt(t ->
                        t.subject(subject)
                                .claim("scope", "openid")
                                .claim("groups", List.of(groups)))
                .authorities(new AuthentikAuthoritiesConverter());
    }

    @Test
    void createsAnInvitationForTheCallersRoles() throws Exception {
        given(invitations.invite(any(), any(), any()))
                .willReturn(
                        new InvitationService.Created(
                                UUID.randomUUID(),
                                "new@example.test",
                                Role.EMPLOYEE,
                                Instant.now()));
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("EMPLOYEE"));
    }

    /**
     * WW-85 AC1 (PO decision of 2026-12-16): an invitation with a field outside the contract is
     * refused as a whole, whatever the field and its value.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"roles\":[\"ADMIN\"]",
                "\"status\":\"ACCEPTED\"",
                "\"inviter\":\"someone\"",
                "\"status\":null",
                "\"Role\":\"ADMIN\"",
                "\"expiresAt\":\"2099-01-01T00:00:00Z\"",
                "\"nested\":{\"role\":\"ADMIN\"}"
            })
    void aFieldOutsideTheContractRefusesTheWholeInvitation(String extra) throws Exception {
        for (String body :
                List.of(
                        BODY.substring(0, BODY.length() - 1) + "," + extra + "}",
                        "{" + extra + "," + BODY.substring(1))) {
            mvc.perform(
                            post("/api/v1/invitations")
                                    .with(as("cm-1", "work-wheels-client-manager"))
                                    .with(csrf())
                                    .contentType("application/json")
                                    .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(invitations);
    }

    @Test
    void everyFieldOfTheContractReachesTheInvitation() throws Exception {
        UUID organization = UUID.randomUUID();
        UUID department = UUID.randomUUID();
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"new@example.test\",\"name\":\"New Person\",\"role\":\"EMPLOYEE\",\"organizationId\":\"%s\",\"departmentId\":\"%s\"}"
                                                .formatted(organization, department)))
                .andExpect(status().isCreated());
        verify(invitations)
                .invite(
                        "cm-1",
                        Set.of(Role.CLIENT_MANAGER),
                        new InvitationService.Command(
                                "new@example.test",
                                "New Person",
                                Role.EMPLOYEE,
                                organization,
                                department));
    }

    /** The strict reading belongs to the invitation contract; the other routes keep theirs. */
    @Test
    void otherRoutesStillIgnoreUnknownFields() throws Exception {
        mvc.perform(
                        post("/api/v1/organizations")
                                .with(as("fm-1", "work-wheels-fleet-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content("{\"name\":\"Clinic\",\"kind\":\"OPERATOR\"}"))
                .andExpect(status().isCreated());
        verify(organizations).createClient("Clinic");
    }

    @Test
    void rejectsMalformedRequestsWithAMachineCode() throws Exception {
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"nope\",\"name\":\"\",\"role\":\"EMPLOYEE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(
                                        "{\"email\":\"a@example.test\",\"name\":\"A\",\"role\":\"SUPERUSER\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsConflictsPolicyDenialsAndIdentityProviderOutages() throws Exception {
        willThrow(new Conflict("IDENTITY_EXISTS")).given(invitations).invite(any(), any(), any());
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("IDENTITY_EXISTS"));
        willThrow(new AccessDeniedException("no")).given(invitations).invite(any(), any(), any());
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        willThrow(new RestClientException("boom")).given(invitations).invite(any(), any(), any());
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(BODY))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));
        willThrow(new MailSendException("smtp down"))
                .given(invitations)
                .invite(any(), any(), any());
        mvc.perform(
                        post("/api/v1/invitations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content(BODY))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("MAIL_UNAVAILABLE"));
    }

    @Test
    void onlyTheFleetManagerCreatesOrganizations() throws Exception {
        given(organizations.createClient("Clinic"))
                .willReturn(
                        new Organizations.OrganizationView(
                                UUID.randomUUID(), "Clinic", "CLIENT", UUID.randomUUID()));
        mvc.perform(
                        post("/api/v1/organizations")
                                .with(as("fm-1", "work-wheels-fleet-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content("{\"name\":\"Clinic\"}"))
                .andExpect(status().isCreated());
        mvc.perform(
                        post("/api/v1/organizations")
                                .with(as("cm-1", "work-wheels-client-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content("{\"name\":\"Clinic\"}"))
                .andExpect(status().isForbidden());
        given(organizations.createClient("Dup")).willThrow(new Conflict("ORGANIZATION_EXISTS"));
        mvc.perform(
                        post("/api/v1/organizations")
                                .with(as("fm-1", "work-wheels-fleet-manager"))
                                .with(csrf())
                                .contentType("application/json")
                                .content("{\"name\":\"Dup\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void adminListsOnlyClientOrganizationsForProvisioningAndCannotCreateOne() throws Exception {
        given(organizations.listClients())
                .willReturn(
                        List.of(
                                new Organizations.OrganizationView(
                                        UUID.randomUUID(), "Clinic", "CLIENT", UUID.randomUUID())));
        mvc.perform(get("/api/v1/organizations").with(as("adm-1", "work-wheels-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Clinic"));
        mvc.perform(
                        post("/api/v1/organizations")
                                .with(as("adm-1", "work-wheels-admin"))
                                .with(csrf())
                                .contentType("application/json")
                                .content("{\"name\":\"X\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aClientManagerOnlyListsTheirOwnOrganizationAndAnOrglessOneSeesNothing() throws Exception {
        UUID own = UUID.randomUUID();
        given(memberships.findBySubject("cm-1"))
                .willReturn(
                        List.of(
                                new Membership(
                                        "cm-1",
                                        Role.CLIENT_MANAGER,
                                        own,
                                        UUID.randomUUID(),
                                        "Own",
                                        "Dept")));
        given(memberships.findBySubjectAndRole("cm-1", Role.CLIENT_MANAGER))
                .willReturn(
                        Optional.of(
                                new Membership(
                                        "cm-1",
                                        Role.CLIENT_MANAGER,
                                        own,
                                        UUID.randomUUID(),
                                        "Own",
                                        "Dept")));
        given(organizations.list(own))
                .willReturn(
                        List.of(
                                new Organizations.OrganizationView(
                                        own, "Own", "CLIENT", UUID.randomUUID())));
        mvc.perform(get("/api/v1/organizations").with(as("cm-1", "work-wheels-client-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Own"))
                .andExpect(jsonPath("$.length()").value(1));
        given(memberships.findBySubject("cm-2"))
                .willReturn(
                        List.of(
                                new Membership(
                                        "cm-2", Role.CLIENT_MANAGER, null, null, null, null)));
        given(memberships.findBySubjectAndRole("cm-2", Role.CLIENT_MANAGER))
                .willReturn(
                        Optional.of(
                                new Membership(
                                        "cm-2", Role.CLIENT_MANAGER, null, null, null, null)));
        mvc.perform(get("/api/v1/organizations").with(as("cm-2", "work-wheels-client-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
