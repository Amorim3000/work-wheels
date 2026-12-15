package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.TestTokens;

/** Cucumber HTTP steps for the WW-30 booking acceptance scenarios. */
public class BookingSteps {
    private static final UUID ORGANIZATION_ID =
            UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");
    private static final UUID DEPARTMENT_ID =
            UUID.fromString("ae36cc61-2211-4e75-8d55-e313d68bec3e");
    private static final String EMPLOYEE = "marta.oliveira";
    private final ApiClient api;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final FleetApi fleet;
    private UUID hubId;
    private Instant start;

    @Autowired
    BookingSteps(ApiClient api, JdbcClient jdbc, TransactionTemplate tx, FleetApi fleet) {
        this.api = api;
        this.jdbc = jdbc;
        this.tx = tx;
        this.fleet = fleet;
    }

    @Given(
            "a client employee has a hub with an available {string} vehicle restricted by department")
    public void employeeHasRestrictedVehicle(String type) {
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        hubId = UUID.randomUUID();
        String hubName = "WW-30 Hub " + UUID.randomUUID().toString().substring(0, 8);
        fixtures.system(() -> {
            jdbc.sql(
                            "INSERT INTO organization (id, name, kind) VALUES (?, 'WW-30 Booking', 'CLIENT')"
                                    + " ON CONFLICT (id) DO NOTHING")
                    .param(ORGANIZATION_ID)
                    .update();
            jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default, quota)"
                                    + " VALUES (?, ?, 'Rehabilitation', true, 2) ON CONFLICT (id) DO NOTHING")
                    .params(DEPARTMENT_ID, ORGANIZATION_ID)
                    .update();
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?").param(DEPARTMENT_ID).update();
            jdbc.sql("INSERT INTO account (subject) VALUES (?) ON CONFLICT (subject) DO NOTHING")
                    .param(EMPLOYEE)
                    .update();
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, ?, 'Aveiro', 40.63, -8.65, 5, 0)")
                    .params(hubId, ORGANIZATION_ID, hubName)
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)"
                                    + " ON CONFLICT (organization_id) DO UPDATE SET max_duration_minutes = 120,"
                                    + " min_battery_percent = 20, turnaround_minutes = 10, no_show_minutes = 15")
                    .param(ORGANIZATION_ID)
                    .update();
            jdbc.sql(
                            "INSERT INTO department_vehicle_type_restriction (department_id, organization_id, vehicle_type)"
                                    + " VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(DEPARTMENT_ID, ORGANIZATION_ID, type)
                    .update();
            return null;
        });
        fleet.registerIfAbsent(
                "WW-30-" + UUID.randomUUID().toString().substring(0, 8),
                type,
                Map.of("model", "Synthetic booking vehicle"),
                ORGANIZATION_ID,
                hubId);
        api.signInWithToken(TestTokens.employee());
    }

    @When("I request a {int} minute booking at that hub")
    public void requestBooking(int duration) {
        start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        String body =
                """
                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":%d}
                """
                        .formatted(hubId, start, duration);
        api.send("POST", "/api/v1/bookings", body);
    }

    @Then("the booking response is {int} and has status {string}")
    public void bookingCreated(int status, String bookingStatus) {
        assertThat(api.last().statusCode()).isEqualTo(status);
        assertThat((String) JsonPath.read(api.last().body(), "$.status")).isEqualTo(bookingStatus);
    }

    @Then("my booking list contains {int} booking")
    public void bookingListContains(int count) {
        api.send("GET", "/api/v1/bookings", null);
        assertThat(api.last().statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(api.last().body(), "$.items.length()")).intValue())
                .isEqualTo(count);
    }

    @Then("the booking response is {int} with code {string}")
    public void bookingRefused(int status, String code) {
        assertThat(api.last().statusCode()).isEqualTo(status);
        assertThat((String) JsonPath.read(api.last().body(), "$.code")).isEqualTo(code);
    }
}
