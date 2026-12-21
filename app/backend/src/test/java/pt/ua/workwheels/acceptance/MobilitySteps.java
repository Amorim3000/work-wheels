package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * WW-89 steps. The trip and booking steps are WW-87/WW-88's; sign-in and status steps are shared.
 */
public class MobilitySteps {
    private final ApiClient api;

    public MobilitySteps(ApiClient api) {
        this.api = api;
    }

    @When("I open my mobility")
    public void open() {
        api.send("GET", "/api/v1/me/mobility", null);
    }

    @When("I ask for my past trips after the cursor {string}")
    public void pastTripsAfter(String cursor) {
        api.send(
                "GET",
                "/api/v1/me/trips?cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8),
                null);
    }

    @Then("my mobility refuses it with code {string}")
    public void refused(String code) {
        String body = api.last().body();
        assertThat((String) JsonPath.read(body, "$.code")).isEqualTo(code);
        assertThat(body).doesNotContain("\"items\"");
    }

    @Then("my upcoming bookings list {int} booking(s)")
    public void upcomingCount(int count) {
        assertThat(upcoming()).hasSize(count);
    }

    @Then("my upcoming bookings list {int} booking(s) at {string} for {string}")
    public void upcomingAt(int count, String hub, String type) {
        List<Map<String, Object>> upcoming = upcoming();
        assertThat(upcoming).hasSize(count);
        assertThat(upcoming)
                .allSatisfy(b -> {
                    assertThat(b.get("hubName")).isEqualTo(hub);
                    assertThat(b.get("vehicleType")).isEqualTo(type);
                });
    }

    @Then("I have no active trip")
    public void noActiveTrip() {
        assertThat((Object) JsonPath.read(api.last().body(), "$.activeTrip")).isNull();
    }

    @Then("I have no active trip and no past trips")
    public void nothingYet() {
        noActiveTrip();
        assertThat(pastTrips()).isEmpty();
    }

    @Then("my active trip is {string} from {string} with a return-by time")
    public void activeTrip(String status, String hub) {
        Map<String, Object> trip = JsonPath.read(api.last().body(), "$.activeTrip");
        assertThat(trip).containsEntry("status", status).containsEntry("startHubName", hub);
        assertThat(trip.get("returnBy")).isNotNull();
    }

    @Then("my latest past trip went from {string} to {string} with no charge")
    public void latestPastTrip(String from, String to) {
        List<Map<String, Object>> trips = pastTrips();
        assertThat(trips).isNotEmpty();
        Map<String, Object> latest = trips.get(0);
        assertThat(latest)
                .containsEntry("status", "COMPLETED")
                .containsEntry("startHubName", from)
                .containsEntry("endHubName", to);
        // A real hold and release exist in the ledger for this trip; neither is a charge line.
        assertThat((List<?>) latest.get("charges")).isEmpty();
    }

    private List<Map<String, Object>> upcoming() {
        return JsonPath.read(api.last().body(), "$.upcoming");
    }

    private List<Map<String, Object>> pastTrips() {
        return JsonPath.read(api.last().body(), "$.history.items");
    }
}
