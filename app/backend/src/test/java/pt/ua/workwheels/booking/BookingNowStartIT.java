package pt.ua.workwheels.booking;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
 * "now" is resolved from the injected Clock, not from a literal in the request. A fixed clock makes
 * the exact start/end and the replay of a "now" request observable (RQ-08/XD-11).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    BookingNowStartIT.FixedClock.class
})
class BookingNowStartIT {
    private static final Instant NOW = Instant.parse("2026-12-14T09:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;

    private Org org;
    private UUID hubId;
    private String token;

    @BeforeEach
    void setUp() {
        OrganizationFixtures db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Now Org");
        hubId = UUID.randomUUID();
        String employee = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        token = TestTokens.token(employee, "work-wheels-employee");

        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Now Hub', 'Aveiro Campus', 40.6300, -8.6500, 10, 0)")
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
        UUID vehicleId =
                fleet.registerIfAbsent(
                                "WW-NOW-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                org.id(),
                                hubId)
                        .id();
        // A booking that starts immediately may only use a vehicle with a fresh, known battery
        // (WW-87): seed one reading at the fixed clock instant.
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked,"
                                    + " fault_codes, observed_at, received_at)"
                                    + " VALUES (?, 80, ?, false, '{}', ?, ?)")
                    .params(
                            vehicleId,
                            hubId.toString(),
                            java.sql.Timestamp.from(NOW),
                            java.sql.Timestamp.from(NOW))
                    .update();
            return null;
        });
    }

    private String bookingJson(String start, int duration) {
        return """
        {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":%d}
        """
                .formatted(hubId, start, duration);
    }

    @Test
    void startNowUsesTheClockInstantAndReplaysTheSameBooking() throws Exception {
        String body =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .header("Idempotency-Key", "now-1")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(bookingJson("now", 60)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("CONFIRMED"))
                        .andExpect(jsonPath("$.start").value(NOW.toString()))
                        .andExpect(jsonPath("$.end").value(NOW.plusSeconds(3600).toString()))
                        // WW-302: min(start + 15 min no-show, end), the end of the start window.
                        .andExpect(
                                jsonPath("$.noShowDeadline").value(NOW.plusSeconds(900).toString()))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(body, "$.id");

        // Retrying the same "now" request is the same booking, even though time moved on.
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", "now-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson("now", 60)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.start").value(NOW.toString()));

        mvc.perform(
                        get("/api/v1/bookings/" + id)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.start").value(NOW.toString()));
    }

    @Test
    void anExplicitStartBeforeTheClockIsRejected() throws Exception {
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(NOW.minusSeconds(60).toString(), 30)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("start"));

        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }
}
