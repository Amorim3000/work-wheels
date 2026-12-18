package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.BrowserLogin;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * The web application signs in with a browser session, whose principal is an OidcUser and not the
 * Jwt of a Bearer caller. The bookings must work for both.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class BrowserSessionBookingIT {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired FleetApi fleet;

    private MockHttpSession session;
    private UUID hub;

    @BeforeEach
    void setUp() {
        var db = new OrganizationFixtures(jdbc, tx);
        Org org = db.client("Browser session");
        String subject = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        session = BrowserLogin.employee(subject);
        hub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, 'Hub', 'Aveiro', 40.63, -8.65, 10, 0)")
                    .params(hub, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at, updated_by) VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
        });
        fleet.registerIfAbsent(
                "BS-" + UUID.randomUUID(),
                "ELECTRIC_BIKE",
                Map.of("model", "Synthetic"),
                org.id(),
                hub);
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.session(session)).andReturn().getResponse();
    }

    @Test
    void anEmployeeBooksAndSeesTheBookingInTheBrowser() throws Exception {
        String csrf =
                JsonPath.read(
                        perform(MockMvcRequestBuilders.get("/api/v1/csrf")).getContentAsString(),
                        "$.token");
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);

        var created =
                perform(
                        MockMvcRequestBuilders.post("/api/v1/bookings")
                                .header("X-XSRF-TOKEN", csrf)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":30}
                                        """
                                                .formatted(hub, start)));
        assertThat(created.getStatus()).isEqualTo(201);
        String id = JsonPath.read(created.getContentAsString(), "$.id");

        var list = perform(MockMvcRequestBuilders.get("/api/v1/bookings"));
        assertThat(list.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(list.getContentAsString(), "$.items[0].id"))
                .isEqualTo(id);
        assertThat(perform(MockMvcRequestBuilders.get("/api/v1/bookings/" + id)).getStatus())
                .isEqualTo(200);
    }
}
