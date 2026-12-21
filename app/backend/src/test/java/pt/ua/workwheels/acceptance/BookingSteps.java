package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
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
import pt.ua.workwheels.support.MutableClock;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.TestTokens;

/** Cucumber HTTP steps for the WW-30 booking acceptance scenarios. */
public class BookingSteps {
    private final ApiClient api;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final FleetApi fleet;
    private final CreateBooking createBooking;
    private final MutableClock clock;
    private UUID hubId;
    private UUID organizationId;
    private UUID departmentId;
    private UUID vehicleId;
    private UUID br20NoHistoryVehicleId;
    private UUID br20LongGapVehicleId;
    private UUID br20ShortGapVehicleId;
    private String vehicleType;
    private String employee;
    private Instant start;
    private List<String> raceOutcomes = List.of();

    @Autowired
    BookingSteps(
            ApiClient api,
            JdbcClient jdbc,
            TransactionTemplate tx,
            FleetApi fleet,
            CreateBooking createBooking,
            MutableClock clock,
            pt.ua.workwheels.telemetry.domain.TelemetryIngestion ingestion) {
        this.ingestion = ingestion;
        this.api = api;
        this.jdbc = jdbc;
        this.tx = tx;
        this.fleet = fleet;
        this.createBooking = createBooking;
        this.clock = clock;
    }

