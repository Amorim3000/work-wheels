package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * FR-018: the availability search did not change the inventory. The file {@code
 * golden/inventory-20e7711.json} was written by this same class running on main 20e7711, before
 * WW-29, with {@code -Dgolden.record=<file>}; here the same rows and requests are compared with it.
 * It runs unchanged in both revisions.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class InventoryGoldenMasterIT {
    private static final String GOLDEN = "/golden/inventory-20e7711.json";

    /**
     * The only differences accepted, both fields of other stories: currentHubId (WW-105, 64aa447,
     * in main) and relocatingToHubId (WW-33, f07c546, pull request #117). Any other field fails.
     */
    private static final List<String> ADDED_BY_OTHER_STORIES =
            List.of("currentHubId", "relocatingToHubId");

    private static final UUID RIA = id(1);
    private static final UUID VALE_VERDE = id(2);
    // Rows of migration V4.
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID FLEET_OPERATIONS =
            UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
    private static final List<String> QUERIES =
            List.of(
                    "",
                    "?hub=" + id(9) + "&type=ELECTRIC_BIKE",
                    "?hubId=" + id(9) + "&type=CARGO_BIKE&start=now&durationMinutes=60",
                    "?hub=" + id(9) + "&type=ELECTRIC_BIKE&start=2026-12-15T14:00:00Z&duration=60",
                    "?durationMinutes=500&start=nonsense");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private static UUID id(int number) {
        return UUID.fromString("ad1e7711-0000-4000-8000-%012d".formatted(number));
    }

    private void store() {
        TenantContext.system(() ->
                tx.execute(status -> {
                    organization(RIA, "Golden Ria", id(11), "golden-ria");
                    organization(VALE_VERDE, "Golden Verde", id(12), "golden-verde");
                    member("golden-operator", Role.FLEET_MANAGER, OPERATOR, FLEET_OPERATIONS);
                    vehicle(21, "GOLD-EB-1", "ELECTRIC_BIKE", "AVAILABLE", true, RIA);
                    vehicle(22, "GOLD-EB-2", "ELECTRIC_BIKE", "AVAILABLE", false, RIA);
                    vehicle(23, "GOLD-EB-3", "ELECTRIC_BIKE", "MAINTENANCE", true, RIA);
                    vehicle(24, "GOLD-EB-4", "ELECTRIC_BIKE", "RETIRED", true, RIA);
                    vehicle(25, "GOLD-CB-1", "CARGO_BIKE", "IN_USE", true, RIA);
                    vehicle(26, "GOLD-NV-1", "ELECTRIC_BIKE", "AVAILABLE", true, VALE_VERDE);
                    vehicle(27, "GOLD-FREE", "ELECTRIC_BIKE", "AVAILABLE", true, null);
                    return jdbc.sql(
                                    "INSERT INTO vehicle_attribute (vehicle_id, attribute_name, attribute_value) VALUES (?, 'model', 'Urban E1')")
                            .param(id(21))
                            .update();
                }));
    }

    private void organization(UUID id, String name, UUID department, String manager) {
        jdbc.sql("INSERT INTO organization (id, name, kind) VALUES (?, ?, 'CLIENT')")
                .params(id, name)
                .update();
        jdbc.sql(
                        exists("department", "quota")
                                ? "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, 'General', true, 5)"
                                : "INSERT INTO department (id, organization_id, name, is_default) VALUES (?, ?, 'General', true)")
                .params(department, id)
                .update();
        member(manager, Role.CLIENT_MANAGER, id, department);
    }

    /** The two columns the baseline does not have, and which the inventory does not show. */
    private boolean exists(String table, String column) {
        return jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = ? AND column_name = ?)")
                .params(table, column)
                .query(Boolean.class)
                .single();
    }

    private void member(String subject, Role role, UUID organization, UUID department) {
        if (exists("account", "subject")) {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(subject).update();
        }
        jdbc.sql(
                        "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, ?, ?, ?)")
                .params(subject, role.name(), organization, department)
                .update();
    }

    private void vehicle(
            int number, String identifier, String type, String state, boolean active, UUID owner) {
        jdbc.sql(
                        "INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active) VALUES (?, ?, ?, ?, ?, 0, ?)")
                .params(id(number), identifier, type, state, owner, active)
                .update();
    }

    private Map<String, Object> call(String caller, String token, String path) throws Exception {
        var request = MockMvcRequestBuilders.get("/api/v1/vehicles" + path);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        Object body = JsonPath.read(response.getContentAsString(), "$");
        if (body instanceof List<?> all) {
            // The operator also sees vehicles other tests left in the shared database.
            body =
                    all.stream()
                            .filter(v ->
                                    ((Map<?, ?>) v).get("identifier").toString().startsWith("GOLD"))
                            .toList();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("caller", caller);
        result.put("path", path);
        result.put("status", response.getStatus());
        result.put("contentType", response.getContentType());
        result.put("body", body);
        return result;
    }

    private List<Map<String, Object>> answers() throws Exception {
        String operator = TestTokens.token("golden-operator", "work-wheels-fleet-manager");
        String ria = TestTokens.token("golden-ria", "work-wheels-client-manager");
        String verde = TestTokens.token("golden-verde", "work-wheels-client-manager");
        List<Map<String, Object>> answers = new ArrayList<>();
        for (String query : QUERIES) {
            answers.add(call("operator", operator, query));
            answers.add(call("ria", ria, query));
        }
        answers.add(call("verde", verde, ""));
        answers.add(call("employee", TestTokens.employee(), ""));
        answers.add(call("nobody", null, ""));
        answers.add(call("operator", operator, "/" + id(21)));
        answers.add(call("operator", operator, "/" + id(22)));
        answers.add(call("ria", ria, "/" + id(24)));
        answers.add(call("verde", verde, "/" + id(21)));
        answers.add(call("nobody", null, "/" + id(21)));
        return answers;
    }

    @Test
    @SuppressWarnings("unchecked")
    void theInventoryAnswersAsItDidBeforeTheSearchExisted() throws Exception {
        store();
        List<Map<String, Object>> answers = answers();
        String record = System.getProperty("golden.record");
        if (record != null) {
            Files.writeString(
                    Path.of(record),
                    JsonPath.parse(answers).jsonString().replace("{\"caller\"", "\n{\"caller\"")
                            + "\n");
            return;
        }
        List<Map<String, Object>> golden;
        try (var in = getClass().getResourceAsStream(GOLDEN)) {
            golden = JsonPath.parse(in).read("$");
        }
        assertThat(answers).hasSameSizeAs(golden);
        for (int i = 0; i < golden.size(); i++) {
            Map<String, Object> now = answers.get(i);
            Object body = now.get("body");
            for (Object vehicle : body instanceof List<?> all ? all : List.of(body)) {
                ((Map<String, Object>) vehicle).keySet().removeAll(ADDED_BY_OTHER_STORIES);
            }
            assertThat(now)
                    .as("%s %s", now.get("caller"), now.get("path"))
                    .isEqualTo(golden.get(i));
        }
    }
}
