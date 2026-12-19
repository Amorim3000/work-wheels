package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.iam.RouteRegistry.Access;
import pt.ua.workwheels.iam.RouteRegistry.Route;
import pt.ua.workwheels.organization.api.Role;

/**
 * WW-85 AC3 on the running server: every route of {@link RouteRegistry} × every role × cookie and
 * bearer, the anonymous caller, the CSRF token of every mutation and the ways a path can be
 * written.
 */
class AccessMatrixIT extends RunningServer {
    private static final String EMPTY = "{}";

    static Stream<Route> rows() {
        return RouteRegistry.withHead().stream();
    }

    static Stream<Route> protectedRows() {
        return rows().filter(r -> r.access() == Access.ROLES || r.access() == Access.NOBODY);
    }

    static Stream<Route> mutations() {
        return rows().filter(Route::mutating);
    }

    private static String body(Route route) {
        return route.mutating() ? EMPTY : null;
    }

    /** FR-016: the body of every refusal; a HEAD answer has none. */
    private static void assertProblem(
            HttpResponse<String> response, String method, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        if (method.equals("HEAD")) {
            return;
        }
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/problem+json");
        assertThat(JsonPath.<Integer>read(response.body(), "$.status")).isEqualTo(status);
        assertThat(JsonPath.<String>read(response.body(), "$.title")).isNotBlank();
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo(code);
        assertThat(response.body())
                .as("a refusal names no role, class or stack")
                .doesNotContain("ROLE_")
                .doesNotContain("java.")
                .doesNotContain("trace");
        for (Role role : Role.values()) {
            assertThat(response.body()).doesNotContain(role.name());
        }
    }

