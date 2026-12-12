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
            JdbcClient appJdbc,
            Environment environment) {
        this.api = api;
        this.people = people;
        this.authentik = authentik;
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
        given(authentik.disableUser(anyString())).willReturn(DisableResult.DISABLED);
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
        // The two outcomes of the table, evaluated on the stored rows: deactivated with its
        // memberships kept, or refused with the account active and its memberships unchanged.
        assertThat(outcomes.asList()).hasSize(3);
        String subject = people.subjectOf("sofia");
        int code = api.last().statusCode();
        List<String> memberships = memberships(subject);
        assertThat(memberships).containsExactly("CLIENT_MANAGER");
        if (code == 200) {
            assertThat(status(subject)).isEqualTo("DEACTIVATED");
        } else {
            assertThat(code).as(api.last().body()).isGreaterThanOrEqualTo(400);
            assertThat(status(subject)).isEqualTo("ACTIVE");
        }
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
