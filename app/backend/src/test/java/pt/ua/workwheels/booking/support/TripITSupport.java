package pt.ua.workwheels.booking.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.application.Reconciler;
import pt.ua.workwheels.booking.application.BookingClock;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.StripeStub;
import pt.ua.workwheels.support.TestClock;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * The trip over its real HTTP surface, PostgreSQL and a stateful payment provider stub. The clock
 * stands still until the test moves it, and the background jobs run only when the test calls them.
 */
@SpringBootTest(
        properties = {
            "workwheels.booking.clock.interval-ms=3600000",
            "work-wheels.billing.reconcile-interval-ms=3600000",
            "work-wheels.booking.start-rate-limit.requests=100000",
            "work-wheels.billing.stripe.read-timeout=PT0.8S"
        })
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    TestClock.Configuration.class
})
public abstract class TripITSupport {
    protected static final StripeStub STRIPE = new StripeStub();
    protected static final TestClock CLOCK = TestClock.INSTANCE;

    @DynamicPropertySource
    static void stripe(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.billing.stripe.secret-key", () -> "sk_test_trips");
        registry.add("work-wheels.billing.stripe.base-url", STRIPE::baseUrl);
        registry.add("work-wheels.billing.stub", () -> "true");
    }

    public record Answer(int status, String body) {
        public String code() {
            return body.contains("\"code\"") ? JsonPath.read(body, "$.code") : "";
        }

        public String read(String path) {
            Object value = JsonPath.read(body, path);
            return value == null ? null : value.toString();
        }
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcClient jdbc;
    @Autowired protected TransactionTemplate tx;
    @Autowired protected BookingClock bookingClock;
    @Autowired protected Reconciler reconciler;

    protected OrganizationFixtures organizations;
    protected HubFixtures hubs;
    protected Org org;
    protected UUID hub;
    protected UUID otherHub;
    protected UUID vehicle;
    protected String employee;

    @BeforeEach
    void startWithOneEmployeeAndOneVehicle() {
        STRIPE.reset();
        STRIPE.delay(1300);
        CLOCK.reset();
        organizations = new OrganizationFixtures(jdbc, tx);
        hubs = new HubFixtures(jdbc, tx);
        org = organizations.client("Trips");
        hub = hubs.hub(org.id(), "Campus", 200);
        otherHub = hubs.hub(org.id(), "Station", 200);
        vehicle = vehicleAtHub(80);
        employee = employee();
        organizations.system(() -> {
            jdbc.sql("UPDATE department SET quota=1000 WHERE organization_id=?")
                    .param(org.id())
                    .update();
            return jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at) VALUES (?, 120, 20, 15, 15, 0, now())")
                    .param(org.id())
                    .update();
        });
    }

    @AfterEach
    void leaveNothingForOtherSuites() {
        STRIPE.releaseHeld();
        organizations.system(() -> {
            jdbc.sql("DELETE FROM ledger_entry WHERE organization_id=?").param(org.id()).update();
            jdbc.sql("DELETE FROM trip WHERE organization_id=?").param(org.id()).update();
            return jdbc.sql("DELETE FROM booking WHERE organization_id=?").param(org.id()).update();
        });
    }

    protected String employee() {
        return organizations.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
    }

    protected UUID vehicleAtHub(int battery) {
        UUID id = hubs.vehicle(org.id(), "AVAILABLE", true, hub);
        battery(id, battery);
        return id;
    }

