package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
 * WW-30 AC7 and FR-014: the next free start in a booking refusal is the first one that both the
 * quota and a vehicle allow, and booking it succeeds. It uses only the booking route, so it can be
 * taken to the WW-30 branch together with the fix of the shared {@code AvailabilityService}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class NextFreeStartAfterRefusalIT {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired FleetApi fleet;
    private OrganizationFixtures db;
    private Org org;
    private UUID here;
    private UUID elsewhere;
    private String mine;
    private String colleague;
    private Instant day;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Next Start Org");
        UUID otherDepartment = db.department(org.id(), "Other");
        mine = token(org.defaultDepartment());
        colleague = token(otherDepartment);
        here = hub("Here");
        elsewhere = hub("Elsewhere");
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            jdbc.sql("UPDATE department SET quota = 9 WHERE id = ?")
                    .param(otherDepartment)
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at, updated_by) VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            return null;
        });
        day = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    }

    @Test
    void theQuotaIsFreeFirstAndTheVehicleAfterItsTurnaround() throws Exception {
        bike(here);
        assertThat(book(mine, here, 0, 60).getStatus()).isEqualTo(201);

        assertNextStart(book(mine, here, 30, 30), "QUOTA_EXCEEDED", 70);
    }

    @Test
    void theVehicleIsFreeFirstAndTheQuotaLater() throws Exception {
        bike(here);
        bike(elsewhere);
        assertThat(book(colleague, here, 0, 60).getStatus()).isEqualTo(201);
        assertThat(book(mine, elsewhere, 60, 60).getStatus()).isEqualTo(201);

        assertNextStart(book(mine, here, 0, 30), "OVERLAP", 120);
    }

    @Test
    void aBookingMadeAtAnotherHubCountsForTheVehicleThatIsNowHere() throws Exception {
        UUID bike = bike(elsewhere);
        assertThat(book(colleague, elsewhere, 0, 60).getStatus()).isEqualTo(201);
        db.system(() ->
                jdbc.sql("UPDATE vehicle SET current_hub_id = ? WHERE id = ?")
                        .params(here, bike)
                        .update());

        assertNextStart(book(mine, here, 0, 30), "OVERLAP", 70);
    }

    private void assertNextStart(MockHttpServletResponse refusal, String code, int minute)
            throws Exception {
        String body = refusal.getContentAsString();
        assertThat(refusal.getStatus()).as(body).isEqualTo(409);
        assertThat((String) JsonPath.read(body, "$.code")).isEqualTo(code);
        Map<String, Object> next = JsonPath.read(body, "$.alternatives.nextFreeStart");
        assertThat(next).as(body).isNotNull();
        assertThat(Instant.parse((String) next.get("start"))).isEqualTo(at(minute));
        assertThat(book(mine, here, minute, 30).getStatus())
                .as("the suggestion can be booked")
                .isEqualTo(201);
    }

    private Instant at(int minute) {
        return day.plus(minute, ChronoUnit.MINUTES);
    }

    private MockHttpServletResponse book(String token, UUID hub, int minute, int duration)
            throws Exception {
        return mvc.perform(
                        post("/api/v1/bookings")
                                .header("Authorization", "Bearer " + token)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":%d}
                                        """
                                                .formatted(hub, at(minute), duration)))
                .andReturn()
                .getResponse();
    }

    private String token(UUID department) {
        return TestTokens.token(
                db.member(org.id(), department, Role.EMPLOYEE), "work-wheels-employee");
    }

    private UUID hub(String name) {
        UUID id = UUID.randomUUID();
        db.system(() ->
                jdbc.sql(
                                "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, ?, 'Aveiro', 40.63, -8.65, 10, 0)")
                        .params(id, org.id(), name)
                        .update());
        return id;
    }

    private UUID bike(UUID hub) {
        return fleet.registerIfAbsent(
                        "WW-NFS-" + UUID.randomUUID().toString().substring(0, 8),
                        "ELECTRIC_BIKE",
                        Map.of("model", "X"),
                        org.id(),
                        hub)
                .id();
    }
}