    /**
     * The request got past the security rules: the route itself answered, with exactly the status
     * (and problem code) its contract gives to this request. A redirect or a 5xx is neither.
     */
    private static void assertAdmitted(HttpResponse<String> response, Route route) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(route.status());
        assertThat(response.headers().firstValue("Location")).isEmpty();
        if (route.code() != null && !route.method().equals("HEAD")) {
            assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo(route.code());
        }
    }

    /** How many rows each business table holds: a refused call must not change them. */
    private Map<String, Long> rowCounts() {
        return db.system(() -> {
            Map<String, Long> counts = new HashMap<>();
            for (String table :
                    List.of(
                            "vehicle",
                            "hub",
                            "organization",
                            "department",
                            "membership",
                            "invitation",
                            "account")) {
                counts.put(
                        table,
                        jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single());
            }
            return counts;
        });
    }

    // ---- AC3a: no credential ----

    @ParameterizedTest
    @MethodSource("protectedRows")
    void withoutACredentialOrWithGarbageEveryProtectedRouteIs401(Route route) {
        HttpResponse<String> browser =
                anonymous().send(route.method(), route.path(), body(route), Map.of());
        HttpResponse<String> machine =
                anonymous()
                        .send(
                                route.method(),
                                route.path(),
                                body(route),
                                Map.of("Authorization", "Bearer garbage"));
        for (HttpResponse<String> response : List.of(browser, machine)) {
            assertProblem(response, route.method(), 401, "UNAUTHENTICATED");
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/v1/status",
                "/actuator/health",
                "/actuator/info",
                "/v3/api-docs",
                "/v3/api-docs/swagger-config",
                "/swagger-ui/index.html"
            })
    void publicRoutesAnswerWithoutACredentialAndShowNoBusinessData(String path) {
        HttpResponse<String> response = anonymous().get(path);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .doesNotContain(orgA.id().toString())
                .doesNotContain("Access A")
                .doesNotContain(people.get(Role.EMPLOYEE).subject());
    }

    // ---- AC3b: role × route × credential ----

    static Stream<Arguments> roleByRoute() {
        return protectedRows()
                .flatMap(route ->
                        Stream.of(Role.values())
                                .flatMap(role ->
                                        Stream.of(Mode.values())
                                                .map(mode -> Arguments.of(route, role, mode))));
    }

    @ParameterizedTest(name = "{0} as {1} with {2}")
    @MethodSource("roleByRoute")
    void eachRoleGetsExactlyTheRoutesOfItsRow(Route route, Role role, Mode mode) {
        Map<String, Long> before = rowCounts();

        HttpResponse<String> response =
                as(people.get(role), mode, route.method(), route.path(), body(route));

        if (route.roles().contains(role)) {
            assertAdmitted(response, route);
        } else {
            assertProblem(response, route.method(), 403, "ACCESS_DENIED");
            assertThat(rowCounts()).isEqualTo(before);
        }
        if (mode == Mode.BEARER) {
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void adminHoldsNoBusinessRouteBeyondProvisioning(Mode mode) {
        List<String> open =
                RouteRegistry.APPLICATION.stream()
                        .filter(r -> r.access() == Access.ROLES)
                        .filter(r ->
                                as(people.get(Role.ADMIN), mode, r.method(), r.path(), body(r))
                                                .statusCode()
                                        != 403)
                        .map(Route::toString)
                        .toList();

        // ADR 0014 and WW-86: the technical role provisions and administers accounts. The one
        // read beyond that is platform health: baseline FR-M3, WW-117 Jira AC4 and FR-009
        // (technical metrics for CLIENT_MANAGER, FLEET_MANAGER and ADMIN).
        assertThat(open)
                .containsExactlyInAnyOrder(
                        "GET /api/v1/me",
                        "POST /api/v1/invitations",
                        "GET /api/v1/organizations",
                        "GET /api/v1/admin/accounts",
                        "POST /api/v1/admin/accounts/{subject}/deactivation",
                        "PUT /api/v1/admin/accounts/{subject}/roles",
                        "GET /api/v1/reporting/technical-metrics");
    }

    @ParameterizedTest
    @CsvSource({
        "Cookie, roles=ROLE_ADMIN",
        "X-Roles, FLEET_MANAGER",
        "X-Forwarded-User, fleet",
        "X-Organization-Id, any"
    })
    void aRoleChosenByTheClientChangesNothing(String header, String value) {
        for (Mode mode : Mode.values()) {
            for (String path :
                    List.of("/api/v1/demo/fleet", "/api/v1/demo/fleet?role=FLEET_MANAGER")) {
                assertThat(
                                as(
                                                people.get(Role.EMPLOYEE),
                                                mode,
                                                "GET",
                                                path,
                                                null,
                                                Map.of(header, value))
                                        .statusCode())
                        .as("%s %s", mode, path)
                        .isEqualTo(403);
            }
        }
    }

    @Test
    void bothCredentialsOfOnePersonSeeTheSame() {
        Person manager = people.get(Role.CLIENT_MANAGER);
        UUID own = hubs.vehicle(orgA.id(), "AVAILABLE", true, null);
        hubs.vehicle(orgB.id(), "AVAILABLE", true, null);
        for (String path : List.of("/api/v1/vehicles", "/api/v1/departments", "/api/v1/hubs")) {
            assertThat(as(manager, Mode.COOKIE, "GET", path, null).body())
                    .isEqualTo(as(manager, Mode.BEARER, "GET", path, null).body());
        }
        assertThat(as(manager, Mode.BEARER, "GET", "/api/v1/vehicles", null).body())
                .contains(own.toString());
        for (String member : List.of("$.roles", "$.organization")) {
            assertThat(
                            JsonPath.<Object>read(
                                    as(manager, Mode.COOKIE, "GET", "/api/v1/me", null).body(),
                                    member))
                    .isEqualTo(
                            JsonPath.<Object>read(
                                    as(manager, Mode.BEARER, "GET", "/api/v1/me", null).body(),
                                    member));
        }
    }

    // ---- AC3a: default deny and path variants ----

    @ParameterizedTest
    @CsvSource({
        "GET, /api/v1/does-not-exist",
        "GET, /api/v1/registrations",
        "DELETE, /api/v1/vehicles/1",
        "PATCH, /api/v1/vehicles/1",
        "DELETE, /api/v1/organizations",
        "PUT, /api/v1/invitations",
        "GET, /v3/api-docs.yaml"
    })
    void anUnlistedRouteIs401ForNobodyAnd403ForEverybody(String method, String path) {
        assertProblem(
                anonymous().send(method, path, null, Map.of()), method, 401, "UNAUTHENTICATED");
        people.values()
                .forEach(person -> {
                    for (Mode mode : Mode.values()) {
                        assertProblem(
                                as(person, mode, method, path, null), method, 403, "ACCESS_DENIED");
                    }
                });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/v1/vehicles/",
                "/api/v1//vehicles",
                "/API/V1/VEHICLES",
                "/api/v1/vehicles.json",
                "/api/v1/vehicles;jsessionid=x",
                "/api/v1/vehicles/%2e%2e/me",
                "/api/v1/./vehicles",
                "/api/v1/status/../vehicles",
                "/api/v1/status/..;/vehicles",
                "/api/v1/%76ehicles",
                "/api/v1/vehicles%2f",
                "/actuator/health/../env",
                "/actuator/health/..;/metrics",
                "/api/v1/demo/fleet/",
                "/api/v1/demo//fleet"
            })
    void writingThePathDifferentlyOpensNothing(String path) {
        assertThat(anonymous().get(path).statusCode()).as("anonymous").isIn(400, 401);
        for (Mode mode : Mode.values()) {
            assertThat(as(people.get(Role.EMPLOYEE), mode, "GET", path, null).statusCode())
                    .as("employee, %s", mode)
                    // 401 with a valid token: the firewall refuses the path before the token is
                    // read. A 404 would mean that the request got past the rules.
                    .isIn(400, 401, 403);
        }
    }

    /**
     * The same rewrites on every protected route (property P6 of the test design). Only a refusal
     * before the controller counts: a 404 or 422 would mean that the request got past the rules.
     */
    @ParameterizedTest
    @MethodSource("protectedRows")
    void noRewriteOfAProtectedPathIsServedToAnAnonymousCaller(Route route) {
        String plain = route.path();
        int last = plain.lastIndexOf('/');
        for (String path :
                List.of(
                        plain + "/",
                        plain + ";x=y",
                        plain + ".json",
                        plain + "%2f",
                        plain.toUpperCase(),
                        plain.substring(0, last) + "/" + plain.substring(last),
                        plain.substring(0, last) + "/." + plain.substring(last),
                        plain + "/%2e%2e" + plain.substring(last),
                        "/api/v1/status/.." + plain.substring(last),
                        "/actuator/health/..;" + plain)) {
            assertThat(anonymous().send(route.method(), path, body(route), Map.of()).statusCode())
                    .as("%s %s", route.method(), path)
                    .isIn(400, 401);
        }
    }

    @Test
    void anotherOriginGetsNoCrossOriginAccess() {
        HttpResponse<String> preflight =
                anonymous()
                        .send(
                                "OPTIONS",
                                "/api/v1/vehicles",
                                null,
                                Map.of(
                                        "Origin", "https://evil.example",
                                        "Access-Control-Request-Method", "POST"));

        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
    }

    // ---- AC3c: CSRF ----

    private Person allowedOn(Route route) {
        return people.get(route.roles().stream().sorted().findFirst().orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("mutations")
    void everyCookieMutationNeedsTheTokenOfItsOwnSession(Route route) {
        Person person = allowedOn(route);
        String foreign =
                people.values().stream()
                        .filter(p -> !p.equals(person))
                        .findFirst()
                        .orElseThrow()
                        .csrf();
        Map<String, Long> before = rowCounts();
        for (Map<String, String> headers :
                List.of(
                        Map.<String, String>of(),
                        Map.of("X-XSRF-TOKEN", ""),
                        Map.of("X-XSRF-TOKEN", UUID.randomUUID().toString()),
                        Map.of("X-XSRF-TOKEN", foreign),
                        Map.of("X-CSRF-Token-Typo", person.csrf()))) {
            assertProblem(
                    person.browser().send(route.method(), route.path(), EMPTY, headers),
                    route.method(),
                    403,
                    "CSRF_TOKEN_REQUIRED");
        }
        assertProblem(
                person.browser()
                        .send(
                                route.method(),
                                route.path(),
                                "{\"_csrf\":\"" + person.csrf() + "\"}",
                                Map.of()),
                route.method(),
                403,
                "CSRF_TOKEN_REQUIRED");
        assertThat(rowCounts()).isEqualTo(before);
        // With the right token the same call is answered on its merits; so is a bearer call, which
        // needs none.
        for (Mode mode : Mode.values()) {
            assertAdmitted(as(person, mode, route.method(), route.path(), EMPTY), route);
        }
    }

    /** Regression reference F-02: with two reasons to refuse, the CSRF check answers first. */
    @Test
    void aWrongRoleWithoutATokenIsToldAboutTheToken() {
        assertProblem(
                people.get(Role.EMPLOYEE)
                        .browser()
                        .send("POST", "/api/v1/vehicles", EMPTY, Map.of()),
                "POST",
                403,
                "CSRF_TOKEN_REQUIRED");
    }

    @Test
    void theTokenIsRenewedAtSignInAndDiesAtSignOut() {
        var browser = anonymous();
        String beforeSignIn = browser.csrfToken();
        // The same browser signs in, so a token that survived the sign-in would be seen.
        Person first =
                signIn(browser, people.get(Role.FLEET_MANAGER).subject(), Role.FLEET_MANAGER);
        assertThat(first.csrf()).isNotEqualTo(beforeSignIn);
        assertProblem(
                first.browser()
                        .send(
                                "POST",
                                "/api/v1/vehicles",
                                EMPTY,
                                Map.of("X-XSRF-TOKEN", beforeSignIn)),
                "POST",
                403,
                "CSRF_TOKEN_REQUIRED");
        first.browser().send("POST", "/logout", null, Map.of("X-XSRF-TOKEN", first.csrf()));
        Person second = signIn(first.subject(), Role.FLEET_MANAGER);

        assertProblem(
                second.browser()
                        .send(
                                "POST",
                                "/api/v1/vehicles",
                                EMPTY,
                                Map.of("X-XSRF-TOKEN", first.csrf())),
                "POST",
                403,
                "CSRF_TOKEN_REQUIRED");
    }

    /** Regression reference F-14. */
    @Test
    void theTokenRouteServesBrowsersOnly() {
        HttpResponse<String> browser = anonymous().get("/api/v1/csrf");
        assertThat(browser.statusCode()).isEqualTo(200);
        assertThat(browser.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        assertProblem(
                as(people.get(Role.FLEET_MANAGER), Mode.BEARER, "GET", "/api/v1/csrf", null),
                "GET",
                403,
                "ACCESS_DENIED");
    }

    @Test
    void theOrderOfTheChecksIsFixed() {
        UUID ofA = hubs.vehicle(orgA.id(), "AVAILABLE", true, null);
        String real = "/api/v1/vehicles/" + ofA;
        String ghost = "/api/v1/vehicles/" + UUID.randomUUID();
        assertProblem(anonymous().get(ghost), "GET", 401, "UNAUTHENTICATED");
        Person employee = people.get(Role.EMPLOYEE);
        Person fleet = people.get(Role.FLEET_MANAGER);
        for (Mode mode : Mode.values()) {
            assertProblem(as(employee, mode, "GET", real, null), "GET", 403, "ACCESS_DENIED");
            assertProblem(as(employee, mode, "GET", ghost, null), "GET", 403, "ACCESS_DENIED");
            assertProblem(as(fleet, mode, "GET", ghost, null), "GET", 404, "VEHICLE_NOT_FOUND");
            assertProblem(
                    as(fleet, mode, "POST", "/api/v1/vehicles", "{not json"),
                    "POST",
                    400,
                    "MALFORMED_REQUEST");
        }
    }
}
