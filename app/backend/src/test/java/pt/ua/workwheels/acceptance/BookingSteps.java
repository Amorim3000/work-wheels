package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.application.BookingRefusalException;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.TestTokens;

/** Cucumber HTTP steps for the WW-30 booking acceptance scenarios. */
public class BookingSteps {
    private final ApiClient api;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final FleetApi fleet;
    private final CreateBooking createBooking;
    private UUID hubId;
    private UUID organizationId;
    private UUID departmentId;
    private String employee;
    private Instant start;
    private List<String> raceOutcomes = List.of();

    @Autowired
    BookingSteps(
            ApiClient api,
            JdbcClient jdbc,
            TransactionTemplate tx,
            FleetApi fleet,
            CreateBooking createBooking) {
        this.api = api;
        this.jdbc = jdbc;
        this.tx = tx;
        this.fleet = fleet;
        this.createBooking = createBooking;
    }

    @Given("a client employee has a hub with an available {string} vehicle")
    public void employeeHasAvailableVehicle(String type) {
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        OrganizationFixtures.Org organization =
                fixtures.client("WW-30 Cucumber " + UUID.randomUUID());
        organizationId = organization.id();
        departmentId = organization.defaultDepartment();
        employee =
                fixtures.member(
                        "db-ww30-" + UUID.randomUUID(),
                        organizationId,
                        departmentId,
                        pt.ua.workwheels.organization.api.Role.EMPLOYEE);
        hubId = UUID.randomUUID();
        String hubName = "WW-30 Hub " + UUID.randomUUID().toString().substring(0, 8);
        fixtures.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, ?, 'Aveiro', 40.63, -8.65, 5, 0)")
                    .params(hubId, organizationId, hubName)
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 90, 30, 20, 5, 0, now(), NULL)")
                    .param(organizationId)
                    .update();
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?").param(departmentId).update();
            return null;
        });
        fleet.registerIfAbsent(
                "WW-30-" + UUID.randomUUID().toString().substring(0, 8),
                type,
                Map.of("model", "Synthetic booking vehicle"),
                organizationId,
                hubId);
        api.signInWithToken(TestTokens.token(employee, "work-wheels-employee"));
        api.send("GET", "/api/v1/me", null);
        assertThat(api.last().statusCode())
                .as("employee fixture must authenticate before booking: %s", api.last().body())
                .isEqualTo(200);
        assertThat((List<String>) JsonPath.read(api.last().body(), "$.roles"))
                .contains("ROLE_EMPLOYEE");
    }

    @When("I request a {int} minute booking at that hub")
    public void requestBooking(int duration) {
        start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        sendBooking(start, duration);
    }

    private void sendBooking(Instant requestedStart, int duration) {
        String body =
                """
                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":%d}
                """
                        .formatted(hubId, requestedStart, duration);
        api.send("POST", "/api/v1/bookings", body);
    }

    @When("the department quota is zero and I request a {int} minute booking at that hub")
    public void requestWithZeroQuota(int duration) {
        new OrganizationFixtures(jdbc, tx)
                .system(() -> {
                    jdbc.sql("UPDATE department SET quota = 0 WHERE id = ?")
                            .param(departmentId)
                            .update();
                    return null;
                });
        requestBooking(duration);
    }

    @When("I request another {int} minute booking after the turnaround at that hub")
    public void requestAfterTurnaround(int duration) {
        sendBooking(start.plus(Duration.ofMinutes(50)), duration);
    }

    @When("I request a booking starting 4 minutes from now")
    public void requestInsideMinimumLead() {
        sendBooking(Instant.now().plusSeconds(240), 30);
    }

    @Then("the validation response names field {string}")
    public void validationNamesField(String field) {
        assertThat((String) JsonPath.read(api.last().body(), "$.fields[0].field")).isEqualTo(field);
    }

    @When("I request the same interval again after filling quota")
    public void requestTwiceToFillQuota() {
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        fixtures.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?").param(departmentId).update();
            return null;
        });
        start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        sendBooking(start, 30);
        assertThat(api.last().statusCode()).isEqualTo(201);
        sendBooking(start, 30);
    }

    @When("I book the suggested next-free alternative")
    public void bookSuggestedAlternative() {
        String suggested = JsonPath.read(api.last().body(), "$.alternatives.nextFreeStart.start");
        String body =
                """
                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":30}
                """
                        .formatted(hubId, suggested);
        api.send("POST", "/api/v1/bookings", body);
    }

    @When("I request a booking at a hub owned by another organization")
    public void requestAtForeignHub() {
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        OrganizationFixtures.Org foreign = fixtures.client("WW-30 foreign " + UUID.randomUUID());
        UUID foreignHub = UUID.randomUUID();
        fixtures.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Foreign hub', 'Other city', 40.64, -8.64, 5, 0)")
                    .params(foreignHub, foreign.id())
                    .update();
            return null;
        });
        start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        String body =
                """
                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":30}
                """
                        .formatted(foreignHub, start);
        api.send("POST", "/api/v1/bookings", body);
    }

    @When("two departments race for the last vehicle")
    public void twoDepartmentsRaceForLastVehicle() throws Exception {
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        UUID secondDepartment =
                fixtures.department(organizationId, "WW-30 race department " + UUID.randomUUID());
        String secondEmployee =
                fixtures.member(
                        "db-ww30-race-" + UUID.randomUUID(),
                        organizationId,
                        secondDepartment,
                        Role.EMPLOYEE);
        fixtures.system(() -> {
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?")
                    .param(secondDepartment)
                    .update();
            return null;
        });
        start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);

        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            var first = pool.submit(() -> raceRequest(employee, departmentId, ready, go));
            var second =
                    pool.submit(() -> raceRequest(secondEmployee, secondDepartment, ready, go));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            raceOutcomes =
                    List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private String raceRequest(
            String subject, UUID department, CountDownLatch ready, CountDownLatch go)
            throws InterruptedException {
        ready.countDown();
        if (!go.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Booking race was not released");
        }
        try {
            TenantContext.call(
                    TenantContext.Scope.of(organizationId),
                    () ->
                            createBooking.create(
                                    new CreateBooking.Command(
                                            subject,
                                            organizationId,
                                            hubId,
                                            "ELECTRIC_BIKE",
                                            start.toString(),
                                            30,
                                            null,
                                            null)));
            return "accepted";
        } catch (BookingRefusalException refused) {
            return refused.code().name();
        }
    }

    @Then("exactly one race request is accepted and one is refused for the vehicle")
    public void raceHasOneBooking() {
        assertThat(raceOutcomes).containsExactlyInAnyOrder("accepted", "OVERLAP");
        int committed =
                new OrganizationFixtures(jdbc, tx)
                        .system(() ->
                                jdbc.sql(
                                                "SELECT count(*) FROM booking WHERE organization_id = ? AND start_at = ?")
                                        .params(organizationId, java.sql.Timestamp.from(start))
                                        .query(Integer.class)
                                        .single());
        assertThat(committed).isEqualTo(1);
    }

    @Then("the booking response is {int} and has status {string}")
    public void bookingCreated(int status, String bookingStatus) {
        assertThat(api.last().statusCode())
                .as("booking response body: %s", api.last().body())
                .isEqualTo(status);
        assertThat((String) JsonPath.read(api.last().body(), "$.status")).isEqualTo(bookingStatus);
    }

    @Then("my booking list contains {int} booking(s)")
    public void bookingListContains(int count) {
        api.send("GET", "/api/v1/bookings", null);
        assertThat(api.last().statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(api.last().body(), "$.items.length()")).intValue())
                .isEqualTo(count);
    }

    @Then("the booking response is {int} with code {string}")
    public void bookingRefused(int status, String code) {
        assertThat(api.last().statusCode())
                .as("booking response body: %s", api.last().body())
                .isEqualTo(status);
        assertThat((String) JsonPath.read(api.last().body(), "$.code")).isEqualTo(code);
    }
}
