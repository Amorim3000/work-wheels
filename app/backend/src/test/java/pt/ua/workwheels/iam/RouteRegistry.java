package pt.ua.workwheels.iam;

import static pt.ua.workwheels.organization.api.Role.ADMIN;
import static pt.ua.workwheels.organization.api.Role.CLIENT_MANAGER;
import static pt.ua.workwheels.organization.api.Role.EMPLOYEE;
import static pt.ua.workwheels.organization.api.Role.FLEET_MANAGER;
import static pt.ua.workwheels.organization.api.Role.TECHNICIAN;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import pt.ua.workwheels.organization.api.Role;

/**
 * WW-85 AC3: who may call each route, written by hand from the contracts of the stories that own
 * them (specs/WW-85-domain-registration/contracts/existing-access-surface.md) and never derived
 * from {@link SecurityConfiguration}. A story that adds a route adds its row here from its own
 * acceptance criteria; {@link RouteCoverageIT} fails until it does.
 */
final class RouteRegistry {
    enum Access {
        /** No credential needed. */
        PUBLIC,
        /** The listed roles; 403 for the others, 401 without a credential. */
        ROLES,
        /** The browser's own helper: public on the cookie chain, refused to bearer clients. */
        BROWSER,
        /** Served by the framework but listed in no rule: refused to everybody (default deny). */
        NOBODY
    }

    /**
     * @param status what an allowed role gets for the request of the matrix: the resource of {@link
     *     #path()}, which exists nowhere, and an empty form on a mutation. One exact status per
     *     route, from the same contracts, so that a redirect or a server error is never taken for
     *     an admission.
     * @param code the problem code of that answer, when it is a refusal with one
     */
    record Route(
            String method,
            String pattern,
            Access access,
            Set<Role> roles,
            int status,
            String code) {
        Route(String method, String pattern, Access access, Set<Role> roles) {
            this(method, pattern, access, roles, 200, null);
        }

        Route answers(int status, String code) {
            return new Route(method, pattern, access, roles, status, code);
        }

        boolean mutating() {
            return !Set.of("GET", "HEAD").contains(method);
        }

        /** The address with every variable replaced by this value. */
        String path(String id) {
            return pattern.replaceAll("\\{[^}]+}", id).replace("**", "db");
        }

        /** The address of a resource that exists nowhere. */
        String path() {
            return path(UUID.randomUUID().toString());
        }

        @Override
        public String toString() {
            return method + " " + pattern;
        }
    }

    private static final Set<Role> EVERYONE = EnumSet.allOf(Role.class);

    /**
     * GET routes whose security rule names GET alone: their HEAD twin is refused to everybody. No
     * contract asks for it, so the default deny stands.
     */
    private static final Set<String> NO_HEAD =
            Set.of(
                    "/api/v1/me",
                    "/api/v1/csrf",
                    "/api/v1/demo/fleet",
                    "/api/v1/demo/client",
                    "/api/v1/demo/employee",
                    "/api/v1/demo/technician",
                    "/api/v1/organizations");

