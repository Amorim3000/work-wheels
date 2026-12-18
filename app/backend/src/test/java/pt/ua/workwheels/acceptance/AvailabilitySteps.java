package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityScenario;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Reading;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.availability.PostgresAvailabilityWorld;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.MutableClock;

/** WW-29 over HTTP. The Given steps describe the state; it is stored at the first request. */
public class AvailabilitySteps {
    private static final Map<String, Place> HUBS =
            Map.of(
                    "Outpatient Clinic",
                    Place.REQUESTED,
                    "Main Building",
                    Place.NEAR,
                    "North Depot",
                    Place.FOREIGN);

    private final ApiClient api;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final MutableClock clock;
    private final List<Bike> bikes = new ArrayList<>();
    private final List<Slot> slots = new ArrayList<>();
    private int quota;
    private PostgresAvailabilityWorld world;
    private String type;
    private String start;
    private int minutes;
    private HttpResponse<String> found;

    @Autowired
    AvailabilitySteps(ApiClient api, JdbcClient jdbc, TransactionTemplate tx, MutableClock clock) {
        this.api = api;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    @After("@REQ_WW-29")
    public void reset() {
        clock.reset();
        if (world != null) {
            FleetTestConfiguration.SCENARIO_MEMBERSHIPS.remove(world.subject);
        }
    }

    // ---- state -------------------------------------------------------------------------------

    @Given("it is {string}")
    public void itIs(String now) {
        assertThat(Instant.parse(now)).isEqualTo(AvailabilityScenario.NOW);
        clock.set(AvailabilityScenario.NOW);
    }

    @Given("Marta is an employee of a department with a quota of {int} vehicle(s)")
    public void quota(int vehicles) {
        quota = vehicles;
    }

    @Given("the hub {string} has these vehicles:")
    public void vehicles(String hub, DataTable table) {
        for (Map<String, String> row : table.asMaps()) {
            bikes.add(
                    new Bike(
                            row.get("vehicle"),
                            HUBS.get(hub),
                            row.get("type"),
                            row.get("state"),
                            row.get("active").equals("yes"),
                            Reading.of(Integer.parseInt(row.get("battery")), 5)));
        }
    }

    @Given("the hub {string} has an electric bike {string}")
    @Given(
            "the hub {string} of another organization, 100 metres away, has an electric bike {string}")
    public void electricBike(String hub, String vehicle) {
        electricBike(hub, vehicle, 80);
    }

    @Given("the hub {string} has an electric bike {string} with {int} percent battery")
    public void electricBike(String hub, String vehicle, int battery) {
        electricBike(hub, vehicle, battery, 5);
    }

    @Given(
            "the hub {string} has an electric bike {string} with {int} percent battery read {int} seconds ago")
    public void electricBike(String hub, String vehicle, int battery, int age) {
        bikes.add(Bike.at(HUBS.get(hub), vehicle).withReading(Reading.of(battery, age)));
    }

    @Given("{string} is booked from {string} to {string}")
    public void booked(String vehicle, String from, String to) {
        slots.add(Slot.confirmed(index(vehicle), false, minute(from), minute(to)));
    }

    @Given("her department has booked {string} from {string} to {string}")
    public void bookedByTheDepartment(String vehicle, String from, String to) {
        slots.add(Slot.confirmed(index(vehicle), true, minute(from), minute(to)));
    }

    private int index(String vehicle) {
        return bikes.stream().map(Bike::name).toList().indexOf(vehicle);
    }

    private static int minute(String instant) {
        return Math.toIntExact(
                Duration.between(AvailabilityScenario.NOW, Instant.parse(instant)).toMinutes());
    }

    private void store() {
        if (world != null) {
            return;
        }
        world =
                new PostgresAvailabilityWorld(
                        null, // requests go through the real port, by ApiClient
                        jdbc,
                        tx,
                        new AvailabilityScenario(
                                Rules.DEFAULT, quota, bikes, slots, Request.now(1)));
        HUBS.forEach((name, place) ->
                world.sql("UPDATE hub SET name = ? WHERE id = ?", name, world.hubs.get(place)));
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                world.subject,
                List.of(
                        new Membership(
                                world.subject,
                                Role.EMPLOYEE,
                                world.own.id(),
                                world.own.defaultDepartment(),
                                "Hospital da Ria",
                                "Rehabilitation")));
        api.signInWithToken(world.token());
    }

    // ---- requests ----------------------------------------------------------------------------

    @When("Marta searches {string} for a(n) {word} bike from {string} for {int} minutes")
    public void search(String hub, String kind, String from, int duration) {
        store();
        type = kind.toUpperCase() + "_BIKE";
        start = from;
        minutes = duration;
        found = search(world.hubs.get(HUBS.get(hub)));
    }

