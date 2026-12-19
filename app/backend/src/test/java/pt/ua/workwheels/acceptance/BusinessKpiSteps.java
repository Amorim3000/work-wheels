package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.BusinessKpiFixture;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.TestTokens;

/** WW-90 steps; the fixture is the test design's hand-computed one (BusinessKpiFixture). */
public class BusinessKpiSteps {
    private final ApiClient api;
    private final BusinessKpiFixture fixture;
    private final List<String> subjects = new ArrayList<>();
    private BusinessKpiFixture.Orgs orgs;
    private UUID empty;

    public BusinessKpiSteps(ApiClient api, JdbcClient jdbc, TransactionTemplate tx) {
        this.api = api;
        this.fixture = new BusinessKpiFixture(jdbc, tx);
    }

    @After("@REQ_WW-90")
    public void forget() {
        subjects.forEach(FleetTestConfiguration.SCENARIO_MEMBERSHIPS::remove);
    }

    @Given("organizations A and B with the hand-computed KPI fixture")
    public void fixture() {
        orgs = fixture.build();
    }

    @Given("an organization whose only vehicle was inactive the whole period")
    public void idleOrganization() {
        empty = fixture.organization("KPI idle");
        fixture.vehicleSince(empty, BusinessKpiFixture.h(-72), "AVAILABLE", false);
    }

    @Given("an organization whose vehicle has been available since {string}")
    public void earlyOrganization(String since) {
        empty = fixture.organization("KPI early");
        fixture.vehicleSince(empty, Instant.parse(since + "T00:00:00Z"), "AVAILABLE", true);
    }

    @Given("I am the KPI client manager of organization {word}")
    public void manager(String which) {
        signIn(Role.CLIENT_MANAGER, organization(which), "work-wheels-client-manager");
    }

    @Given("I am signed in as an employee of A")
    public void employee() {
        signIn(Role.EMPLOYEE, orgs.a(), "work-wheels-employee");
    }

    @When("I ask for the business KPIs from {word} to {word}")
    public void ask(String from, String to) {
        api.send("GET", "/api/v1/business-kpis?from=" + from + "&to=" + to, null);
    }

    @When("I ask for the business KPIs of the fixture period naming organization B")
    public void askNamingB() {
        api.send(
                "GET",
                "/api/v1/business-kpis?from="
                        + BusinessKpiFixture.PERIOD_FROM
                        + "&to="
                        + BusinessKpiFixture.PERIOD_TO
                        + "&organizationId="
                        + orgs.b(),
                null);
    }

    @When("I ask for the business KPIs of the fixture period")
    public void askFixture() {
        ask(BusinessKpiFixture.PERIOD_FROM, BusinessKpiFixture.PERIOD_TO);
    }

    @Then("{word} is {double}")
    public void value(String kpi, double expected) {
        assertThat(number("$." + kpi + ".value")).as(kpi).isEqualTo(expected);
    }

    @Then("{word} is computed from {double} over {double}")
    public void inputs(String kpi, double numerator, double denominator) {
        assertThat(number("$." + kpi + ".numerator")).as(kpi).isEqualTo(numerator);
        assertThat(number("$." + kpi + ".denominator")).as(kpi).isEqualTo(denominator);
    }

    @Then("{word} is unavailable because {word}")
    public void unavailable(String kpi, String reason) {
        String body = api.last().body();
        assertThat((Boolean) JsonPath.read(body, "$." + kpi + ".available")).as(kpi).isFalse();
        assertThat((Object) JsonPath.read(body, "$." + kpi + ".value")).as(kpi).isNull();
        assertThat((String) JsonPath.read(body, "$." + kpi + ".reason")).as(kpi).isEqualTo(reason);
    }

    @Then("the availability target is unavailable, not a miss")
    public void noTarget() {
        String body = api.last().body();
        assertThat((Object) JsonPath.read(body, "$.availability.target")).isNull();
        assertThat((String) JsonPath.read(body, "$.availability.targetReason"))
                .isEqualTo("TARGET_NOT_CONFIGURED");
        assertThat((Object) JsonPath.read(body, "$.availability.targetMet")).isNull();
    }

    @Then("the availability target is {double} and it is met")
    public void targetMet(double target) {
        assertThat(number("$.availability.target")).isEqualTo(target);
        assertThat((Boolean) JsonPath.read(api.last().body(), "$.availability.targetMet")).isTrue();
    }

    private UUID organization(String which) {
        return switch (which) {
            case "A" -> orgs.a();
            case "B" -> orgs.b();
            default -> empty;
        };
    }

    private void signIn(Role role, UUID organization, String group) {
        String subject = "kpi-" + UUID.randomUUID().toString().substring(0, 8);
        subjects.add(subject);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                subject,
                List.of(
                        new Membership(
                                subject,
                                role,
                                organization,
                                UUID.randomUUID(),
                                "KPI",
                                "Synthetic")));
        api.signInWithToken(TestTokens.token(subject, group));
    }

    private double number(String path) {
        return ((Number) JsonPath.read(api.last().body(), path)).doubleValue();
    }
}
