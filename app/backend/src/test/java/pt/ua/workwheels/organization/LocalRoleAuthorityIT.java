package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW86-D01 (Jira WW-86 AC3), the behaviour that waits for the ADR 0014 amendment: with {@code
 * business-role-authority=MEMBERSHIPS}, a role added by an administrator applies from the very next
 * request of an existing bearer token and an existing browser session; ADMIN still needs the
 * Authentik group claim. This mode is not the default until the team approves the amendment.
 */
@SpringBootTest(properties = "work-wheels.security.business-role-authority=MEMBERSHIPS")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class LocalRoleAuthorityIT {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private ClientRegistrationRepository registrations;
    @MockitoBean private AuthentikClient authentik;
    @MockitoBean private InvitationMailer mailer;

    @Test
    void anAddedRoleAppliesFromTheNextRequestOnBothPaths() throws Exception {
        var db = new OrganizationFixtures(jdbc, tx);
        Org org = db.client("Local authority");
        db.member(
                "cm-" + UUID.randomUUID(), org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
        String employee =
                db.member(
                        "emp-" + UUID.randomUUID(),
                        org.id(),
                        org.defaultDepartment(),
                        Role.EMPLOYEE);
        String admin = "adm-" + UUID.randomUUID();
        db.system(() -> {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(admin).update();
            jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                    .param(admin)
                    .update();
            return null;
        });
        String bearer = TestTokens.token(employee, "work-wheels-employee");
        MockHttpSession session = new MockHttpSession();
        RequestPostProcessor signedIn = sessionOf(employee, "work-wheels-employee");
        assertThat(status(get("/api/v1/departments").header("Authorization", "Bearer " + bearer)))
                .isEqualTo(403);

        assertThat(
                        status(
                                put("/api/v1/admin/accounts/" + employee + "/roles")
                                        .header(
                                                "Authorization",
                                                "Bearer "
                                                        + TestTokens.token(
                                                                admin, "work-wheels-admin"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"roles\":[\"CLIENT_MANAGER\"]}")))
                .isEqualTo(200);

        assertThat(status(get("/api/v1/departments").header("Authorization", "Bearer " + bearer)))
                .isEqualTo(200);
        assertThat(status(get("/api/v1/departments").with(signedIn).session(session)))
                .isEqualTo(200);
    }

    @Test
    void adminStillNeedsTheGroupClaim() throws Exception {
        String admin = "adm-" + UUID.randomUUID();
        new OrganizationFixtures(jdbc, tx)
                .system(() -> {
                    jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(admin).update();
                    jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                            .param(admin)
                            .update();
                    return null;
                });
        assertThat(
                        status(
                                get("/api/v1/admin/accounts")
                                        .header(
                                                "Authorization",
                                                "Bearer " + TestTokens.token(admin))))
                .isEqualTo(403);
        assertThat(
                        status(
                                get("/api/v1/admin/accounts")
                                        .header(
                                                "Authorization",
                                                "Bearer "
                                                        + TestTokens.token(
                                                                admin, "work-wheels-admin"))))
                .isEqualTo(200);
    }

    @Test
    void aRemovedAdminIsNotRecreatedByAStaleClaimButANewAdminIsProvisionedOnce() throws Exception {
        // Q12 option A (open, with the ADR 0014 amendment).
        var db = new OrganizationFixtures(jdbc, tx);
        String removed = "adm-" + UUID.randomUUID();
        db.system(() -> {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(removed).update();
            return null;
        });
        assertThat(
                        status(
                                get("/api/v1/admin/accounts")
                                        .header(
                                                "Authorization",
                                                "Bearer "
                                                        + TestTokens.token(
                                                                removed, "work-wheels-admin"))))
                .isEqualTo(403);
        assertThat(db.rows(removed)).isEmpty();

        String newcomer = "new-adm-" + UUID.randomUUID();
        assertThat(
                        status(
                                get("/api/v1/admin/accounts")
                                        .header(
                                                "Authorization",
                                                "Bearer "
                                                        + TestTokens.token(
                                                                newcomer, "work-wheels-admin"))))
                .isEqualTo(200);
        assertThat(db.rows(newcomer)).containsExactly("ADMIN:-");
    }

    private int status(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private RequestPostProcessor sessionOf(String subject, String... groups) {
        return org.springframework.security.test.web.servlet.request
                .SecurityMockMvcRequestPostProcessors.oidcLogin()
                .clientRegistration(registrations.findByRegistrationId("authentik"))
                .oidcUser(
                        new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
                                List.of(
                                        new org.springframework.security.core.authority
                                                .SimpleGrantedAuthority("OIDC_USER")),
                                new org.springframework.security.oauth2.core.oidc.OidcIdToken(
                                        "id-token",
                                        Instant.now(),
                                        Instant.now().plusSeconds(60),
                                        Map.of("sub", subject, "groups", List.of(groups)))));
    }
}
