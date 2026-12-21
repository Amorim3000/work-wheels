package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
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
 * WW-90 Q-06 (PO decision, 20 Dec 2026): the operator's fleet manager reads and sets each client's
 * contract availability target, 90 % by default; null means no target ("target unavailable"). Only
 * the fleet manager reaches the route.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class AvailabilityTargetIT {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private UseRulesProvisioning provisioning;
    private HubFixtures fx;
    private UUID org;
    private String manager;
    private String client;

    @BeforeEach
    void fixtures() {
        fx = new HubFixtures(jdbc, tx);
        org = fx.clientOrganization("Target");
        fx.system(() -> {
            provisioning.ensureDefaultRules(org);
            return null;
        });
        manager = "fleet-manager-" + UUID.randomUUID().toString().substring(0, 8);
        client = "client-manager-" + UUID.randomUUID().toString().substring(0, 8);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                manager,
                List.of(
                        new Membership(
                                manager,
                                Role.FLEET_MANAGER,
                                OPERATOR,
                                UUID.randomUUID(),
                                "Operator",
                                "Fleet")));
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                client,
                List.of(
                        new Membership(
                                client,
                                Role.CLIENT_MANAGER,
                                org,
                                UUID.randomUUID(),
                                "Target",
                                "Synthetic")));
    }

    @AfterEach
    void forget() {
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.remove(manager);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.remove(client);
    }

    private String token(String subject) {
        return TestTokens.token(
                subject,
                subject.equals(manager)
                        ? "work-wheels-fleet-manager"
                        : "work-wheels-client-manager");
    }

    private MockHttpServletResponse read(String subject, UUID organization) throws Exception {
        return mvc.perform(
                        get("/api/v1/organizations/{id}/availability-target", organization)
                                .header("Authorization", "Bearer " + token(subject)))
                .andReturn()
                .getResponse();
    }

    private MockHttpServletResponse change(String subject, UUID organization, String body)
            throws Exception {
        return mvc.perform(
                        put("/api/v1/organizations/{id}/availability-target", organization)
                                .header("Authorization", "Bearer " + token(subject))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andReturn()
                .getResponse();
    }

    private BigDecimal stored() {
        return fx.system(() ->
                jdbc.sql(
                                "SELECT availability_target_percent FROM use_rules WHERE organization_id=?")
                        .param(org)
                        .query((rs, n) -> java.util.Optional.ofNullable(rs.getBigDecimal(1)))
                        .single()
                        .orElse(null));
    }

    @Test
    void theFleetManagerSeesTheNinetyPercentDefaultAndChangesIt() throws Exception {
        MockHttpServletResponse initial = read(manager, org);
        assertThat(initial.getStatus()).as(initial.getContentAsString()).isEqualTo(200);
        assertThat(JsonPath.<Double>read(initial.getContentAsString(), "$.targetPercent"))
                .isEqualTo(90.0);

        MockHttpServletResponse changed = change(manager, org, "{\"targetPercent\":92.5}");
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        assertThat(JsonPath.<Double>read(changed.getContentAsString(), "$.targetPercent"))
                .isEqualTo(92.5);
        assertThat(stored()).isEqualByComparingTo("92.5");
    }

    @Test
    void nullRemovesTheTargetSoTheKpiShowsTargetUnavailable() throws Exception {
        MockHttpServletResponse changed = change(manager, org, "{\"targetPercent\":null}");
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(changed.getContentAsString(), "$.targetPercent")).isNull();
        assertThat(stored()).isNull();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"targetPercent\":-0.01}",
                "{\"targetPercent\":100.01}",
                "{\"targetPercent\":90.125}",
                "{\"targetPercent\":\"90\"}",
                "{}",
                ""
            })
    void anInvalidTargetIsAFieldErrorAndChangesNothing(String body) throws Exception {
        MockHttpServletResponse refused = change(manager, org, body);
        assertThat(refused.getStatus()).as(refused.getContentAsString()).isEqualTo(422);
        assertThat(JsonPath.<String>read(refused.getContentAsString(), "$.code"))
                .isEqualTo("VALIDATION_FAILED");
        assertThat(JsonPath.<List<String>>read(refused.getContentAsString(), "$.fields[*].field"))
                .containsExactly("targetPercent");
        assertThat(stored()).isEqualByComparingTo("90");
    }

    @Test
    void theBoundsZeroAndOneHundredAreAccepted() throws Exception {
        assertThat(change(manager, org, "{\"targetPercent\":0}").getStatus()).isEqualTo(200);
        assertThat(stored()).isEqualByComparingTo("0");
        assertThat(change(manager, org, "{\"targetPercent\":100}").getStatus()).isEqualTo(200);
        assertThat(stored()).isEqualByComparingTo("100");
    }

    @Test
    void anUnknownOrganizationIsNotFound() throws Exception {
        UUID ghost = UUID.randomUUID();
        assertThat(read(manager, ghost).getStatus()).isEqualTo(404);
        MockHttpServletResponse changed = change(manager, ghost, "{\"targetPercent\":95}");
        assertThat(changed.getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(changed.getContentAsString(), "$.code"))
                .isEqualTo("ORGANIZATION_NOT_FOUND");
    }

    @Test
    void theClientManagerCannotReadOrSetTheTargetOfTheirOwnContract() throws Exception {
        assertThat(read(client, org).getStatus()).isEqualTo(403);
        assertThat(change(client, org, "{\"targetPercent\":50}").getStatus()).isEqualTo(403);
        assertThat(stored()).isEqualByComparingTo("90");
    }
}
