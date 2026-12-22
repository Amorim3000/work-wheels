package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.application.Reconciler;
import pt.ua.workwheels.booking.application.BookingClock;
import pt.ua.workwheels.booking.application.OverdueJob;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;
import pt.ua.workwheels.support.TestTokens;

/**
 * Acceptance steps of WW-87 (start) and WW-88 (end): every action goes through the real HTTP API.
 * The server clock is real, so time passes by moving the stored booking and trip times back.
 */
public class TripSteps {
    private final ApiClient api;
    private final JdbcClient jdbc;
    private final BookingClock bookingClock;
    private final Reconciler reconciler;
    private final OverdueJob overdueJob;
    private final OrganizationFixtures organizations;
    private final HubFixtures hubs;

    private Org org;
    private UUID hub;
    private UUID otherHub;
    private UUID vehicle;
    private UUID otherVehicle;
    private UUID booking;
    private String person;
    private String tripId;
    private String previousTripId;
    private long providerCallsAtOutage;
    private String colleague;
    private String colleagueTrip;
    private List<HttpResponse<String>> both;

    @Autowired
    TripSteps(
            ApiClient api,
            JdbcClient jdbc,
            TransactionTemplate tx,
            BookingClock bookingClock,
            Reconciler reconciler,
            OverdueJob overdueJob) {
        this.overdueJob = overdueJob;
        this.api = api;
        this.jdbc = jdbc;
        this.bookingClock = bookingClock;
        this.reconciler = reconciler;
        this.organizations = new OrganizationFixtures(jdbc, tx);
        this.hubs = new HubFixtures(jdbc, tx);
    }

    @After("@REQ_WW-87 or @REQ_WW-88 or @REQ_WW-89 or @REQ_WW-118 or @TEST_WW-290")
    public void removePayments() {
        CucumberSpringConfiguration.STRIPE.reset();
        if (org == null) return;
        organizations.system(() -> {
            jdbc.sql("DELETE FROM ledger_entry WHERE organization_id=?").param(org.id()).update();
            jdbc.sql("DELETE FROM trip WHERE organization_id=?").param(org.id()).update();
            return jdbc.sql("DELETE FROM booking WHERE organization_id=?").param(org.id()).update();
        });
    }

    // ---- situation -----------------------------------------------------------------------------