    /**
     * Booking scenarios run against one pinned instant so lead-time and horizon boundaries are
     * exact.
     */
    @Given("a client employee has a hub with an available {string} vehicle")
    public void employeeHasAvailableVehicle(String type) {
        clock.set(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        OrganizationFixtures.Org organization =
                fixtures.client("WW-30 Cucumber " + UUID.randomUUID());
        organizationId = organization.id();
        vehicleType = type;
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
                                    + " VALUES (?, 90, 20, 10, 5, 0, now(), NULL)")
                    .param(organizationId)
                    .update();
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?").param(departmentId).update();
            return null;
        });
        vehicleId =
                fleet.registerIfAbsent(
                                "WW-30-" + UUID.randomUUID().toString().substring(0, 8),
                                type,
                                Map.of("model", "Synthetic booking vehicle"),
                                organizationId,
                                hubId)
                        .id();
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
        start = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        sendBooking(start, duration);
    }

    @When("I request a booking starting {int} minutes from now for {int} minutes")
    public void requestAtMinutesFromNow(int leadMinutes, int duration) {
        start = clock.instant().plus(Duration.ofMinutes(leadMinutes));
        sendBooking(start, duration);
    }

    @When("I request another 30 minute booking at the same interval")
    public void requestSameIntervalAgain() {
        sendBooking(start, 30);
    }

    @When("I request a 30 minute booking at the configured BR20 start")
    public void requestAtConfiguredBr20Start() {
        sendBooking(start, 30);
    }

    @When("I request an immediate booking for {int} minutes")
    public void requestImmediately(int duration) {
        String body =
                """
                {"hubId":"%s","type":"%s","start":"now","durationMinutes":%d}
                """
                        .formatted(hubId, vehicleType, duration);
        api.send("POST", "/api/v1/bookings", body);
    }

    @When("I request a booking starting {int} days from now for {int} minutes")
    public void requestAtDaysFromNow(int days, int duration) {
        start = clock.instant().plus(Duration.ofDays(days));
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
        sendBooking(start.plus(Duration.ofMinutes(40)), duration);
    }

    @When("I request another booking {int} minutes after the first booking ends")
    public void requestAfterTurnaroundMinutes(int minutes) {
        sendBooking(start.plus(Duration.ofMinutes(30L + minutes)), 30);
    }

    @When(
            "I request another booking {int} minutes after the first booking ends on a different vehicle")
    public void requestAdjacentOnDifferentVehicle(int minutes) {
        registerVehicle("quota-adjacent");
        sendBooking(start.plus(Duration.ofMinutes(30L + minutes)), 30);
    }

    @When("I create a second vehicle for this hub")
    public void createSecondVehicle() {
        registerVehicle("second");
    }

    private UUID registerVehicle(String label) {
        return fleet.registerIfAbsent(
                        "WW-30-" + label + "-" + UUID.randomUUID().toString().substring(0, 8),
                        vehicleType,
                        Map.of("model", "Synthetic booking vehicle"),
                        organizationId,
                        hubId)
                .id();
    }

    private final pt.ua.workwheels.telemetry.domain.TelemetryIngestion ingestion;
    private Instant lastReadingAt;

    private String identifierOf(UUID vehicle) {
        return new OrganizationFixtures(jdbc, tx)
                .system(() ->
                        jdbc.sql("SELECT identifier FROM vehicle WHERE id = ?")
                                .param(vehicle)
                                .query(String.class)
                                .single());
    }

    /** WW-28: a reading through the telemetry ingestion port, one second after the previous one. */
    private void reading(String identifier, int battery, String... faults) {
        lastReadingAt =
                lastReadingAt == null
                        ? clock.instant().minusSeconds(10)
                        : lastReadingAt.plusSeconds(1);
        ingestion.ingest(
                new pt.ua.workwheels.telemetry.domain.VehicleObservation(
                        identifier,
                        lastReadingAt,
                        battery,
                        hubId.toString(),
                        true,
                        List.of(faults)));
    }

    @When("telemetry reports the available vehicle at {int} percent battery")
    public void telemetryReportsBattery(int percent) {
        reading(identifierOf(vehicleId), percent);
    }

    @Then("the available vehicle is still {string} and is not offered for a start now")
    public void availableVehicleNotOffered(String state) {
        assertThat(
                        new OrganizationFixtures(jdbc, tx)
                                .system(() ->
                                        jdbc.sql("SELECT state FROM vehicle WHERE id = ?")
                                                .param(vehicleId)
                                                .query(String.class)
                                                .single()))
                .isEqualTo(state);
        assertThat(offeredNow()).doesNotContain(identifierOf(vehicleId));
    }

    @Then("the available vehicle is offered for a start now")
    public void availableVehicleOffered() {
        assertThat(offeredNow()).contains(identifierOf(vehicleId));
    }

    private List<String> offeredNow() {
        api.send(
                "GET",
                "/api/v1/availability?hubId="
                        + hubId
                        + "&type="
                        + vehicleType
                        + "&start=now&durationMinutes=30",
                null);
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
        return JsonPath.read(api.last().body(), "$.vehicles[*].identifier");
    }

    /** WW-28 AC2: the last answer is my booking; telemetry then reports a blocking fault on it. */
    @When("telemetry reports a blocking fault on my booked vehicle")
    public void telemetryReportsBlockingFaultOnBookedVehicle() {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(201);
        faultBookingId = JsonPath.read(api.last().body(), "$.id");
        faultBookedIdentifier = JsonPath.read(api.last().body(), "$.vehicle.identifier");
        reading(faultBookedIdentifier, 70, "E10");
    }

    private String faultBookingId;
    private String faultBookedIdentifier;

    /** WW-32 AC2/AC4: the last answer is my booking; a colleague then reports its vehicle. */
    @When("another employee of my organization reports a {string} fault on my booked vehicle")
    public void colleagueReportsFaultOnBookedVehicle(String category) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(201);
        faultBookingId = JsonPath.read(api.last().body(), "$.id");
        faultBookedIdentifier = JsonPath.read(api.last().body(), "$.vehicle.identifier");
        String colleague =
                new OrganizationFixtures(jdbc, tx)
                        .member(
                                "db-ww32-" + UUID.randomUUID(),
                                organizationId,
                                departmentId,
                                pt.ua.workwheels.organization.api.Role.EMPLOYEE);
        api.signInWithToken(TestTokens.token(colleague, "work-wheels-employee"));
        api.send(
                "POST",
                "/api/v1/fault-reports",
                "{\"vehicleIdentifier\":\""
                        + faultBookedIdentifier
                        + "\",\"faultCategory\":\""
                        + category
                        + "\"}");
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(201);
        api.signInWithToken(TestTokens.token(employee, "work-wheels-employee"));
    }

    @Then("my booking is now on another vehicle and shows no warning")
    public void bookingMovedWithoutWarning() throws InterruptedException {
        // The move runs on a background thread right after the fault is stored (WW-32).
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        api.send("GET", "/api/v1/bookings/" + faultBookingId, null);
        while (faultBookedIdentifier.equals(
                        JsonPath.read(api.last().body(), "$.vehicle.identifier"))
                && System.nanoTime() < deadline) {
            Thread.sleep(50);
            api.send("GET", "/api/v1/bookings/" + faultBookingId, null);
        }
        assertThat(api.last().statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(api.last().body(), "$.vehicle.identifier"))
                .isNotEqualTo(faultBookedIdentifier);
        assertThat((String) JsonPath.read(api.last().body(), "$.status")).isEqualTo("CONFIRMED");
        assertThat((List<String>) JsonPath.read(api.last().body(), "$.warnings")).isEmpty();
    }

    @Then("my booking keeps its vehicle and shows {string}")
    public void bookingKeptWithWarning(String warning) {
        api.send("GET", "/api/v1/bookings/" + faultBookingId, null);
        assertThat(api.last().statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(api.last().body(), "$.vehicle.identifier"))
                .isEqualTo(faultBookedIdentifier);
        assertThat((String) JsonPath.read(api.last().body(), "$.status")).isEqualTo("CONFIRMED");
        assertThat((List<String>) JsonPath.read(api.last().body(), "$.warnings"))
                .containsExactly(warning);
    }

    @When("I set the department quota to {int}")
    public void setDepartmentQuota(int quota) {
        new OrganizationFixtures(jdbc, tx)
                .system(() -> {
                    jdbc.sql("UPDATE department SET quota = ? WHERE id = ?")
                            .params(quota, departmentId)
                            .update();
                    return null;
                });
    }

    @When("the available vehicle is inactive")
    public void deactivateVehicle() {
        systemUpdate("UPDATE vehicle SET active = false WHERE id = ?", vehicleId);
    }

    @After
    public void releaseClock() {
        clock.reset();
    }

    @When("the available vehicle is allocated to another organization")
    public void allocateVehicleToAnotherOrganization() {
        OrganizationFixtures.Org foreign =
                new OrganizationFixtures(jdbc, tx).client("WW-30 foreign " + UUID.randomUUID());
        // A vehicle of another type keeps this organization's F at 1, so the effective quota
        // (XD-07: min(configured, F)) still admits the request and only vehicle eligibility
        // decides.
        fleet.registerIfAbsent(
                "WW-30-other-type-" + UUID.randomUUID().toString().substring(0, 8),
                "CARGO_BIKE",
                Map.of("model", "Synthetic booking vehicle"),
                organizationId,
                hubId);
        // V12 (fk_vehicle_current_hub): a vehicle leaves its hub before its allocation changes, so
        // a vehicle of another organization can never have this hub as its current hub. Its latest
        // telemetry still places it here with a fresh, sufficient battery.
        systemUpdate(
                "UPDATE vehicle SET current_hub_id = NULL, organization_id = ? WHERE id = ?",
                foreign.id(),
                vehicleId);
        setBattery(vehicleId, 80);
    }

    @Then("the available vehicle has no booking")
    public void availableVehicleHasNoBooking() {
        int count =
                new OrganizationFixtures(jdbc, tx)
                        .system(() ->
                                jdbc.sql("SELECT count(*) FROM booking WHERE vehicle_id = ?")
                                        .param(vehicleId)
                                        .query(Integer.class)
                                        .single());
        assertThat(count).isZero();
    }

    @When("the available vehicle is under maintenance")
    public void putVehicleInMaintenance() {
        systemUpdate("UPDATE vehicle SET state = 'MAINTENANCE' WHERE id = ?", vehicleId);
    }

    @When("the available vehicle battery is {int} percent")
    public void setVehicleBattery(int percent) {
        setBattery(vehicleId, percent);
    }

    private void setBattery(UUID vehicle, int percent) {
        Instant observed = clock.instant();
        new OrganizationFixtures(jdbc, tx)
                .system(() -> {
                    jdbc.sql(
                                    "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at) "
                                            + "VALUES (?, ?, ?, false, '{}', ?, ?) ON CONFLICT (vehicle_id) DO UPDATE SET "
                                            + "battery_percent = EXCLUDED.battery_percent, hub_id = EXCLUDED.hub_id, locked = false, "
                                            + "fault_codes = '{}', observed_at = EXCLUDED.observed_at, received_at = EXCLUDED.received_at")
                            .params(
                                    vehicle,
                                    percent,
                                    hubId.toString(),
                                    java.sql.Timestamp.from(observed),
                                    java.sql.Timestamp.from(observed))
                            .update();
                    return null;
                });
    }

    private void systemUpdate(String sql, Object... params) {
        new OrganizationFixtures(jdbc, tx)
                .system(() -> {
                    jdbc.sql(sql).params(params).update();
                    return null;
                });
    }

    @When("I lower the department quota to {int}")
    public void lowerQuota(int quota) {
        setDepartmentQuota(quota);
    }

    @When("two requests race for the last quota slot")
    public void twoRequestsRaceForLastQuotaSlot() throws Exception {
        registerVehicle("quota-race");
        setDepartmentQuota(1);
        start = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            var first = pool.submit(() -> raceRequest(employee, departmentId, ready, go));
            var second = pool.submit(() -> raceRequest(employee, departmentId, ready, go));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            raceOutcomes =
                    List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @When("I create three vehicles with the BR20 example batteries and gaps")
    public void createBr20Example() {
        start = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        UUID a = vehicleId;
        UUID b = registerVehicle("br20-b");
        UUID c = registerVehicle("br20-c");
        br20NoHistoryVehicleId = a;
        br20LongGapVehicleId = b;
        br20ShortGapVehicleId = c;
        setDepartmentQuota(3);
        setBattery(a, 40);
        setBattery(b, 80);
        setBattery(c, 95);
        insertPriorBooking(b, start.minus(Duration.ofMinutes(90)));
        insertPriorBooking(c, start.minus(Duration.ofMinutes(30)));
    }

    private void insertPriorBooking(UUID vehicle, Instant end) {
        Instant priorStart = end.minus(Duration.ofMinutes(30));
        new OrganizationFixtures(jdbc, tx)
                .system(() -> {
                    jdbc.sql(
                                    "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version) "
                                            + "VALUES (?, ?, ?, ?, ?, NULL, ?, ?, 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 90, 20, 5, 0, 'EUR', NULL, NULL, now(), NULL, 0)")
                            .params(
                                    UUID.randomUUID(),
                                    organizationId,
                                    departmentId,
                                    employee,
                                    hubId,
                                    vehicle,
                                    vehicleType,
                                    java.sql.Timestamp.from(priorStart),
                                    java.sql.Timestamp.from(end),
                                    java.sql.Timestamp.from(end),
                                    java.sql.Timestamp.from(end.plus(Duration.ofMinutes(10))),
                                    java.sql.Timestamp.from(end))
                            .update();
                    return null;
                });
    }

    @When("I request a booking starting 4 minutes from now")
    public void requestInsideMinimumLead() {
        sendBooking(clock.instant().plusSeconds(240), 30);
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
        start = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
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
        start = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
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
        start = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);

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

    @Then("exactly one race request is accepted and one is refused for the quota")
    public void raceHasOneQuotaSlot() {
        assertThat(raceOutcomes).containsExactlyInAnyOrder("accepted", "QUOTA_EXCEEDED");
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

    @Then("the selected vehicle is the BR20 90 minute gap candidate")
    public void selectedBr20Vehicle() {
        assertThat(UUID.fromString((String) JsonPath.read(api.last().body(), "$.vehicle.id")))
                .isEqualTo(br20LongGapVehicleId);
    }

    @Then("the selected vehicle is the BR20 no-history candidate")
    public void selectedBr20NoHistoryVehicle() {
        assertThat(UUID.fromString((String) JsonPath.read(api.last().body(), "$.vehicle.id")))
                .isEqualTo(br20NoHistoryVehicleId);
    }

    @Then("the selected vehicle is the BR20 30 minute gap candidate")
    public void selectedBr20ShortGapVehicle() {
        assertThat(UUID.fromString((String) JsonPath.read(api.last().body(), "$.vehicle.id")))
                .isEqualTo(br20ShortGapVehicleId);
    }

    @Then("no booking was created")
    public void noBookingWasCreated() {
        assertBookingCount(0);
    }

    @Then("exactly {int} bookings were created")
    public void exactlyBookingsWereCreated(int expected) {
        assertBookingCount(expected);
    }

    private void assertBookingCount(int expected) {
        int count =
                new OrganizationFixtures(jdbc, tx)
                        .system(() ->
                                jdbc.sql(
                                                "SELECT count(*) FROM booking WHERE organization_id = ? AND subject = ?")
                                        .params(organizationId, employee)
                                        .query(Integer.class)
                                        .single());
        assertThat(count).isEqualTo(expected);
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