    /** The routes of the application; {@link #withHead()} adds the HEAD twins. */
    static final List<Route> APPLICATION =
            List.of(
                    open("GET", "/api/v1/status"),
                    new Route("GET", "/api/v1/csrf", Access.BROWSER, Set.of()),
                    route("GET", "/api/v1/me", EVERYONE),
                    route("GET", "/api/v1/demo/fleet", FLEET_MANAGER),
                    route("GET", "/api/v1/demo/client", CLIENT_MANAGER),
                    route("GET", "/api/v1/demo/employee", EMPLOYEE),
                    route("GET", "/api/v1/demo/technician", TECHNICIAN),
                    // WW-25 (contracts of the vehicle inventory), WW-105 current hub
                    route("GET", "/api/v1/vehicles", FLEET_MANAGER, CLIENT_MANAGER),
                    route("GET", "/api/v1/vehicles/{id}", FLEET_MANAGER, CLIENT_MANAGER)
                            .answers(404, "VEHICLE_NOT_FOUND"),
                    route("POST", "/api/v1/vehicles", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("PUT", "/api/v1/vehicles/{id}", FLEET_MANAGER)
                            .answers(404, "VEHICLE_NOT_FOUND"),
                    route("PUT", "/api/v1/vehicles/{id}/current-hub", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // ADR 0014 provisioning
                    route("POST", "/api/v1/invitations", ADMIN, FLEET_MANAGER, CLIENT_MANAGER)
                            .answers(400, "INVALID_REQUEST"),
                    route("POST", "/api/v1/organizations", FLEET_MANAGER)
                            .answers(400, "INVALID_REQUEST"),
                    route("GET", "/api/v1/organizations", ADMIN, FLEET_MANAGER, CLIENT_MANAGER),
                    // WW-105 hubs-rest-api.md
                    route(
                            "GET",
                            "/api/v1/hubs",
                            FLEET_MANAGER,
                            TECHNICIAN,
                            CLIENT_MANAGER,
                            EMPLOYEE),
                    route(
                                    "GET",
                                    "/api/v1/hubs/{id}",
                                    FLEET_MANAGER,
                                    TECHNICIAN,
                                    CLIENT_MANAGER,
                                    EMPLOYEE)
                            .answers(404, "HUB_NOT_FOUND"),
                    route("POST", "/api/v1/hubs", FLEET_MANAGER).answers(422, "VALIDATION_FAILED"),
                    route("PUT", "/api/v1/hubs/{id}/capacity", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-23 rules-http-api.md
                    route("PUT", "/api/v1/hubs/{hubId}/rule-capacity", CLIENT_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // the organizations of the fixture have no rules
                    route("GET", "/api/v1/rules-of-use", CLIENT_MANAGER)
                            .answers(404, "ORGANIZATION_NOT_FOUND"),
                    route("GET", "/api/v1/organizations/{organizationId}/rules", CLIENT_MANAGER)
                            .answers(404, "ORGANIZATION_NOT_FOUND"),
                    route("PUT", "/api/v1/organizations/{organizationId}/rules", CLIENT_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/departments/{departmentId}/quota", CLIENT_MANAGER)
                            .answers(404, "DEPARTMENT_NOT_FOUND"),
                    route("PUT", "/api/v1/departments/{departmentId}/quota", CLIENT_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/departments/{departmentId}/vehicle-types", CLIENT_MANAGER)
                            .answers(404, "DEPARTMENT_NOT_FOUND"),
                    route("PUT", "/api/v1/departments/{departmentId}/vehicle-types", CLIENT_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-22 departments-api.md
                    route("GET", "/api/v1/departments", CLIENT_MANAGER),
                    route("POST", "/api/v1/departments", CLIENT_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/memberships", CLIENT_MANAGER),
                    route("GET", "/api/v1/memberships/{subject}", CLIENT_MANAGER)
                            .answers(404, "MEMBER_NOT_FOUND"),
                    route("PUT", "/api/v1/memberships/{subject}", CLIENT_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-86 admin-accounts.md
                    route("GET", "/api/v1/admin/accounts", ADMIN),
                    route("POST", "/api/v1/admin/accounts/{subject}/deactivation", ADMIN)
                            .answers(404, "MEMBER_NOT_FOUND"),
                    route("PUT", "/api/v1/admin/accounts/{subject}/roles", ADMIN, FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // the search text is mandatory
                    route("GET", "/api/v1/role-targets", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-91 vehicle-lifecycle-api.md (C1: fleet manager only)
                    route("POST", "/api/v1/vehicles/{id}/activate", FLEET_MANAGER)
                            .answers(404, "VEHICLE_NOT_FOUND"),
                    route("POST", "/api/v1/vehicles/{id}/deactivate", FLEET_MANAGER)
                            .answers(404, "VEHICLE_NOT_FOUND"),
                    route("POST", "/api/v1/vehicles/{id}/retire", FLEET_MANAGER)
                            .answers(404, "VEHICLE_NOT_FOUND"),
                    route("POST", "/api/v1/vehicles/{id}/confirm-removal", FLEET_MANAGER)
                            .answers(404, "VEHICLE_NOT_FOUND"),
                    // WW-13 organization-allocation-api.md
                    route("GET", "/api/v1/vehicle-pool", FLEET_MANAGER),
                    route("POST", "/api/v1/organizations/{id}/vehicle-allocations", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-90 Q-06: the fixture organizations have no rules of use
                    route(
                                    "GET",
                                    "/api/v1/organizations/{organizationId}/availability-target",
                                    FLEET_MANAGER)
                            .answers(404, "ORGANIZATION_NOT_FOUND"),
                    route(
                                    "PUT",
                                    "/api/v1/organizations/{organizationId}/availability-target",
                                    FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-29 availability-search-rest-api.md, WW-30 rest-bookings.md
                    route("GET", "/api/v1/availability", EMPLOYEE)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/availability/options", EMPLOYEE),
                    route("POST", "/api/v1/bookings", EMPLOYEE).answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/bookings", EMPLOYEE),
                    route("GET", "/api/v1/bookings/{id}", EMPLOYEE)
                            .answers(404, "BOOKING_NOT_FOUND"),
                    // WW-31 bookings-change-cancel-rest.md: the owner of the booking
                    route("PATCH", "/api/v1/bookings/{id}", EMPLOYEE)
                            .answers(422, "VALIDATION_FAILED"),
                    route("POST", "/api/v1/bookings/{id}/cancel", EMPLOYEE)
                            .answers(404, "BOOKING_NOT_FOUND"),
                    // WW-87/WW-88 trip-start-api.md, trip-lifecycle.md: the employee's own trips
                    route("POST", "/api/v1/bookings/{bookingId}/trip", EMPLOYEE)
                            .answers(404, "BOOKING_NOT_FOUND"),
                    route("POST", "/api/v1/trips", EMPLOYEE).answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/trips/active", EMPLOYEE).answers(204, null),
                    route("GET", "/api/v1/trips/{tripId}", EMPLOYEE).answers(404, "TRIP_NOT_FOUND"),
                    route("POST", "/api/v1/trips/{tripId}/end", EMPLOYEE)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-118 FR-006: the operator closes an overdue trip after recovery
                    route("POST", "/api/v1/trips/{tripId}/recovery", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    // WW-89 spec FR-001/FR-003: the employee's own trips, bookings and charges
                    route("GET", "/api/v1/me/mobility", EMPLOYEE),
                    route("GET", "/api/v1/me/trips", EMPLOYEE).answers(400, "INVALID_CURSOR"),
                    // WW-90 FR-001
                    route("GET", "/api/v1/business-kpis", CLIENT_MANAGER),
                    // WW-24 department-usage-api.md
                    route("GET", "/api/v1/department-usage", CLIENT_MANAGER),
                    // WW-117 FR-009 (Jira AC4), baseline FR-M3: the admin monitors platform health
                    route(
                            "GET",
                            "/api/v1/reporting/technical-metrics",
                            CLIENT_MANAGER,
                            FLEET_MANAGER,
                            ADMIN),
                    // WW-116 FR-005, WW-26 W26-D7: fleet manager only
                    route("POST", "/api/v1/tickets", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/tickets", FLEET_MANAGER),
                    route("GET", "/api/v1/tickets/categories", FLEET_MANAGER),
                    route("GET", "/api/v1/technicians", FLEET_MANAGER),
                    route("PUT", "/api/v1/tickets/{id}/assignee", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/tickets/{id}/history", FLEET_MANAGER)
                            .answers(404, "TICKET_NOT_FOUND"),
                    route("GET", "/api/v1/dashboard/fleet", FLEET_MANAGER),
                    route("GET", "/api/v1/dashboard/tickets", FLEET_MANAGER),
                    // WW-28 AC6 vehicle alerts: fleet manager only
                    route("GET", "/api/v1/telemetry-alerts", FLEET_MANAGER),
                    route("POST", "/api/v1/telemetry-alerts/{id}/dismiss", FLEET_MANAGER)
                            .answers(404, "ALERT_NOT_FOUND"),
                    // WW-32 fault report: employee only
                    route("POST", "/api/v1/fault-reports", EMPLOYEE)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/fault-reports/categories", EMPLOYEE),
                    // WW-33 relocation-api.md
                    route("POST", "/api/v1/relocations", FLEET_MANAGER)
                            .answers(422, "VALIDATION_FAILED"),
                    route("GET", "/api/v1/relocations/{ticketId}", FLEET_MANAGER, TECHNICIAN)
                            .answers(404, "TICKET_NOT_FOUND"),
                    // WW-34 and WW-35: technician only
                    route("GET", "/api/v1/technician/tickets", TECHNICIAN),
                    route("GET", "/api/v1/technician/tickets/{id}", TECHNICIAN)
                            .answers(404, "TICKET_NOT_FOUND"),
                    route("GET", "/api/v1/technician/tickets/{id}/history", TECHNICIAN)
                            .answers(404, "TICKET_NOT_FOUND"),
                    route("PUT", "/api/v1/technician/tickets/{id}/status", TECHNICIAN)
                            .answers(422, "VALIDATION_FAILED"));

    /** Operations and API description (ADR 0016, PR #43 contract). */
    static final List<Route> OPERATIONS =
            List.of(
                    open("GET", "/actuator/health"),
                    open("GET", "/actuator/info"),
                    route("GET", "/actuator", FLEET_MANAGER, ADMIN),
                    route("GET", "/actuator/health/**", FLEET_MANAGER, ADMIN).answers(404, null),
                    route("GET", "/actuator/metrics", FLEET_MANAGER, ADMIN),
                    route("GET", "/actuator/metrics/{requiredMetricName}", FLEET_MANAGER, ADMIN)
                            .answers(404, null),
                    open("GET", "/v3/api-docs"),
                    open("GET", "/v3/api-docs/swagger-config"),
                    new Route("GET", "/v3/api-docs.yaml", Access.NOBODY, Set.of()),
                    open("GET", "/swagger-ui.html"));

    private RouteRegistry() {}

    /** Every row, with the HEAD twin of each GET of the application. */
    static List<Route> withHead() {
        var all = new java.util.ArrayList<>(APPLICATION);
        APPLICATION.stream()
                .filter(r -> r.method().equals("GET"))
                .map(r ->
                        NO_HEAD.contains(r.pattern())
                                ? new Route("HEAD", r.pattern(), Access.NOBODY, Set.of())
                                : new Route(
                                        "HEAD",
                                        r.pattern(),
                                        r.access(),
                                        r.roles(),
                                        r.status(),
                                        r.code()))
                .forEach(all::add);
        all.addAll(OPERATIONS);
        return all;
    }

    private static Route open(String method, String pattern) {
        return new Route(method, pattern, Access.PUBLIC, EVERYONE);
    }

    private static Route route(String method, String pattern, Role... roles) {
        return route(method, pattern, Set.of(roles));
    }

    private static Route route(String method, String pattern, Set<Role> roles) {
        return new Route(method, pattern, Access.ROLES, roles);
    }
}
