package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.ResourceAccessException;
import pt.ua.workwheels.organization.AuthentikClient;
import pt.ua.workwheels.organization.AuthentikClient.DisableResult;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.SystemJdbc;

/**
 * WW-86 account administration (features/organization/account-administration.feature), over HTTP
 * against the real application and PostgreSQL. People are created per scenario through the WW-22
 * department steps; Authentik is the Mockito double at the {@link AuthentikClient} boundary. Rows
 * are checked through a separate cross-organization verification connection.
 */
public class AccountSteps {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    private final ApiClient api;
    private final DepartmentSteps people;
    private final AuthentikClient authentik;
    private final org.springframework.context.ApplicationContext context;
    private final JdbcClient appJdbc;
    private final JdbcClient verify;
    private List<Map<String, Object>> listed = List.of();
    private List<String> accountsAtStart = List.of();
    private final Map<String, String> emails = new java.util.HashMap<>();

    @Autowired
    public AccountSteps(
            ApiClient api,
            DepartmentSteps people,
            AuthentikClient authentik,
            org.springframework.context.ApplicationContext context,
            JdbcClient appJdbc,
            Environment environment) {
        this.api = api;
        this.people = people;
        this.authentik = authentik;
        this.context = context;
        this.appJdbc = appJdbc;
        this.verify = SystemJdbc.client(environment);
    }

    // ---- background ----