    protected void battery(UUID id, int percent) {
        Timestamp at = Timestamp.from(CLOCK.instant().minusSeconds(1));
        organizations.system(() -> {
            jdbc.sql("DELETE FROM vehicle_telemetry_state WHERE vehicle_id=?").param(id).update();
            return jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at) VALUES (?, ?, ?, false, '{}', ?, ?)")
                    .params(id, percent, hub.toString(), at, at)
                    .update();
        });
    }

    /** A 30-minute booking that began a minute ago; the no-show deadline is 15 minutes away. */
    protected UUID booking(String subject, UUID bookedVehicle) {
        return booking(subject, bookedVehicle, CLOCK.instant().minusSeconds(60));
    }

    protected UUID booking(String subject, UUID bookedVehicle, Instant start) {
        UUID id = UUID.randomUUID();
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type, status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at) VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0, 120, 20, 15, 2500, 'EUR', NULL)")
                        .params(
                                id,
                                org.id(),
                                org.defaultDepartment(),
                                subject,
                                hub,
                                bookedVehicle,
                                Timestamp.from(start),
                                Timestamp.from(start.plus(Duration.ofMinutes(30))),
                                Timestamp.from(start.plus(Duration.ofMinutes(30))),
                                Timestamp.from(start.plus(Duration.ofMinutes(45))),
                                Timestamp.from(start.plus(Duration.ofMinutes(15))))
                        .update());
        return id;
    }

    protected Answer send(MockHttpServletRequestBuilder request, String subject) {
        try {
            MockHttpServletResponse response =
                    mvc.perform(
                                    request.header(
                                            HttpHeaders.AUTHORIZATION,
                                            "Bearer "
                                                    + TestTokens.token(
                                                            subject, "work-wheels-employee")))
                            .andReturn()
                            .getResponse();
            return new Answer(response.getStatus(), response.getContentAsString());
        } catch (Exception e) {
            throw new AssertionError("The request was not handled", e);
        }
    }

    protected Answer start(UUID booking, String subject) {
        return send(post("/api/v1/bookings/{id}/trip", booking), subject);
    }

    protected Answer startNow(String key, int minutes) {
        return send(
                post("/api/v1/trips")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"hubId\":\""
                                        + hub
                                        + "\",\"type\":\"ELECTRIC_BIKE\",\"durationMinutes\":"
                                        + minutes
                                        + "}"),
                employee);
    }

    protected Answer end(String trip, UUID returnHub, String subject) {
        return send(
                post("/api/v1/trips/{id}/end", trip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hubId\":\"" + returnHub + "\"}"),
                subject);
    }

    protected Answer trip(String id) {
        return send(get("/api/v1/trips/{id}", id), employee);
    }

    protected List<Map<String, Object>> rows(String sql, Object... parameters) {
        return organizations.system(() -> jdbc.sql(sql).params(parameters).query().listOfRows());
    }

    protected String one(String sql, Object... parameters) {
        return organizations.system(
                () -> jdbc.sql(sql).params(parameters).query(String.class).optional().orElse(null));
    }

    protected String bookingStatus(UUID booking) {
        return one("SELECT status FROM booking WHERE id=?", booking);
    }

    protected String vehicleState(UUID id) {
        return one("SELECT state FROM vehicle WHERE id=?", id);
    }

    /** Trips of a booking as {@code STATUS:reason}, oldest first. */
    protected List<String> trips(UUID booking) {
        return rows(
                        "SELECT status || coalesce(':' || failure_reason, '') AS t FROM trip WHERE booking_id=? ORDER BY start_requested_at, version DESC, id",
                        booking)
                .stream()
                .map(row -> row.get("t").toString())
                .toList();
    }

    /** Ledger of a booking as {@code KIND:STATUS}. */
    protected List<String> ledger(UUID booking) {
        return rows(
                        "SELECT l.kind || ':' || l.status AS l FROM ledger_entry l JOIN trip t ON t.id=l.trip_id WHERE t.booking_id=? ORDER BY 1",
                        booking)
                .stream()
                .map(row -> row.get("l").toString())
                .toList();
    }

    /** Runs the billing job until no release is waiting. */
    protected void settleReleases() {
        for (int i = 0; i < 60; i++) {
            reconciler.runOnce();
            if (rows(
                            "SELECT 1 FROM ledger_entry WHERE organization_id=? AND kind='DEPOSIT_RELEASE' AND status='PENDING'",
                            org.id())
                    .isEmpty()) return;
        }
        assertThat(
                        rows(
                                "SELECT kind, status, provider_ref FROM ledger_entry WHERE organization_id=? AND status='PENDING'",
                                org.id()))
                .as("releases that never settled")
                .isEmpty();
    }
}
