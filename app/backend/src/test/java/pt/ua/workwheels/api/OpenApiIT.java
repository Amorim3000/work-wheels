package pt.ua.workwheels.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * The generated OpenAPI contract (ADR 0016): public, read-only, and describing the RFC 9457 error
 * body.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class OpenApiIT {
    @Autowired private MockMvc mvc;

    private String apiDocs() throws Exception {
        return mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    @Test
    void listsTheVehicleEndpointsWithoutAToken() throws Exception {
        String docs = apiDocs();

        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/vehicles'].get")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/vehicles'].post")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/vehicles/{id}'].put"))
                .isNotNull();
    }

    @Test
    void describesProblemJsonErrorsWithTheStableCode() throws Exception {
        String docs = apiDocs();

        assertThat(
                        (Object)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/vehicles'].post.responses['422'].content['application/problem+json'].schema"))
                .isNotNull();
        assertThat(
                        (Object)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/vehicles'].post.responses['401'].content['application/problem+json']"))
                .isNotNull();
        assertThat(
                        (Object)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/vehicles'].post.responses['403'].content['application/problem+json']"))
                .isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.components.schemas.Problem.properties.code"))
                .isNotNull();
    }

    @Test
    void swaggerUiIsReachableWithoutAToken() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void documentationDoesNotOpenOtherRoutesOrWriteMethods() throws Exception {
        mvc.perform(get("/api/v1/vehicles")).andExpect(status().isUnauthorized());
        mvc.perform(post("/v3/api-docs")).andExpect(status().isUnauthorized());
    }

    @Test
    void publicDocumentationNeverGrantsProtectedAccess() throws Exception {
        // Anonymous: denied. Wrong role: denied. The public documentation changes neither rule.
        mvc.perform(get("/api/v1/vehicles")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/vehicles").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        put("/api/v1/vehicles/00000000-0000-0000-0000-000000000001")
                                .contentType("application/json")
                                .content("{}"))
                .andExpect(status().isUnauthorized());
        for (String token :
                java.util.List.of(
                        TestTokens.employee(), TestTokens.technician(), TestTokens.admin())) {
            mvc.perform(get("/api/v1/vehicles").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
    }

    @Test
    void documentHoldsNoSecretsNoRealRecordsAndNoInternalHelpers() throws Exception {
        String docs = apiDocs();

        assertThat(docs)
                .doesNotContainIgnoringCase("secret")
                .doesNotContainIgnoringCase("password")
                .doesNotContain("eyJ");
        assertThat(docs).doesNotContainPattern("[A-Za-z0-9._-]+@[A-Za-z0-9-]+\\.[a-z]{2,}");
        assertThat((java.util.Map<String, Object>) JsonPath.read(docs, "$.paths"))
                .doesNotContainKeys("/api/v1/csrf", "/api/v1/demo/fleet", "/api/v1/demo/client");
    }

    @Test
    void listsTheAvailabilitySearchWithItsRequiredParametersAndRefusalCodes() throws Exception {
        String docs = apiDocs();
        String path = "$.paths['/api/v1/availability'].get";

        assertThat((Object) JsonPath.read(docs, path)).isNotNull();
        java.util.List<String> names = JsonPath.read(docs, path + ".parameters[*].name");
        assertThat(names).containsExactlyInAnyOrder("hubId", "type", "start", "durationMinutes");
        java.util.List<Boolean> required = JsonPath.read(docs, path + ".parameters[*].required");
        assertThat(required).containsOnly(true);
        for (String status : java.util.List.of("401", "403", "404", "422")) {
            assertThat((Object) JsonPath.read(docs, path + ".responses['" + status + "']"))
                    .as("response " + status)
                    .isNotNull();
        }
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/availability/options'].get"))
                .isNotNull();
        // FR-018: the inventory route keeps its documented GET.
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/vehicles'].get")).isNotNull();
    }

    @Test
    void listsTheDepartmentAndMembershipRoutesWithTheirRefusalCodes()
            throws Exception { // WW-22 contracts/departments-api.md.
        String docs = apiDocs();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/departments'].get")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/departments'].post")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/memberships'].get")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/memberships/{subject}'].get"))
                .isNotNull();
        String place = "$.paths['/api/v1/memberships/{subject}'].put.responses";
        assertThat((String) JsonPath.read(docs, place + "['404'].description"))
                .contains("MEMBER_NOT_FOUND", "DEPARTMENT_NOT_FOUND");
        assertThat((String) JsonPath.read(docs, place + "['403'].description"))
                .contains("ACCESS_DENIED", "TARGET_NOT_ALLOWED");
        assertThat((String) JsonPath.read(docs, place + "['409'].description"))
                .contains("LAST_CLIENT_MANAGER", "LAST_ROLE", "ACCOUNT_DEACTIVATED", "ACTIVE_TRIP");
        assertThat(
                        (String)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/departments'].post.responses['409'].description"))
                .contains("DEPARTMENT_EXISTS");
        assertThat(
                        (Object)
                                JsonPath.read(
                                        docs,
                                        place + "['422'].content['application/problem+json']"))
                .isNotNull();
    }

    @Test
    void listsTheHubRoutesWithTheirRefusalCodes() throws Exception {
        String docs = apiDocs();

        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/hubs'].get")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/hubs'].post")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/hubs/{id}'].get")).isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/hubs/{id}/capacity'].put"))
                .isNotNull();
        assertThat((Object) JsonPath.read(docs, "$.paths['/api/v1/vehicles/{id}/current-hub'].put"))
                .isNotNull();
        String register = "$.paths['/api/v1/hubs'].post.responses";
        assertThat(
                        (Object)
                                JsonPath.read(
                                        docs,
                                        register + "['422'].content['application/problem+json']"))
                .isNotNull();
        assertThat((String) JsonPath.read(docs, register + "['409'].description"))
                .contains("HUB_NAME_TAKEN", "HUB_CAPACITY_BELOW_FLEET");
        assertThat(
                        (String)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/hubs/{id}/capacity'].put.responses['409'].description"))
                .contains(
                        "HUB_VERSION_CONFLICT",
                        "HUB_CAPACITY_BELOW_OCCUPANCY",
                        "HUB_CAPACITY_BELOW_RULE");
        assertThat(
                        (String)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/vehicles/{id}/current-hub'].put.responses['409'].description"))
                .contains("HUB_FULL", "VEHICLE_NOT_PLACEABLE");
        assertThat(
                        (String)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/hubs/{id}'].get.responses['404'].description"))
                .contains("HUB_NOT_FOUND");
    }

    @Test
    void listsTheRulesOfUseRoutesWithTheirRefusalCodes() throws Exception {
        String docs = apiDocs();
        String rules = "$.paths['/api/v1/organizations/{organizationId}/rules']";
        String quota = "$.paths['/api/v1/departments/{departmentId}/quota']";
        String types = "$.paths['/api/v1/departments/{departmentId}/vehicle-types']";
        for (String operation :
                java.util.List.of(
                        "$.paths['/api/v1/rules-of-use'].get",
                        rules + ".get",
                        rules + ".put",
                        quota + ".get",
                        quota + ".put",
                        types + ".get",
                        types + ".put",
                        "$.paths['/api/v1/hubs/{hubId}/rule-capacity'].put")) {
            assertThat((Object) JsonPath.read(docs, operation)).as(operation).isNotNull();
        }
        assertThat((String) JsonPath.read(docs, quota + ".put.responses['409'].description"))
                .contains("QUOTA_ABOVE_ALLOCATION")
                .doesNotContain("USE_RULES_VERSION_CONFLICT");
        assertThat((String) JsonPath.read(docs, rules + ".put.responses['409'].description"))
                .contains("USE_RULES_VERSION_CONFLICT")
                .doesNotContain("QUOTA_ABOVE_ALLOCATION");
        assertThat((String) JsonPath.read(docs, quota + ".get.responses['404'].description"))
                .contains("DEPARTMENT_NOT_FOUND");
        assertThat((String) JsonPath.read(docs, rules + ".get.responses['404'].description"))
                .contains("ORGANIZATION_NOT_FOUND");
        assertThat(
                        (Object)
                                JsonPath.read(
                                        docs,
                                        types
                                                + ".put.responses['422'].content['application/problem+json']"))
                .isNotNull();
        assertThat(
                        (String)
                                JsonPath.read(
                                        docs,
                                        "$.paths['/api/v1/hubs/{hubId}/rule-capacity'].put.responses['409'].description"))
                .contains("RULE_CAPACITY_ABOVE_PHYSICAL", "HUB_CAPACITY_BELOW_FLEET");
    }

    @Test
    void describesTheVehicleAllocationAndItsRefusals() throws Exception {
        String route = "$.paths['/api/v1/organizations/{id}/vehicle-allocations'].post";
        String docs = apiDocs();

        assertThat((String) JsonPath.read(docs, route + ".responses['404'].description"))
                .contains("ORGANIZATION_NOT_FOUND");
        assertThat((String) JsonPath.read(docs, route + ".responses['409'].description"))
                .contains(
                        "INSUFFICIENT_VEHICLES", "HUB_CAPACITY_BELOW_FLEET", "ALLOCATION_CHANGED");
        assertThat(
                        (String)
                                JsonPath.read(
                                        docs,
                                        route
                                                + ".requestBody.content['application/json'].schema.properties.vehicleCount.type"))
                .isEqualTo("integer");
    }
}
