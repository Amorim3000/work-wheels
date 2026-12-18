package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-32 AC2 and AC4 (T009): a blocking fault report moves the vehicle's future bookings to an
 * equivalent vehicle right after it is stored (on a background thread, so the request never holds
 * two connections); without one the booking stays and its owner is told in the app. The periodic
 * sweep is pushed out of the test's reach, so a move seen here comes from the fault itself.
 */
@SpringBootTest(properties = "work-wheels.booking.reassignment-sweep-ms=86400000")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class FaultReportBookingMoveIT {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    private String owner;
    private String reporter;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Fault Move Org");
        hubId = UUID.randomUUID();
        owner =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        "work-wheels-employee");
        reporter =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        "work-wheels-employee");
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Fault Hub', 'Aveiro', 40.63, -8.65, 10, 0)")
                    .params(hubId, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            return null;
        });
    }

    private String bike() {
        String identifier = "WW-FM-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hubId);
        return identifier;
    }

    /** A booking three hours ahead; returns its id. */
    private String book() throws Exception {
        Instant start = Instant.now().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES);
        String body =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"hubId\":\"%s\",\"type\":\"ELECTRIC_BIKE\",\"start\":\"%s\",\"durationMinutes\":60}"
                                                        .formatted(hubId, start)))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String booking(String id) throws Exception {
        return mvc.perform(
                        get("/api/v1/bookings/" + id)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    /**
     * The booking's vehicle once it differs from {@code from}, waiting up to 10 s; else the last.
     */
    private String vehicleOnceMovedFrom(String id, String from) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        String identifier = JsonPath.read(booking(id), "$.vehicle.identifier");
        while (identifier.equals(from) && System.nanoTime() < deadline) {
            Thread.sleep(50);
            identifier = JsonPath.read(booking(id), "$.vehicle.identifier");
        }
        return identifier;
    }

    private void report(String identifier, String category, int expected) throws Exception {
        mvc.perform(
                        post("/api/v1/fault-reports")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reporter)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"vehicleIdentifier\":\"%s\",\"faultCategory\":\"%s\"}"
                                                .formatted(identifier, category)))
                .andExpect(status().is(expected));
    }

    @Test
    void ac2ABlockingFaultMovesTheFutureBookingToAnEquivalentVehicle() throws Exception {
        String first = bike();
        String second = bike();
        String id = book();
        String booked = JsonPath.read(booking(id), "$.vehicle.identifier");

        report(booked, "BRAKES", 201);

        String movedTo = vehicleOnceMovedFrom(id, booked);
        String after = booking(id);
        assertThat(movedTo)
                .as("moved to the other bike of the same hub and type")
                .isEqualTo(booked.equals(first) ? second : first);
        assertThat((String) JsonPath.read(after, "$.status")).isEqualTo("CONFIRMED");
        mvc.perform(
                        get("/api/v1/bookings/" + id)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    @Test
    void ac2ACosmeticFaultLeavesTheBookingOnItsVehicle() throws Exception {
        bike();
        bike();
        String id = book();
        String booked = JsonPath.read(booking(id), "$.vehicle.identifier");

        report(booked, "COSMETIC_BODY", 201);

        assertThat((String) JsonPath.read(booking(id), "$.vehicle.identifier")).isEqualTo(booked);
        mvc.perform(
                        get("/api/v1/bookings/" + id)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    @Test
    void ac4WithoutAnEquivalentVehicleTheBookingStaysAndItsOwnerIsToldInTheApp() throws Exception {
        String only = bike();
        String id = book();

        report(only, "BRAKES", 201);

        String after = booking(id);
        assertThat((String) JsonPath.read(after, "$.vehicle.identifier")).isEqualTo(only);
        assertThat((String) JsonPath.read(after, "$.status")).isEqualTo("CONFIRMED");
        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(
                        jsonPath("$.items[?(@.id == '" + id + "')].warnings[0]")
                                .value("VEHICLE_WITHDRAWN"));
    }

    @Test
    void ac2AReportOfTheSameUnresolvedFaultDoesNotMoveTheBookingAgain() throws Exception {
        bike();
        bike();
        bike();
        String id = book();
        String booked = JsonPath.read(booking(id), "$.vehicle.identifier");
        report(booked, "BRAKES", 201);
        String movedTo = vehicleOnceMovedFrom(id, booked);
        assertThat(movedTo).isNotEqualTo(booked);

        report(booked, "BRAKES", 200);

        assertThat((String) JsonPath.read(booking(id), "$.vehicle.identifier"))
                .as("the second report of the same fault changes nothing")
                .isEqualTo(movedTo);
    }
}