    private HttpResponse<String> search(UUID hub) {
        return api.send(
                "GET",
                "/api/v1/availability?hubId=%s&type=%s&start=%s&durationMinutes=%d"
                        .formatted(
                                hub,
                                type,
                                URLEncoder.encode(start, StandardCharsets.UTF_8),
                                minutes),
                null);
    }

    private HttpResponse<String> book(String from) {
        return api.send(
                "POST",
                "/api/v1/bookings",
                """
                {"hubId":"%s","type":"%s","start":"%s","durationMinutes":%d}
                """
                        .formatted(world.hubs.get(Place.REQUESTED), type, from, minutes));
    }

    // ---- answers -----------------------------------------------------------------------------

    private <T> T answer(String path) {
        assertThat(found.statusCode()).as(found.body()).isEqualTo(200);
        return JsonPath.read(found.body(), path);
    }

    private List<String> offered() {
        List<String> identifiers = answer("$.vehicles[*].identifier");
        return identifiers.stream().map(world::plain).toList();
    }

    @Then("she is offered {string}")
    public void offers(String vehicle) {
        assertThat(offered()).containsExactly(vehicle);
        assertThat((String) answer("$.reason")).isNull();
    }

    @Then("she is offered {string} with {int} percent battery")
    @Then("she is offered {string} with {int} percent battery and nothing else")
    public void offers(String vehicle, int battery) {
        offers(vehicle);
        assertThat((Integer) answer("$.vehicles[0].batteryPercent")).isEqualTo(battery);
        assertThat((Boolean) answer("$.vehicles[0].batteryUnknown")).isFalse();
    }

    @Then("she is offered {string} with an unknown battery")
    public void offersUnknown(String vehicle) {
        offers(vehicle);
        assertThat((Integer) answer("$.vehicles[0].batteryPercent")).isNull();
        assertThat((Boolean) answer("$.vehicles[0].batteryUnknown")).isTrue();
    }

    @Then("she is offered {string} in this order")
    public void offersInOrder(String vehicles) {
        assertThat(offered()).containsExactlyElementsOf(Arrays.asList(vehicles.split(", ")));
    }

    @Then("she is offered no vehicle")
    public void offersNothing() {
        assertThat(offered()).isEmpty();
    }

    @Then("she is offered no vehicle because of {string}")
    public void offersNothing(String reason) {
        offersNothing();
        assertThat((String) answer("$.reason")).isEqualTo(reason);
    }

    @Then("the next free start is {string}")
    public void nextFreeStart(String expected) {
        assertThat((String) answer("$.alternatives.nextFreeStart.start")).isEqualTo(expected);
    }

    @Then("there is no next free start")
    public void noNextFreeStart() {
        assertThat((Object) answer("$.alternatives.nextFreeStart")).isNull();
    }

    @Then("the other hubs are {string}")
    public void otherHubs(String names) {
        assertThat((List<String>) answer("$.alternatives.otherHubs[*].name"))
                .containsExactlyElementsOf(Arrays.asList(names.split(", ")));
    }

    @Then("there are no other hubs")
    public void noOtherHubs() {
        assertThat((List<?>) answer("$.alternatives.otherHubs")).isEmpty();
    }

    @Then("her booking of the same period is accepted on {string}")
    public void bookingAccepted(String vehicle) {
        accepted(book(start), vehicle);
    }

    @Then("her booking from the next free start is accepted on {string}")
    public void bookingAtTheNextFreeStart(String vehicle) {
        accepted(book(answer("$.alternatives.nextFreeStart.start")), vehicle);
    }

    private void accepted(HttpResponse<String> booking, String vehicle) {
        assertThat(booking.statusCode()).as(booking.body()).isEqualTo(201);
        assertThat(world.plain(JsonPath.read(booking.body(), "$.vehicle.identifier")))
                .isEqualTo(vehicle);
    }

    @Then("her booking of the same period is refused with {string}")
    public void bookingRefusedWith(String code) {
        HttpResponse<String> booking = book(start);
        assertThat(booking.statusCode()).as(booking.body()).isEqualTo(409);
        assertThat((String) JsonPath.read(booking.body(), "$.code")).isEqualTo(code);
    }

    @Then("the search is refused with {string} on {string}")
    public void searchRefused(String code, String fields) {
        assertThat(found.statusCode()).isEqualTo(422);
        assertThat((String) JsonPath.read(found.body(), "$.code")).isEqualTo(code);
        assertThat((List<String>) JsonPath.read(found.body(), "$.fields[*].field"))
                .containsExactlyInAnyOrder(fields.split(","));
    }

    @Then("the answer does not mention {string} or {string}")
    public void doesNotMention(String vehicle, String hub) {
        assertThat(found.body()).doesNotContain(vehicle, hub);
    }

    @Then("the hub is not found, exactly as a hub that does not exist")
    public void hubNotFound() {
        HttpResponse<String> unknown = search(UUID.randomUUID());
        assertThat(found.statusCode()).isEqualTo(404);
        assertThat(found.body()).isEqualTo(unknown.body());
    }
}