    @Given("the seeded organizations and people of this feature exist with active accounts")
    public void seeded() {
        people.organizations("Org A", "Org B", "General");
        people.member("rui", "Org A", "General", "CLIENT_MANAGER");
        people.member("paula", "Org A", "General", "CLIENT_MANAGER, EMPLOYEE");
        people.member("marta", "Org A", "General", "EMPLOYEE");
        people.member("sofia", "Org B", "General", "CLIENT_MANAGER");
        operator("ines", Role.FLEET_MANAGER);
        operator("carlos", Role.TECHNICIAN);
        admin("admin", false);
        admin("duo", true);
        accountsAtStart = accounts();
        // The doubles are shared by the whole suite: start each scenario from a clean record.
        org.mockito.Mockito.clearInvocations(authentik);
        pt.ua.workwheels.organization.MailerProbe.clear(context);
        given(authentik.userExists(anyString())).willReturn(false);
        given(
                        authentik.createInvitation(
                                anyString(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.any()))
                .willAnswer(i -> UUID.randomUUID());
    }

    @io.cucumber.java.After("@REQ_WW-86")
    public void forgetIdentityProviderState() {
        given(authentik.userExists(anyString())).willReturn(false);
        org.mockito.BDDMockito.willReturn(DisableResult.DISABLED)
                .given(authentik)
                .disableUser(anyString());
    }

    private void operator(String person, Role role) {
        String subject = subject(person);
        people.fixtures().member(subject, OPERATOR, OPERATIONS, role);
        people.registerPerson(person, subject, "Work Wheels");
    }

    private void admin(String person, boolean alsoFleetManager) {
        String subject = subject(person);
        if (alsoFleetManager) {
            people.fixtures().member(subject, OPERATOR, OPERATIONS, Role.FLEET_MANAGER);
        } else {
            people.fixtures()
                    .system(() ->
                            appJdbc.sql("INSERT INTO account (subject) VALUES (?)")
                                    .param(subject)
                                    .update());
        }
        people.fixtures()
                .system(() ->
                        appJdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                                .param(subject)
                                .update());
        people.registerPerson(person, subject, null);
    }

    private static String subject(String person) {
        return FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + person + "-" + UUID.randomUUID();
    }

    @Given("the identity provider stub accepts every request")
    public void identityProviderAccepts() {
        org.mockito.BDDMockito.willReturn(DisableResult.DISABLED)
                .given(authentik)
                .disableUser(anyString());
    }

    @Given("the identity provider stub fails every {string} request")
    public void identityProviderFails(String request) {
        assertThat(request).isEqualTo("disable user");
        given(authentik.disableUser(anyString()))
                .willThrow(new ResourceAccessException("identity provider unreachable"));
    }

    // ---- invitations ----

    @Given("{string} was invited as {string} of {string} and accepted the invitation")
    public void acceptedInvitation(String email, String role, String org) {
        String person = email;
        people.member(person, org, "General", role);
        String subject = people.subjectOf(person);
        verify.sql("UPDATE account SET email = ? WHERE subject = ?")
                .params(email, subject)
                .update();
        invitation(email, role, org, "ACCEPTED", subject);
        emails.put(person, email);
    }

    @Given("an invitation for {string} has status {string}")
    public void invitationWithStatus(String email, String status) {
        invitation(email, "EMPLOYEE", "Org A", status, null);
    }

    private void invitation(String email, String role, String org, String status, String subject) {
        UUID id = UUID.randomUUID();
        verify.sql(
                        """
                        INSERT INTO invitation (id, authentik_invitation, email, role, organization_id, department_id, invited_by, status, expires_at, accepted_subject)
                        VALUES (?, ?, ?, ?, ?, (SELECT id FROM department WHERE organization_id = ? AND name = 'General'), 'acceptance', ?, now() + interval '72 hours', ?)\
                        """)
                .params(
                        id,
                        id,
                        email,
                        role,
                        people.organizationIdOf(org),
                        people.organizationIdOf(org),
                        status,
                        subject)
                .update();
    }

    // ---- requests ----

    @When("I list the accounts")
    public void list() {
        List<Map<String, Object>> all = new ArrayList<>();
        for (int page = 0; ; page++) {
            var response = api.send("GET", "/api/v1/admin/accounts?size=100&page=" + page, null);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            List<Map<String, Object>> items = JsonPath.read(response.body(), "$.items");
            all.addAll(items);
            Number total = JsonPath.read(response.body(), "$.total");
            if (items.isEmpty() || all.size() >= total.longValue()) {
                break;
            }
        }
        listed = all;
    }

    @When("I deactivate the account {string}")
    public void deactivate(String person) {
        String subject =
                "unknown-subject".equals(person)
                        ? "unknown-" + UUID.randomUUID()
                        : people.subjectOf(person);
        api.send("POST", "/api/v1/admin/accounts/" + subject + "/deactivation", null);
    }

    // ---- outcomes ----

    private List<Map<String, Object>> entriesWithEmail(String email) {
        return listed.stream().filter(e -> email.equals(e.get("email"))).toList();
    }

    @Then("the list has exactly {int} entry for {string}, of kind {string} with status {string}")
    public void exactlyOne(int count, String email, String kind, String status) {
        List<Map<String, Object>> entries = entriesWithEmail(email);
        assertThat(entries).hasSize(count);
        assertThat(entries)
                .allSatisfy(e -> {
                    assertThat(e.get("kind")).isEqualTo(kind);
                    assertThat(e.get("status")).isEqualTo(status);
                });
    }

    @Then("the list has no entry for {string}")
    public void noEntry(String email) {
        assertThat(entriesWithEmail(email)).isEmpty();
    }

    @Then("the entry for {string} has status {string}")
    public void entryStatus(String person, String status) {
        String subject = people.subjectOf(person);
        assertThat(listed.stream().filter(e -> subject.equals(e.get("subject"))))
                .singleElement()
                .satisfies(e -> assertThat(e.get("status")).isEqualTo(status));
    }

    @Then("the account {string} still exists with status {string}")
    public void accountStatus(String person, String status) {
        assertThat(status(people.subjectOf(person))).isEqualTo(status);
    }

    @Then("{string} is still an active client manager of {string}")
    public void stillClientManager(String person, String org) {
        String subject = people.subjectOf(person);
        assertThat(status(subject)).isEqualTo("ACTIVE");
        assertThat(
                        verify.sql(
                                        "SELECT count(*) FROM membership WHERE subject = ? AND role = 'CLIENT_MANAGER' AND organization_id = ?")
                                .params(subject, people.organizationIdOf(org))
                                .query(Long.class)
                                .single())
                .isEqualTo(1L);
    }

    @Then("the outcome is exactly one of these, with no partial change:")
    public void exactlyOneOutcome(DataTable outcomes) {
        // The table's two outcomes, evaluated on the stored rows for the request just sent: the
        // deactivation of sofia, or the removal of her CLIENT_MANAGER role (sofia also holds
        // EMPLOYEE there). Either it happened completely, or it was refused and nothing changed.
        assertThat(outcomes.asList()).hasSize(3);
        String subject = people.subjectOf("sofia");
        int code = api.last().statusCode();
        boolean roleChange = api.last().request().uri().getPath().endsWith("/roles");
        List<String> roles = memberships(subject);
        if (code == 200) {
            if (roleChange) {
                assertThat(roles).containsExactly("EMPLOYEE");
            } else {
                assertThat(status(subject)).isEqualTo("DEACTIVATED");
                assertThat(roles).containsExactly("CLIENT_MANAGER");
            }
        } else {
            assertThat(code).as(api.last().body()).isGreaterThanOrEqualTo(400);
            assertThat(status(subject)).isEqualTo("ACTIVE");
            assertThat(roles)
                    .containsExactlyElementsOf(
                            roleChange
                                    ? List.of("CLIENT_MANAGER", "EMPLOYEE")
                                    : List.of("CLIENT_MANAGER"));
        }
    }

    // ---- role change (AC3) ----

    @When("I set the roles of account {string} to {string}")
    public void setRoles(String person, String roles) {
        String json =
                roles.isBlank()
                        ? "[]"
                        : java.util.Arrays.stream(roles.split(","))
                                .map(r -> "\"" + r.strip() + "\"")
                                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        people.sendWithBody(
                "PUT",
                "/api/v1/admin/accounts/{" + person + "}/roles",
                "{\"roles\": " + json + "}");
    }

    @Then("the CLIENT_MANAGER membership of {string} belongs to {string}")
    public void clientManagerBelongsTo(String person, String org) {
        assertThat(
                        verify.sql(
                                        "SELECT organization_id FROM membership WHERE subject = ? AND role = 'CLIENT_MANAGER'")
                                .param(people.subjectOf(person))
                                .query(UUID.class)
                                .single())
                .isEqualTo(people.organizationIdOf(org));
    }

    @Then("the EMPLOYEE membership of {string} is unchanged")
    public void employeeUnchanged(String person) {
        assertThat(
                        verify.sql(
                                        "SELECT d.name FROM membership m JOIN department d ON d.id = m.department_id WHERE m.subject = ? AND m.role = 'EMPLOYEE'")
                                .param(people.subjectOf(person))
                                .query(String.class)
                                .list())
                .containsExactly("General");
    }

    @Then("the response status is a 4xx")
    public void anyClientError() {
        assertThat(api.last().statusCode()).as(api.last().body()).isBetween(400, 499);
    }

    @Then("the account {string} still belongs to {string}")
    public void stillBelongsTo(String person, String org) {
        UUID expected = "Work Wheels".equals(org) ? OPERATOR : people.organizationIdOf(org);
        assertThat(
                        verify.sql("SELECT organization_id FROM account WHERE subject = ?")
                                .param(people.subjectOf(person))
                                .query(UUID.class)
                                .single())
                .isEqualTo(expected);
    }

    // ---- duplicate invitation (AC5) ----

    @Given("{string} has the e-mail {string}")
    public void hasEmail(String person, String email) {
        verify.sql("UPDATE account SET email = ? WHERE subject = ?")
                .params(email, people.subjectOf(person))
                .update();
        // Authentik is where the identity lives: the double now knows a user with this e-mail.
        given(authentik.userExists(email)).willReturn(true);
    }

    @When("I invite {string} as {string} of {string}")
    public void invite(String email, String role, String org) {
        api.send(
                "POST",
                "/api/v1/invitations",
                "{\"email\": \""
                        + email
                        + "\", \"name\": \"Invited Person\", \"role\": \""
                        + role
                        + "\", \"organizationId\": \""
                        + people.organizationIdOf(org)
                        + "\"}");
    }

    @Then("the error has a human-readable detail")
    public void humanDetail() {
        String detail = JsonPath.read(api.last().body(), "$.detail");
        assertThat(detail).isNotBlank();
    }

    @Then("the identity provider received no {string} request")
    public void noIdentityProviderRequest(String request) {
        assertThat(request).isEqualTo("create invitation");
        org.mockito.Mockito.verify(authentik, org.mockito.Mockito.never())
                .createInvitation(
                        anyString(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any());
    }

    @Then("no e-mail to {string} was sent")
    public void noEmail(String email) {
        pt.ua.workwheels.organization.MailerProbe.verifyNoMailTo(context, email);
    }

    @Then("no account changed")
    public void noAccountChanged() {
        // Every account of the background keeps its state; a person a later Given created (the
        // signed-in probe) can only be a new, active, never-synchronized account.
        List<String> now = accounts();
        assertThat(now).containsAll(accountsAtStart);
        assertThat(now.stream().filter(a -> !accountsAtStart.contains(a)))
                .allSatisfy(a -> assertThat(a).endsWith(":ACTIVE:NONE"));
    }

    @Then("the account {string} is unchanged where it exists")
    public void accountUnchanged(String person) {
        noAccountChanged();
    }

    private String status(String subject) {
        return verify.sql("SELECT status FROM account WHERE subject = ?")
                .param(subject)
                .query(String.class)
                .single();
    }

    private List<String> memberships(String subject) {
        return verify.sql("SELECT role FROM membership WHERE subject = ? ORDER BY role")
                .param(subject)
                .query(String.class)
                .list();
    }

    /** Every account of this scenario's people, as stored (status and synchronization state). */
    private List<String> accounts() {
        return verify.sql(
                        "SELECT subject || ':' || status || ':' || idp_sync FROM account WHERE subject LIKE ? ORDER BY subject")
                .param(FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + "%")
                .query(String.class)
                .list();
    }
}