    @Given("an employee with an open booking for a vehicle at the hub")
    public void employeeWithOpenBooking() {
        CucumberSpringConfiguration.STRIPE.reset();
        org = organizations.client("Trip acceptance");
        hub = hubs.hub(org.id(), "Campus", 10);
        otherHub = hubs.hub(org.id(), "Station", 10);
        vehicle = vehicleWithBattery(80);
        organizations.system(() -> {
            jdbc.sql("UPDATE department SET quota=10 WHERE organization_id=?")
                    .param(org.id())
                    .update();
            return jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at) VALUES (?, 120, 20, 15, 15, 0, now())")
                    .param(org.id())
                    .update();
        });
        signInAsNewEmployee();
        booking = bookingOf(person, vehicle);
    }

    @Given("another employee of the organization without a booking")
    public void signInAsNewEmployee() {
        person = newEmployee();
        api.signInWithToken(TestTokens.token(person, "work-wheels-employee"));
    }

    @Given("the booked vehicle has {int} percent battery")
    public void bookedVehicleBattery(int percent) {
        battery(vehicle, percent);
    }

    @Given("another equivalent vehicle with {int} percent battery is at the hub")
    public void anotherVehicle(int percent) {
        otherVehicle = vehicleWithBattery(percent);
    }

    @Given("the booking started {int} minutes ago")
    public void bookingStartedAgo(int minutes) {
        organizations.system(() -> {
            jdbc.sql(
                            "UPDATE trip SET start_requested_at=start_requested_at - make_interval(mins => ?) WHERE booking_id=?")
                    .params(minutes, booking)
                    .update();
            return jdbc.sql(
                            """
                            UPDATE booking SET start_at=now() - d, end_at=now() - d + interval '30 minutes',
                              quota_end=now() - d + interval '30 minutes', blocked_until=now() - d + interval '45 minutes',
                              no_show_deadline=now() - d + interval '15 minutes'
                            FROM (SELECT make_interval(mins => ?) AS d) shift WHERE id=?\
                            """)
                    .params(minutes, booking)
                    .update();
        });
    }

    /** WW-89: moves the whole booking window later, so its start is in the future. */
    @Given("my booking starts in {int} hours instead")
    public void bookingStartsLater(int hours) {
        organizations.system(() ->
                jdbc.sql(
                                """
                                UPDATE booking SET start_at=start_at + d, end_at=end_at + d, quota_end=quota_end + d,
                                  blocked_until=blocked_until + d, no_show_deadline=no_show_deadline + d
                                FROM (SELECT make_interval(hours => ?) AS d) shift WHERE id=?\
                                """)
                        .params(hours, booking)
                        .update());
    }

    @Given("the provider declines the deposit")
    public void providerDeclines() {
        CucumberSpringConfiguration.STRIPE.declining(true);
    }

    @Given("the provider accepts the deposit")
    public void providerAccepts() {
        CucumberSpringConfiguration.STRIPE.declining(false);
    }

    @Given("the provider holds the deposit but its answer is lost")
    public void providerAnswerIsLost() {
        CucumberSpringConfiguration.STRIPE.failNext(Operation.CONFIRM, Fault.RESET_AFTER);
    }

    /** WW-290: the provider fails every call from now on; the calls made so far are counted. */
    @Given("the provider is unavailable")
    public void providerUnavailable() {
        providerCallsAtOutage = CucumberSpringConfiguration.STRIPE.log().size();
        CucumberSpringConfiguration.STRIPE.faults(call -> Fault.ERROR_BEFORE);
    }

    @Given("the provider is available again")
    public void providerAvailableAgain() {
        CucumberSpringConfiguration.STRIPE.faults(call -> null);
    }

    @Given("a blocking ticket is open for the vehicle")
    public void blockingTicket() {
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking, fault_category, description, status, created_at, deadline, created_by) VALUES (?, ?, ?, 'REPAIR', 'P2', true, 'BRAKES', 'Synthetic', 'OPEN', now(), now() + interval '1 day', 'acceptance')")
                        .params(UUID.randomUUID(), vehicle, org.id())
                        .update());
    }

    @Given("the other hub is full")
    public void otherHubIsFull() {
        hubs.vehicles(10, org.id(), otherHub);
    }

    @Given("the other hub has one free place")
    public void otherHubHasOnePlace() {
        hubs.vehicles(9, org.id(), otherHub);
    }

    @Given("a colleague is also on a trip")
    public void colleagueOnTrip() {
        colleague = newEmployee();
        UUID theirs = bookingOf(colleague, vehicleWithBattery(80));
        HttpResponse<String> started =
                client(colleague).send("POST", "/api/v1/bookings/" + theirs + "/trip", null);
        assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
        colleagueTrip = JsonPath.read(started.body(), "$.id");
    }

    // ---- actions -------------------------------------------------------------------------------

    @When("I start my booked trip( again)")
    @When("I start that booked trip")
    public void startBookedTrip() {
        remember(api.send("POST", "/api/v1/bookings/" + booking + "/trip", null));
    }

    @When("I cancel my booking")
    public void cancelMyBooking() {
        api.send("POST", "/api/v1/bookings/" + booking + "/cancel", null);
    }

    /** Same loop as the integration tests: a release may need several passes of the reconciler. */
    @When("the pending releases are settled")
    public void pendingReleasesSettled() {
        for (int i = 0; i < 60 && pendingReleases() > 0; i++) {
            reconciler.runOnce();
        }
        assertThat(pendingReleases()).as("releases that never settled").isZero();
    }

    private long pendingReleases() {
        return Long.parseLong(
                one(
                        "SELECT count(*)::text FROM ledger_entry WHERE organization_id=? AND kind='DEPOSIT_RELEASE' AND status='PENDING'",
                        org.id()));
    }

    @When("I use a vehicle now for {int} minutes")
    public void useNow(int minutes) {
        ApiClient keyed = client(person);
        remember(
                keyed.send(
                        "POST",
                        "/api/v1/trips",
                        "{\"hubId\":\""
                                + hub
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"durationMinutes\":"
                                + minutes
                                + "}",
                        "Idempotency-Key",
                        UUID.randomUUID().toString()));
    }

    @When("I end the trip at the other hub")
    public void endAtOtherHub() {
        endAt(otherHub);
    }

    /** WW-118: the planned end moves back, so the return happens that many minutes after it. */
    @When("I end the trip at the other hub {int} minutes after the planned end")
    public void endLate(int minutes) {
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET planned_end=now() - make_interval(mins => ?) WHERE id=?::uuid")
                        .params(minutes, tripId)
                        .update());
        endAt(otherHub);
    }

    /** WW-118: the planned end moves back, then the overdue job runs once. */
    @When("the trip is {int} minutes past its planned end and the overdue job runs")
    public void overdueJobRuns(int minutes) {
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET planned_end=now() - make_interval(mins => ?) WHERE id=?::uuid")
                        .params(minutes, tripId)
                        .update());
        overdueJob.runOnce();
    }

    @Given("I reported a fault of the vehicle during the trip")
    public void faultReportedDuringTrip() {
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking, fault_category, description, status, created_at, deadline, created_by) VALUES (?, ?, ?, 'REPAIR', 'P2', false, 'BRAKES', 'Synthetic report of the trip user', 'OPEN', now(), now() + interval '1 day', ?)")
                        .params(UUID.randomUUID(), vehicle, org.id(), person)
                        .update());
    }

    @When("the fleet manager closes the trip after recovery, confirming the fault: {word}")
    public void fleetManagerCloses(String confirmed) {
        api.signInAs(ApiClient.Persona.FLEET_MANAGER);
        api.setLast(
                api.send(
                        "POST",
                        "/api/v1/trips/" + tripId + "/recovery",
                        "{\"faultConfirmed\":" + "yes".equals(confirmed) + "}"));
    }

    @Then("my trip is {string} with one open recovery ticket")
    public void overdueWithTicket(String status) {
        assertThat(one("SELECT status FROM trip WHERE id=?::uuid", tripId)).isEqualTo(status);
        assertThat(
                        one(
                                "SELECT count(*)::text FROM maintenance_ticket WHERE kind='RECOVERY' AND trip_id=?::uuid AND status <> 'RESOLVED'",
                                tripId))
                .isEqualTo("1");
    }

    @Then("my deposit is {word} and not {word}")
    public void depositOutcome(String done, String notDone) {
        String kind = "captured".equals(done) ? "DEPOSIT_CAPTURE" : "DEPOSIT_RELEASE";
        String other = "captured".equals(notDone) ? "DEPOSIT_CAPTURE" : "DEPOSIT_RELEASE";
        assertThat(
                        one(
                                "SELECT count(*)::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='"
                                        + kind
                                        + "'",
                                tripId))
                .isEqualTo("1");
        assertThat(
                        one(
                                "SELECT count(*)::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='"
                                        + other
                                        + "'",
                                tripId))
                .isEqualTo("0");
    }

    @When("I end the trip at a hub that does not exist")
    public void endAtUnknownHub() {
        endAt(UUID.randomUUID());
    }

    @When("I end the trip at a hub of another organization")
    public void endAtForeignHub() {
        endAt(hubs.hub(organizations.client("Foreign").id(), "Foreign", 5));
    }

    @When("we both end our trips at the other hub at the same time")
    public void endTogether() throws Exception {
        CyclicBarrier together = new CyclicBarrier(2);
        CompletableFuture<HttpResponse<String>> mine = endAfter(together, person, tripId);
        CompletableFuture<HttpResponse<String>> theirs =
                endAfter(together, colleague, colleagueTrip);
        both = List.of(mine.get(30, TimeUnit.SECONDS), theirs.get(30, TimeUnit.SECONDS));
    }

    @When("the booking clock runs")
    public void clockRuns() {
        bookingClock.runOnce();
    }

    @When("the billing job runs")
    public void billingJobRuns() {
        reconciler.runOnce();
    }

    @When("{int} minutes are left until the planned end")
    public void minutesLeft(int minutes) {
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET planned_end=now() + make_interval(mins => ?) WHERE id=?::uuid")
                        .params(minutes, tripId)
                        .update());
        remember(api.send("GET", "/api/v1/trips/" + tripId, null));
    }

    /** The default 10-minute grace (BR13) separates the planned end from the return-by time. */
    @When("the trip has been in overtime for {int} minutes and {int} seconds")
    public void inOvertime(int minutes, int seconds) {
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET planned_end=now() - make_interval(mins => ?, secs => ?) WHERE id=?::uuid")
                        .params(minutes + 10, seconds, tripId)
                        .update());
        remember(api.send("GET", "/api/v1/trips/" + tripId, null));
    }

    // ---- results -------------------------------------------------------------------------------

    @Then("the trip answer is {int} with trip status {string}")
    public void answerWithStatus(int status, String tripStatus) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(status);
        assertThat(JsonPath.<String>read(api.last().body(), "$.status")).isEqualTo(tripStatus);
    }

    @Then("the cancel answer is {int}")
    public void cancelAnswer(int status) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(status);
    }

    /** Keyed by booking: a start that was never answered leaves no trip id on the client side. */
    @Then("the ledger of my booking has exactly {int} deposit release(s) and no capture")
    public void ledgerOfTheBooking(int releases) {
        String trips = "trip_id IN (SELECT id FROM trip WHERE booking_id=?)";
        assertThat(
                        one(
                                "SELECT count(*)::text FROM ledger_entry WHERE kind='DEPOSIT_RELEASE' AND "
                                        + trips,
                                booking))
                .isEqualTo(Integer.toString(releases));
        assertThat(
                        one(
                                "SELECT count(*)::text FROM ledger_entry WHERE kind='DEPOSIT_CAPTURE' AND "
                                        + trips,
                                booking))
                .isEqualTo("0");
    }

    @Then("the cancel made no call to the provider")
    public void cancelMadeNoProviderCall() {
        assertThat(CucumberSpringConfiguration.STRIPE.log()).hasSize((int) providerCallsAtOutage);
    }

    @Then("the trip answer is {int} with code {string}")
    public void answerWithCode(int status, String code) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(status);
        if (code.isEmpty()) assertThat(api.last().body()).doesNotContain("\"code\"");
        else assertThat(JsonPath.<String>read(api.last().body(), "$.code")).isEqualTo(code);
    }

    @Then("both answers are the same trip")
    public void sameTrip() {
        assertThat(previousTripId).isNotNull().isEqualTo(tripId);
    }

    @Then("my booking is {string} and its vehicle is {string}")
    public void bookingAndVehicle(String bookingStatus, String vehicleState) {
        assertThat(one("SELECT status FROM booking WHERE id=?", booking)).isEqualTo(bookingStatus);
        assertThat(one("SELECT state FROM vehicle WHERE id=?", vehicle)).isEqualTo(vehicleState);
    }

    @Then("my booking is {string} and its vehicle is {string} away from any hub")
    public void bookingAndVehicleAway(String bookingStatus, String vehicleState) {
        bookingAndVehicle(bookingStatus, vehicleState);
        assertThat(hubs.currentHub(vehicle)).isNull();
    }

    @Then("the trip uses the other vehicle and the booked vehicle is {string}")
    public void usesOtherVehicle(String state) {
        assertThat(one("SELECT vehicle_id::text FROM trip WHERE id=?::uuid", tripId))
                .isEqualTo(otherVehicle.toString());
        assertThat(one("SELECT state FROM vehicle WHERE id=?", vehicle)).isEqualTo(state);
    }

    @Then("the planned end is {int} minutes after the start")
    public void plannedEnd(int minutes) {
        Instant start = Instant.parse(JsonPath.read(api.last().body(), "$.actualStart"));
        Instant end = Instant.parse(JsonPath.read(api.last().body(), "$.plannedEnd"));
        assertThat(Duration.between(start, end))
                .isCloseTo(Duration.ofMinutes(minutes), Duration.ofSeconds(10));
    }

    @Then("the provider holds exactly {int} deposit(s) for my booking")
    public void depositsHeld(int count) {
        List<String> trips =
                organizations.system(() ->
                        jdbc.sql("SELECT id::text FROM trip WHERE booking_id=?")
                                .param(booking)
                                .query(String.class)
                                .list());
        assertThat(CucumberSpringConfiguration.STRIPE.fundsHeld())
                .filteredOn(trips::contains)
                .hasSize(count);
    }

    @Then("the booking has no trip and no ledger entry")
    public void nothingRecorded() {
        assertThat(one("SELECT count(*)::text FROM trip WHERE booking_id=?", booking))
                .isEqualTo("0");
        assertThat(one("SELECT count(*)::text FROM ledger_entry WHERE organization_id=?", org.id()))
                .isEqualTo("0");
    }

    @Then("my booking has exactly {int} deposit release(s)")
    public void depositReleases(int count) {
        assertThat(
                        one(
                                "SELECT count(*)::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='DEPOSIT_RELEASE'",
                                tripId))
                .isEqualTo(Integer.toString(count));
    }

    @Then("my trip has no overtime charge")
    public void noOvertime() {
        assertThat(
                        one(
                                "SELECT count(*)::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                                tripId))
                .isEqualTo("0");
    }

    @Then("my trip has one overtime charge of {int} cents billed to my department, {string}")
    public void overtimeCharge(int cents, String status) {
        List<Map<String, Object>> rows =
                organizations.system(() ->
                        jdbc.sql(
                                        "SELECT l.amount_cents, l.status, l.idempotency_key, l.department_id = t.department_id AS same_department FROM ledger_entry l JOIN trip t ON t.id=l.trip_id WHERE l.trip_id=?::uuid AND l.kind='OVERTIME'")
                                .param(tripId)
                                .query()
                                .listOfRows());
        assertThat(rows)
                .singleElement()
                .satisfies(row -> {
                    assertThat(((Number) row.get("amount_cents")).intValue()).isEqualTo(cents);
                    assertThat(row.get("status")).isEqualTo(status);
                    assertThat(row.get("idempotency_key"))
                            .isEqualTo("trip:" + tripId + ":OVERTIME");
                    assertThat(row.get("same_department")).isEqualTo(true);
                });
    }

    @Then("the vehicle is {string} at the other hub")
    public void vehicleAtOtherHub(String state) {
        assertThat(one("SELECT state FROM vehicle WHERE id=?", vehicle)).isEqualTo(state);
        assertThat(hubs.currentHub(vehicle)).isEqualTo(otherHub);
    }

    @Then("the answer suggests the starting hub")
    public void suggestsStartingHub() {
        assertThat(JsonPath.<List<String>>read(api.last().body(), "$.alternatives[*].hubId"))
                .containsExactly(hub.toString());
    }

    @Then("I must return by {int} minutes after the planned end")
    public void returnBy(int minutes) {
        Instant planned =
                organizations.system(() ->
                        jdbc.sql("SELECT planned_end FROM trip WHERE id=?::uuid")
                                .param(tripId)
                                .query(Timestamp.class)
                                .single()
                                .toInstant());
        assertThat(Instant.parse(JsonPath.read(api.last().body(), "$.returnBy")))
                .isEqualTo(planned.plus(Duration.ofMinutes(minutes)));
    }

    @Then("my trip is still in progress")
    public void stillInProgress() {
        assertThat(one("SELECT status FROM trip WHERE id=?::uuid", tripId))
                .isEqualTo("IN_PROGRESS");
        assertThat(one("SELECT state FROM vehicle WHERE id=?", vehicle)).isEqualTo("IN_USE");
    }

    @Then("one return is completed and the other is refused with {string}")
    public void oneCompletes(String code) {
        assertThat(both).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        assertThat(both)
                .filteredOn(r -> r.statusCode() == 409)
                .allMatch(r -> JsonPath.read(r.body(), "$.code").equals(code));
    }

    @Then("the other hub has no free place and is not above its capacity")
    public void hubExactlyFull() {
        assertThat(hubs.occupancy(otherHub)).isEqualTo(10);
    }

    @Then("the trip shows no warning")
    public void noWarning() {
        assertThat(JsonPath.<List<String>>read(api.last().body(), "$.warnings[*].code")).isEmpty();
    }

    @Then("the trip warns {string}")
    public void warns(String code) {
        assertThat(JsonPath.<List<String>>read(api.last().body(), "$.warnings[*].code"))
                .containsExactly(code);
    }

    @Then("the trip warns {string} with the end of the {int} minute grace")
    public void warnsWithGrace(String code, int grace) {
        warns(code);
        Instant planned = Instant.parse(JsonPath.read(api.last().body(), "$.plannedEnd"));
        assertThat(Instant.parse(JsonPath.read(api.last().body(), "$.warnings[0].returnBy")))
                .isEqualTo(planned.plus(Duration.ofMinutes(grace)));
    }

    @Then("the trip reminds about overtime {int} minutes after the return-by time")
    public void remindsAboutOvertime(int minutes) {
        String body = api.last().body();
        assertThat(JsonPath.<List<String>>read(body, "$.warnings[*].code"))
                .containsExactly("RETURN_BY", "OVERTIME_RUNNING");
        Instant returnBy = Instant.parse(JsonPath.read(body, "$.returnBy"));
        assertThat(returnBy)
                .isEqualTo(
                        Instant.parse(JsonPath.read(body, "$.plannedEnd"))
                                .plus(Duration.ofMinutes(10)));
        assertThat(Instant.parse(JsonPath.read(body, "$.warnings[1].at")))
                .isEqualTo(returnBy.plus(Duration.ofMinutes(minutes)));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private void endAt(UUID target) {
        remember(
                api.send(
                        "POST",
                        "/api/v1/trips/" + tripId + "/end",
                        "{\"hubId\":\"" + target + "\"}"));
    }

    private CompletableFuture<HttpResponse<String>> endAfter(
            CyclicBarrier together, String who, String trip) {
        ApiClient caller = client(who);
        return CompletableFuture.supplyAsync(() -> {
            try {
                together.await(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return caller.send(
                    "POST", "/api/v1/trips/" + trip + "/end", "{\"hubId\":\"" + otherHub + "\"}");
        });
    }

    /** The prefix makes the test context resolve the role in the database. */
    private String newEmployee() {
        return organizations.member(
                FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + UUID.randomUUID(),
                org.id(),
                org.defaultDepartment(),
                Role.EMPLOYEE);
    }

    private ApiClient client(String who) {
        return api.copyWithToken(TestTokens.token(who, "work-wheels-employee"));
    }

    private void remember(HttpResponse<String> response) {
        api.setLast(response);
        if (response.statusCode() < 300) {
            previousTripId = tripId;
            tripId = JsonPath.read(response.body(), "$.id");
        }
    }

    private UUID vehicleWithBattery(int percent) {
        UUID id = hubs.vehicle(org.id(), "AVAILABLE", true, hub);
        battery(id, percent);
        return id;
    }

    private void battery(UUID id, int percent) {
        organizations.system(() -> {
            jdbc.sql("DELETE FROM vehicle_telemetry_state WHERE vehicle_id=?").param(id).update();
            return jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at) VALUES (?, ?, ?, false, '{}', now() - interval '1 second', now() - interval '1 second')")
                    .params(id, percent, hub.toString())
                    .update();
        });
    }

    private UUID bookingOf(String who, UUID booked) {
        UUID id = UUID.randomUUID();
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type, status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at) SELECT ?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', s, s + interval '30 minutes', s + interval '30 minutes', s + interval '45 minutes', s + interval '15 minutes', 0, 120, 20, 15, 2500, 'EUR', NULL FROM (SELECT now() - interval '1 minute' AS s) t")
                        .params(id, org.id(), org.defaultDepartment(), who, hub, booked)
                        .update());
        return id;
    }

    private String one(String sql, Object parameter) {
        return organizations.system(
                () -> jdbc.sql(sql).param(parameter).query(String.class).single());
    }
}
