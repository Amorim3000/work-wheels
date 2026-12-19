package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;

/**
 * WW-28 T009 and T010: what a telemetry reading does to the booking side, end to end through the
 * real ingestion. AC1: below the organization's minimum battery the vehicle stays AVAILABLE but is
 * not offered for a start now (search and booking agree). AC2/AC3: a blocking telemetry fault moves
 * a future booking to an equivalent vehicle, and a repeated or newer reading of the same fault does
 * not move it again. The periodic sweep is pushed out of reach, so a move comes from the fault.
 */
@SpringBootTest(properties = "work-wheels.booking.reassignment-sweep-ms=86400000")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TelemetryBookingIT {
    // Ingestion exists only while a telemetry source is enabled; the readings below go straight to
    // it (the MQTT path itself is covered by TelemetryFaultTicketIT).
    private static final MosquittoBroker BROKER = new MosquittoBroker().start();

    @DynamicPropertySource
    static void mqtt(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.telemetry.mqtt.enabled", () -> "true");
        registry.add("work-wheels.telemetry.mqtt.broker-uri", BROKER::uri);
    }

    @AfterAll
    static void stopBroker() {
        BROKER.stop();
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;
    @Autowired private TelemetryIngestion ingestion;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    private String employee;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Telemetry Booking Org");
        hubId = UUID.randomUUID();
        employee =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        "work-wheels-employee");
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Telemetry Hub', 'Aveiro', 40.63, -8.65, 10, 0)")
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
        String identifier = "WW-TB-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hubId);
        return identifier;
    }

    private void reading(String identifier, Instant at, int battery, String... faults) {
        ingestion.ingest(
                new VehicleObservation(
                        identifier, at, battery, hubId.toString(), true, List.of(faults)));
    }

    private String state(String identifier) {
        return db.system(() ->
                jdbc.sql("SELECT state FROM vehicle WHERE identifier = ?")
                        .param(identifier)
                        .query(String.class)
                        .single());
    }

    private List<String> offeredNow() throws Exception {
        String body =
                mvc.perform(
                                get("/api/v1/availability?hubId="
                                                + hubId
                                                + "&type=ELECTRIC_BIKE&start=now&durationMinutes=30")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employee))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JsonPath.read(body, "$.vehicles[*].identifier");
    }

    private String book(String start) throws Exception {
        String body =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employee)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"hubId\":\"%s\",\"type\":\"ELECTRIC_BIKE\",\"start\":\"%s\",\"durationMinutes\":30}"
                                                        .formatted(hubId, start)))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return body;
    }

    private String bookedVehicle(String bookingId) throws Exception {
        String body =
                mvc.perform(
                                get("/api/v1/bookings/" + bookingId)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employee))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JsonPath.read(body, "$.vehicle.identifier");
    }

    /**
     * The booking's vehicle once it differs from {@code from}, waiting up to 10 s; else the last.
     */
    private String vehicleOnceMovedFrom(String bookingId, String from) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String identifier = bookedVehicle(bookingId);
        while (identifier.equals(from) && System.nanoTime() < deadline) {
            Thread.sleep(50);
            identifier = bookedVehicle(bookingId);
        }
        return identifier;
    }

    @Test
    void ac1BelowTheOrganizationMinimumTheVehicleStaysAvailableAndIsNotOfferedForNow()
            throws Exception {
        String low = bike();
        String atMinimum = bike();
        Instant now = Instant.now();
        reading(low, now, 19);
        reading(atMinimum, now, 20);

        assertThat(state(low)).as("a low battery is not a fault").isEqualTo("AVAILABLE");
        assertThat(offeredNow()).contains(atMinimum).doesNotContain(low);
        assertThat((String) JsonPath.read(book("now"), "$.vehicle.identifier"))
                .as("booking agrees with the search")
                .isEqualTo(atMinimum);
    }

    @Test
    void ac1TheLimitIsTheOrganizationsOwnMinimum() throws Exception {
        String vehicle = bike();
        reading(vehicle, Instant.now(), 15);
        assertThat(offeredNow()).doesNotContain(vehicle);

        db.system(() ->
                jdbc.sql("UPDATE use_rules SET min_battery_percent = 15 WHERE organization_id = ?")
                        .param(org.id())
                        .update());

        assertThat(offeredNow()).contains(vehicle);
    }

    @Test
    void ac2ABlockingTelemetryFaultMovesAFutureBookingToAnEquivalentVehicle() throws Exception {
        String first = bike();
        String second = bike();
        String start =
                Instant.now().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES).toString();
        String booking = JsonPath.read(book(start), "$.id");
        String booked = bookedVehicle(booking);

        reading(booked, Instant.now(), 70, "E10");

        assertThat(state(booked)).isEqualTo("MAINTENANCE");
        assertThat(vehicleOnceMovedFrom(booking, booked))
                .as("moved to the other bike of the same hub and type")
                .isEqualTo(booked.equals(first) ? second : first);
    }

    @Test
    void ac3ARepeatedOrNewerReadingOfTheSameFaultDoesNotMoveTheBookingAgain() throws Exception {
        bike();
        bike();
        bike();
        String start =
                Instant.now().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES).toString();
        String booking = JsonPath.read(book(start), "$.id");
        String booked = bookedVehicle(booking);
        Instant at = Instant.now();
        reading(booked, at, 70, "E10");
        String movedTo = vehicleOnceMovedFrom(booking, booked);
        assertThat(movedTo).isNotEqualTo(booked);

        reading(booked, at, 70, "E10"); // the same reading again (a QoS 1 redelivery)
        reading(booked, at.plusSeconds(1), 69, "E10"); // a newer reading of the same fault
        Thread.sleep(500); // a wrongful second move would run on the background thread by now

        assertThat(bookedVehicle(booking)).isEqualTo(movedTo);
    }
}
