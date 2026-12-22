package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.MutableClock;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.TestTokens;

/** Cucumber HTTP steps of WW-31. "That booking" is the first one these steps act on. */
public class BookingChangeSteps {
    private final ApiClient api;
    private final JdbcClient jdbc;
    private final OrganizationFixtures fixtures;
    private final MutableClock clock;
    private UUID booking;

    @Autowired
    BookingChangeSteps(
            ApiClient api, JdbcClient jdbc, TransactionTemplate tx, MutableClock clock) {
        this.api = api;
        this.clock = clock;
        this.jdbc = jdbc;
        this.fixtures = new OrganizationFixtures(jdbc, tx);
    }

    /** Remembered before the first action on it: the last answer is still the creation. */
    private UUID thatBooking() {
        if (booking == null) {
            booking = UUID.fromString(JsonPath.read(api.last().body(), "$.id"));
        }
        return booking;
    }

    @When("I cancel that booking")
    public void cancel() {
        api.send("POST", "/api/v1/bookings/" + thatBooking() + "/cancel", null);
    }

    @When("I change that booking to {int} minutes")
    public void change(int minutes) {
        api.send(
                "PATCH",
                "/api/v1/bookings/" + thatBooking(),
                "{\"durationMinutes\":" + minutes + "}");
    }

    @When("I move that booking to start {int} minutes from now")
    public void moveStart(int minutes) {
        api.send(
                "PATCH",
                "/api/v1/bookings/" + thatBooking(),
                "{\"start\":\"" + clock.instant().plus(Duration.ofMinutes(minutes)) + "\"}");
    }

    @When("I send that booking the change {word}")
    public void changeWithBody(String body) {
        api.send("PATCH", "/api/v1/bookings/" + thatBooking(), body);
    }

    @Given("{int} minutes have passed")
    public void timePasses(int minutes) {
        thatBooking();
        clock.set(clock.instant().plus(Duration.ofMinutes(minutes)));
    }

    @Then("the validation response lists field {string}")
    public void listsField(String field) {
        assertThat(JsonPath.<java.util.List<String>>read(api.last().body(), "$.fields[*].field"))
                .contains(field);
    }

    @Then("that booking starts {int} minutes from now")
    public void startsIn(int minutes) {
        api.send("GET", "/api/v1/bookings/" + thatBooking(), null);
        // A requested start is cut to the minute, so "N minutes from now" holds within one minute.
        assertThat(Instant.parse(JsonPath.read(api.last().body(), "$.start")))
                .isBetween(
                        clock.instant().plus(Duration.ofMinutes(minutes)).minusSeconds(60),
                        clock.instant().plus(Duration.ofMinutes(minutes)));
    }

    @Given("the trip of that booking has started")
    public void started() {
        UUID id = thatBooking();
        fixtures.system(() ->
                jdbc.sql("UPDATE booking SET status='STARTED', status_changed_at=now() WHERE id=?")
                        .param(id)
                        .update());
    }

    @Given("I am another employee of the same organization")
    public void anotherEmployee() {
        UUID id = thatBooking();
        var owner =
                fixtures.system(() ->
                        jdbc.sql("SELECT organization_id, department_id FROM booking WHERE id=?")
                                .param(id)
                                .query()
                                .singleRow());
        String colleague =
                fixtures.member(
                        "db-ww31-" + UUID.randomUUID(),
                        (UUID) owner.get("organization_id"),
                        (UUID) owner.get("department_id"),
                        Role.EMPLOYEE);
        api.signInWithToken(TestTokens.token(colleague, "work-wheels-employee"));
    }

    @Then("that booking lasts {int} minutes")
    public void lasts(int minutes) {
        api.send("GET", "/api/v1/bookings/" + thatBooking(), null);
        assertThat(
                        Duration.between(
                                Instant.parse(JsonPath.read(api.last().body(), "$.start")),
                                Instant.parse(JsonPath.read(api.last().body(), "$.end"))))
                .isEqualTo(Duration.ofMinutes(minutes));
    }
}
