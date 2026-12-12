package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-23 HTTP edge cases through the real filter chain and database: request bodies the JSON parser
 * accepts as numbers or strings but that are not valid values must be 422 field errors, never a
 * 500, and never echo unbounded input back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class RulesApiIT {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private UseRulesProvisioning provisioning;
    private HubFixtures fx;
    private UUID org;
    private UUID department;
    private UUID hub;
    private String subject;
    private String token;

    @BeforeEach
    void fixtures() {
        fx = new HubFixtures(jdbc, tx);
        org = fx.clientOrganization("RulesApi");
        department = UUID.randomUUID();
        fx.system(() -> {
            provisioning.ensureDefaultRules(org);
            return jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, 'Administration', false, 0)")
                    .params(department, org)
                    .update();
        });
        hub = fx.hub(org, "North", 10);
        subject = "client-manager-" + UUID.randomUUID().toString().substring(0, 8);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                subject,
                List.of(
                        new Membership(
                                subject,
                                Role.CLIENT_MANAGER,
                                org,
                                UUID.randomUUID(),
                                "RulesApi",
                                "Synthetic")));
        token = TestTokens.token(subject, "work-wheels-client-manager");
    }

    @AfterEach
    void forget() {
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.remove(subject);
    }

    private MockHttpServletResponse send(String path, String body) throws Exception {
        return mvc.perform(
                        put(path)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andReturn()
                .getResponse();
    }

    private void assertFieldError(MockHttpServletResponse r, String field) throws Exception {
        String body = r.getContentAsString();
        assertThat(r.getStatus()).as(body).isEqualTo(422);
        assertThat((String) JsonPath.read(body, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((List<String>) JsonPath.read(body, "$.fields[*].field")).contains(field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e400", "-1e400"})
    void aNumberOutsideTheDoubleRangeIsAFieldErrorOnEveryNumericField(String huge)
            throws Exception {
        assertFieldError(
                send("/api/v1/departments/" + department + "/quota", "{\"quota\": " + huge + "}"),
                "quota");
        assertFieldError(
                send(
                        "/api/v1/organizations/" + org + "/rules",
                        "{\"maxDurationMinutes\": "
                                + huge
                                + ", \"minBatteryPercent\": 20, \"turnaroundMinutes\": 10,"
                                + " \"noShowMinutes\": 15, \"version\": 0}"),
                "maxDurationMinutes");
        assertFieldError(
                send(
                        "/api/v1/organizations/" + org + "/rules",
                        "{\"maxDurationMinutes\": 120, \"minBatteryPercent\": 20,"
                                + " \"turnaroundMinutes\": 10, \"noShowMinutes\": 15, \"version\": "
                                + huge
                                + "}"),
                "version");
        assertFieldError(
                send("/api/v1/hubs/" + hub + "/rule-capacity", "{\"ruleCapacity\": " + huge + "}"),
                "ruleCapacity");
        assertThat(fx.rule(hub)).isNull();
    }

    @Test
    void anOverlongUnknownTypeIsRefusedWithoutEchoingIt() throws Exception {
        String longType = "X".repeat(10_000);
        MockHttpServletResponse r =
                send(
                        "/api/v1/departments/" + department + "/vehicle-types",
                        "{\"restricted\": [\"" + longType + "\"]}");
        assertFieldError(r, "restricted");
        assertThat(r.getContentAsString()).doesNotContain(longType).hasSizeLessThan(2_000);
    }
}
