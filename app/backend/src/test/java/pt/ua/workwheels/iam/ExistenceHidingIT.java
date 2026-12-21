package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import pt.ua.workwheels.iam.RouteRegistry.Route;
import pt.ua.workwheels.organization.api.Role;

/**
 * WW-85 AC4 on the running server: for a person of organization A, a resource of organization B and
 * one that exists nowhere get the same answer, on every route of {@link RouteRegistry} that takes
 * an id. The pairs are compared as a whole (status, type, body), so the test needs no opinion on
 * the status itself except where a decision fixes it.
 */
class ExistenceHidingIT extends RunningServer {
    private UUID vehicleA;
    private UUID vehicleB;
    private UUID hubB;
    private String memberB;
    private UUID ticketB;
    private UUID bookingB;
    private UUID tripB;
    private UUID alertB;

    @BeforeAll
    void resourcesOfBothOrganizations() {
        vehicleA = hubs.vehicle(orgA.id(), "AVAILABLE", true, null);
        vehicleB = hubs.vehicle(orgB.id(), "AVAILABLE", true, null);
        hubB = hubs.hub(orgB.id(), "Hidden hub", 5);
        db.system(() ->
                jdbc.sql(
                                "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at)"
                                        + " VALUES (?, 240, 20, 10, 15, 0, now()), (?, 240, 20, 10, 15, 0, now())")
                        .params(orgA.id(), orgB.id())
                        .update());
        memberB = db.member(orgB.id(), orgB.defaultDepartment(), Role.EMPLOYEE);
        ticketB = UUID.randomUUID();
        bookingB = UUID.randomUUID();
        tripB = UUID.randomUUID();
        alertB = UUID.randomUUID();
        Instant start = Instant.now().plus(Duration.ofDays(1));
        Instant end = start.plus(Duration.ofMinutes(30));
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO maintenance_ticket (id, vehicle_id, kind, priority, blocking, fault_category, description, status, created_by, created_at, deadline)"
                                    + " VALUES (?, ?, 'REPAIR', 'P3', false, 'BRAKES', 'Hidden hub ticket', 'OPEN', 'test', now(), now() + interval '1 day')")
                    .params(ticketB, vehicleB)
                    .update();
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version)"
                                    + " VALUES (?, ?, ?, ?, ?, NULL, ?, 'ELECTRIC_BIKE', 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 240, 20, 15, 0, 'EUR', NULL, NULL, now(), NULL, 0)")
                    .params(
                            bookingB,
                            orgB.id(),
                            orgB.defaultDepartment(),
                            memberB,
                            hubB,
                            vehicleB,
                            Timestamp.from(start),
                            Timestamp.from(end),
                            Timestamp.from(end),
                            Timestamp.from(end.plus(Duration.ofMinutes(10))),
                            Timestamp.from(start.plus(Duration.ofMinutes(15))))
                    .update();
            // WW-28 AC6: an alert about B's vehicle (operator-only route)
            jdbc.sql(
                            "INSERT INTO telemetry_alert (id, vehicle_id, kind, observed_at, detail, raised_at)"
                                    + " VALUES (?, ?, 'BATTERY_DROP', now(), 'Hidden alert', now())")
                    .params(alertB, vehicleB)
                    .update();
            // WW-87/WW-88: a trip of B, for the routes that take a trip id
            return jdbc.sql(
                            "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id, status, start_requested_at, actual_start, planned_end, start_hub_id, version)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'IN_PROGRESS', now(), now(), now() + interval '30 minutes', ?, 0)")
                    .params(
                            tripB,
                            orgB.id(),
                            bookingB,
                            memberB,
                            orgB.defaultDepartment(),
                            vehicleB,
                            hubB)
                    .update();
        });
    }

    /** The id of a resource of B that this route would address. */
    private String foreignIdFor(Route route) {
        if (route.pattern().startsWith("/api/v1/vehicles/")) {
            return vehicleB.toString();
        }
        if (route.pattern().startsWith("/api/v1/hubs/")) {
            return hubB.toString();
        }
        if (route.pattern().startsWith("/api/v1/organizations/")) {
            return orgB.id().toString();
        }
        if (route.pattern().startsWith("/api/v1/departments/")) {
            return orgB.defaultDepartment().toString();
        }
        if (route.pattern().startsWith("/api/v1/tickets/")
                || route.pattern().startsWith("/api/v1/technician/tickets/")
                || route.pattern().startsWith("/api/v1/relocations/")) {
            return ticketB.toString();
        }
        if (route.pattern().startsWith("/api/v1/bookings/")) {
            return bookingB.toString();
        }
        if (route.pattern().startsWith("/api/v1/trips/")) {
            return tripB.toString();
        }
        if (route.pattern().startsWith("/api/v1/telemetry-alerts/")) {
            return alertB.toString();
        }
        if (route.pattern().contains("{subject}")) {
            return memberB;
        }
        throw new IllegalStateException("No foreign resource for " + route + ": add one");
    }

    static Stream<Arguments> idRoutes() {
        return RouteRegistry.withHead().stream()
                .filter(r -> r.pattern().startsWith("/api/v1/") && r.pattern().contains("{"))
                .flatMap(route ->
                        Stream.of(Role.CLIENT_MANAGER, Role.EMPLOYEE)
                                .flatMap(role ->
                                        Stream.of(Mode.values())
                                                .map(mode -> Arguments.of(route, role, mode))));
    }

    /**
     * Bodies the routes accept, so that the answer is about the resource and not about the form.
     */
    private static final Map<String, String> VALID_BODIES =
            Map.of(
                    "PATCH /api/v1/bookings/{id}", "{\"durationMinutes\":45}",
                    "PUT /api/v1/hubs/{hubId}/rule-capacity", "{\"ruleCapacity\":3}",
                    "POST /api/v1/trips/{tripId}/recovery", "{\"faultConfirmed\":false}",
                    "PUT /api/v1/departments/{departmentId}/quota", "{\"quota\":1}",
                    "PUT /api/v1/departments/{departmentId}/vehicle-types", "{\"restricted\":[]}",
                    "PUT /api/v1/organizations/{organizationId}/rules",
                            "{\"maxDurationMinutes\":60,\"minBatteryPercent\":20,\"turnaroundMinutes\":0,\"noShowMinutes\":15,\"version\":0}");

    @ParameterizedTest(name = "{0} as {1} with {2}")
    @MethodSource("idRoutes")
    void aForeignResourceAnswersLikeOneThatDoesNotExist(Route route, Role role, Mode mode) {
        Person person = people.get(role);
        String foreign = foreignIdFor(route);
        String ghost = UUID.randomUUID().toString();
        List<String> bodies =
                route.mutating()
                        ? List.of("{}", validBody(route))
                        : java.util.Collections.singletonList(null);
        for (String body : bodies) {
            HttpResponse<String> existing =
                    as(person, mode, route.method(), route.path(foreign), body);
            HttpResponse<String> unknown =
                    as(person, mode, route.method(), route.path(ghost), body);

            if (!"{}".equals(body)) {
                assertThat(existing.statusCode()).as(existing.body()).isIn(403, 404);
            } else {
                // An incomplete form may be refused before the resource is looked at: 422 for both.
                assertThat(existing.statusCode()).as(existing.body()).isIn(400, 403, 404, 422);
            }
            assertThat(shape(existing, foreign)).isEqualTo(shape(unknown, ghost));
            assertThat(existing.body())
                    .doesNotContain("Access B")
                    .doesNotContain("Hidden hub")
                    .doesNotContain(
                            orgB.id().toString().equals(foreign) ? "Access" : orgB.id().toString());
        }
    }

    private String validBody(Route route) {
        return route.pattern().equals("/api/v1/memberships/{subject}")
                ? "{\"departmentId\":\"" + orgA.defaultDepartment() + "\",\"roles\":[\"EMPLOYEE\"]}"
                : VALID_BODIES.getOrDefault(route.toString(), "{}");
    }

    private static String shape(HttpResponse<String> response, String id) {
        return response.statusCode()
                + " "
                + response.headers().firstValue("Content-Type").orElse("-")
                + " "
                + response.body().replace(id, "<id>");
    }

    // ---- invitations: the documented exception, 403 for both (W85-Q11) ----

    @ParameterizedTest
    @EnumSource(Mode.class)
    void invitingIntoAForeignOrAnUnknownOrganizationIsTheSame403(Mode mode) {
        HttpResponse<String> foreign = invite(mode, orgB.id(), null);
        HttpResponse<String> unknown = invite(mode, UUID.randomUUID(), null);

        assertThat(foreign.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(foreign.body(), "$.code")).isEqualTo("ACCESS_DENIED");
        assertThat(shape(foreign, "-")).isEqualTo(shape(unknown, "-"));
        assertThat(foreign.body().toLowerCase()).doesNotContain("organization");
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void aForeignDepartmentAnswersLikeAnUnknownOne(Mode mode) {
        HttpResponse<String> foreign = invite(mode, orgA.id(), orgB.defaultDepartment());
        HttpResponse<String> unknown = invite(mode, orgA.id(), UUID.randomUUID());

        assertThat(foreign.statusCode()).isIn(400, 403, 404);
        assertThat(shape(foreign, "-")).isEqualTo(shape(unknown, "-"));
    }

    private HttpResponse<String> invite(Mode mode, UUID organization, UUID department) {
        String email = "refused-" + UUID.randomUUID() + "@example.test";
        HttpResponse<String> response =
                as(
                        people.get(Role.CLIENT_MANAGER),
                        mode,
                        "POST",
                        "/api/v1/invitations",
                        """
                        {"email":"%s","name":"Synthetic","role":"EMPLOYEE","organizationId":"%s","departmentId":%s}\
                        """
                                .formatted(
                                        email,
                                        organization,
                                        department == null ? null : "\"" + department + "\""));
        Long stored =
                db.system(() ->
                        jdbc.sql("SELECT count(*) FROM invitation WHERE email = ?")
                                .param(email)
                                .query(Long.class)
                                .single());
        assertThat(stored).as("a refused invitation is not stored").isZero();
        return response;
    }

    // ---- lists ----

    @ParameterizedTest
    @EnumSource(Mode.class)
    void listsHoldOnlyTheCallersOrganization(Mode mode) {
        Person manager = people.get(Role.CLIENT_MANAGER);
        for (String query :
                List.of(
                        "",
                        "?organizationId=" + orgB.id(),
                        "?page=999&size=1&sort=organizationId",
                        "?organization=" + orgB.id())) {
            for (String list :
                    List.of(
                            "/api/v1/vehicles",
                            "/api/v1/organizations",
                            "/api/v1/hubs",
                            "/api/v1/departments",
                            "/api/v1/memberships",
                            "/api/v1/rules-of-use")) {
                HttpResponse<String> response = as(manager, mode, "GET", list + query, null);
                assertThat(response.statusCode()).as(list + query).isEqualTo(200);
                assertThat(response.body())
                        .as(list + query)
                        .doesNotContain(orgB.id().toString())
                        .doesNotContain(orgB.defaultDepartment().toString())
                        .doesNotContain(vehicleB.toString())
                        .doesNotContain(hubB.toString())
                        .doesNotContain(memberB)
                        .doesNotContain("Access B");
            }
        }
        assertThat(as(manager, mode, "GET", "/api/v1/vehicles", null).body())
                .contains(vehicleA.toString());
        assertThat(
                        JsonPath.<List<String>>read(
                                as(manager, mode, "GET", "/api/v1/organizations", null).body(),
                                "$[*].id"))
                .containsExactly(orgA.id().toString());
    }

    @Test
    void theOperatorSeesBothOrganizations() {
        Person fleet = people.get(Role.FLEET_MANAGER);
        assertThat(as(fleet, Mode.COOKIE, "GET", "/api/v1/vehicles", null).body())
                .contains(vehicleA.toString(), vehicleB.toString());
        assertThat(as(fleet, Mode.BEARER, "GET", "/api/v1/organizations", null).body())
                .contains(orgA.id().toString(), orgB.id().toString());
    }
}
