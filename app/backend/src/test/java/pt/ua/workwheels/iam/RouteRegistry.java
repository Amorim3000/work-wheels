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

    record Route(String method, String pattern, Access access, Set<Role> roles) {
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
                    route("GET", "/api/v1/vehicles/{id}", FLEET_MANAGER, CLIENT_MANAGER),
                    route("POST", "/api/v1/vehicles", FLEET_MANAGER),
                    route("PUT", "/api/v1/vehicles/{id}", FLEET_MANAGER),
                    route("PUT", "/api/v1/vehicles/{id}/current-hub", FLEET_MANAGER),
                    // ADR 0014 provisioning
                    route("POST", "/api/v1/invitations", ADMIN, FLEET_MANAGER, CLIENT_MANAGER),
                    route("POST", "/api/v1/organizations", FLEET_MANAGER),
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
                            EMPLOYEE),
                    route("POST", "/api/v1/hubs", FLEET_MANAGER),
                    route("PUT", "/api/v1/hubs/{id}/capacity", FLEET_MANAGER),
                    // WW-23 rules-http-api.md
                    route("PUT", "/api/v1/hubs/{hubId}/rule-capacity", CLIENT_MANAGER),
                    route("GET", "/api/v1/rules-of-use", CLIENT_MANAGER),
                    route("GET", "/api/v1/organizations/{organizationId}/rules", CLIENT_MANAGER),
                    route("PUT", "/api/v1/organizations/{organizationId}/rules", CLIENT_MANAGER),
                    route("GET", "/api/v1/departments/{departmentId}/quota", CLIENT_MANAGER),
                    route("PUT", "/api/v1/departments/{departmentId}/quota", CLIENT_MANAGER),
                    route(
                            "GET",
                            "/api/v1/departments/{departmentId}/vehicle-types",
                            CLIENT_MANAGER),
                    route(
                            "PUT",
                            "/api/v1/departments/{departmentId}/vehicle-types",
                            CLIENT_MANAGER),
                    // WW-22 departments-api.md
                    route("GET", "/api/v1/departments", CLIENT_MANAGER),
                    route("POST", "/api/v1/departments", CLIENT_MANAGER),
                    route("GET", "/api/v1/memberships", CLIENT_MANAGER),
                    route("GET", "/api/v1/memberships/{subject}", CLIENT_MANAGER),
                    route("PUT", "/api/v1/memberships/{subject}", CLIENT_MANAGER),
                    // WW-86 admin-accounts.md
                    route("GET", "/api/v1/admin/accounts", ADMIN),
                    route("POST", "/api/v1/admin/accounts/{subject}/deactivation", ADMIN),
                    route("PUT", "/api/v1/admin/accounts/{subject}/roles", ADMIN, FLEET_MANAGER),
                    route("GET", "/api/v1/role-targets", FLEET_MANAGER));

    /** Operations and API description (ADR 0016, PR #43 contract). */
    static final List<Route> OPERATIONS =
            List.of(
                    open("GET", "/actuator/health"),
                    open("GET", "/actuator/info"),
                    route("GET", "/actuator", FLEET_MANAGER, ADMIN),
                    route("GET", "/actuator/health/**", FLEET_MANAGER, ADMIN),
                    route("GET", "/actuator/metrics", FLEET_MANAGER, ADMIN),
                    route("GET", "/actuator/metrics/{requiredMetricName}", FLEET_MANAGER, ADMIN),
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
                                : new Route("HEAD", r.pattern(), r.access(), r.roles()))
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
