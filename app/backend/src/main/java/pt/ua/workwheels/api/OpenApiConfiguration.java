package pt.ua.workwheels.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Documents the RFC 9457 error body ({@link Problems}) once and attaches it to every operation. */
@Configuration
class OpenApiConfiguration {
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String HUB_CONFLICTS =
            "Refused by a capacity rule or a concurrent change (code HUB_FULL, HUB_NAME_TAKEN,"
                    + " HUB_VERSION_CONFLICT, HUB_CAPACITY_BELOW_OCCUPANCY,"
                    + " HUB_CAPACITY_BELOW_RULE, RULE_CAPACITY_ABOVE_PHYSICAL,"
                    + " HUB_CAPACITY_BELOW_FLEET, VEHICLE_NOT_PLACEABLE)";
    private static final String QUOTA_CONFLICTS =
            "Refused: the quota is above the organization's allocated vehicles (code QUOTA_ABOVE_ALLOCATION)";
    private static final String RULES_CONFLICTS =
            "Refused: the rules changed since they were read (code USE_RULES_VERSION_CONFLICT)";

    private static final String MEMBERSHIP_CONFLICTS =
            "Refused by an organization rule (code LAST_CLIENT_MANAGER, LAST_ROLE,"
                    + " ACCOUNT_DEACTIVATED, ACTIVE_TRIP)";

    private static final String ALLOCATIONS = "/api/v1/organizations/{id}/vehicle-allocations";
    private static final String ALLOCATION_CONFLICTS =
            "Refused, nothing allocated (code INSUFFICIENT_VEHICLES with `available`,"
                    + " HUB_CAPACITY_BELOW_FLEET, ALLOCATION_CHANGED)";

    private static final String RELOCATION_CONFLICTS =
            "Refused, nothing changed (code RELOCATION_ALREADY_OPEN, VEHICLE_IN_TRIP,"
                    + " VEHICLE_NOT_RELOCATABLE, HUB_NOT_IN_VEHICLE_ORGANIZATION, ORIGIN_MISMATCH)";
    private static final String STATUS_CONFLICTS =
            "Refused, nothing changed (code TICKET_VERSION_CONFLICT, TICKET_TRANSITION_INVALID;"
                    + " for a relocation also VEHICLE_IN_TRIP, VEHICLE_NOT_RELOCATABLE,"
                    + " VEHICLE_HAS_BOOKINGS, ORIGIN_MISMATCH, HUB_FULL,"
                    + " HUB_NOT_IN_VEHICLE_ORGANIZATION)";

    @Bean
    OpenAPI workWheelsOpenApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("Work Wheels API")
                                .version("v1")
                                .description(
                                        "Errors are RFC 9457 `application/problem+json`; `code` is the stable refusal code to branch on."))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        "bearer",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")));
    }

    @Bean
    OpenApiCustomizer problemDetails() {
        return openApi -> {
            openApi.getComponents()
                    .addSchemas(
                            "Problem",
                            new ObjectSchema()
                                    .description("RFC 9457 Problem Details")
                                    .addProperty("type", new StringSchema().example("about:blank"))
                                    .addProperty("title", new StringSchema())
                                    .addProperty("status", new IntegerSchema())
                                    .addProperty("detail", new StringSchema())
                                    .addProperty("instance", new StringSchema())
                                    .addProperty(
                                            "code",
                                            new StringSchema()
                                                    .description(
                                                            "Stable refusal code, e.g. VEHICLE_NOT_FOUND, UNAUTHENTICATED"))
                                    .addProperty(
                                            "fields",
                                            new io.swagger.v3.oas.models.media.ArraySchema()
                                                    .description("Validation failures (422 only)")
                                                    .items(
                                                            new ObjectSchema()
                                                                    .addProperty(
                                                                            "field",
                                                                            new StringSchema())
                                                                    .addProperty(
                                                                            "message",
                                                                            new StringSchema()))));
            // WW-105: the hub routes name their refusal codes (contracts/hubs-rest-api.md).
            openApi.getPaths()
                    .forEach((route, path) -> {
                        if (route.startsWith("/api/v1/hubs") || route.endsWith("/current-hub")) {
                            path.readOperations()
                                    .forEach(operation -> {
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "404",
                                                        problem(
                                                                "Not found or not visible (code HUB_NOT_FOUND, VEHICLE_NOT_FOUND)"));
                                        if (operation.getRequestBody() != null) {
                                            operation
                                                    .getResponses()
                                                    .addApiResponse("409", problem(HUB_CONFLICTS));
                                        }
                                    });
                        }
                    });
            // WW-87/WW-88: trip start/read/end and immediate use use stable problem codes.
            openApi.getPaths()
                    .forEach((route, path) -> {
                        if (route.startsWith("/api/v1/trips")
                                || route.matches("/api/v1/bookings/[^/]+/trip")) {
                            path.readOperations()
                                    .forEach(operation -> {
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "404",
                                                        problem(
                                                                "Not found or not visible (code TRIP_NOT_FOUND, BOOKING_NOT_FOUND, HUB_NOT_FOUND)"));
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "409",
                                                        problem(
                                                                "Trip refusal or concurrent change (code START_WINDOW_NOT_OPEN, BOOKING_CANCELLED, BOOKING_RELEASED, ACCOUNT_DEACTIVATED, ACTIVE_TRIP_EXISTS, PAYMENT_REFUSED, PAYMENT_PENDING, VEHICLE_UNAVAILABLE, VEHICLE_BUSY, HUB_FULL, TRIP_NOT_ACTIVE, TRIP_COMPLETED_AT_OTHER_HUB)"));
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "422",
                                                        problem(
                                                                "Invalid request (code VALIDATION_FAILED)"));
                                        if (route.equals("/api/v1/trips")
                                                || route.matches("/api/v1/bookings/[^/]+/trip")) {
                                            operation
                                                    .getResponses()
                                                    .addApiResponse(
                                                            "429",
                                                            problem(
                                                                    "Per-employee start request quota exceeded (code TOO_MANY_REQUESTS)"));
                                        }
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "503",
                                                        problem(
                                                                "Temporarily unavailable (code BOOKING_BUSY, PAYMENT_NOT_CONFIGURED)"));
                                    });
                        }
                    });
            // WW-23: rules of use, quotas and vehicle types (contracts/rules-http-api.md).
            openApi.getPaths()
                    .forEach((route, path) -> {
                        if (route.endsWith("/rules")
                                || route.endsWith("/quota")
                                || route.endsWith("/vehicle-types")
                                || route.equals("/api/v1/rules-of-use")) {
                            path.readOperations()
                                    .forEach(operation -> {
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "404",
                                                        problem(
                                                                "Not found or another organization's (code ORGANIZATION_NOT_FOUND, DEPARTMENT_NOT_FOUND)"));
                                        if (operation.getRequestBody() != null
                                                && !route.endsWith("/vehicle-types")) {
                                            operation
                                                    .getResponses()
                                                    .addApiResponse(
                                                            "409",
                                                            problem(
                                                                    route.endsWith("/quota")
                                                                            ? QUOTA_CONFLICTS
                                                                            : RULES_CONFLICTS));
                                        }
                                    });
                        }
                    });
            openApi.getPaths()
                    .values()
                    .forEach(path ->
                            path.readOperations()
                                    .forEach(operation -> {
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "401",
                                                        problem(
                                                                "Not authenticated (code UNAUTHENTICATED)"));
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "403",
                                                        problem(
                                                                "Not allowed (code ACCESS_DENIED)"));
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "default", problem("Refused; see `code`"));
                                        // 422 is documented on the operations that validate a body.
                                        if (operation.getRequestBody() != null) {
                                            operation
                                                    .getResponses()
                                                    .addApiResponse(
                                                            "422",
                                                            problem(
                                                                    "Validation failed (code VALIDATION_FAILED, `fields`)"));
                                        }
                                    }));
            // WW-13: the body is read as a tree (so that 1.5 is not truncated), so it is described
            // here.
            var allocation = openApi.getPaths().get(ALLOCATIONS);
            if (allocation != null) {
                allocation
                        .getPost()
                        .requestBody(
                                new io.swagger.v3.oas.models.parameters.RequestBody()
                                        .required(true)
                                        .content(
                                                new Content()
                                                        .addMediaType(
                                                                "application/json",
                                                                new MediaType()
                                                                        .schema(
                                                                                allocationBody()))));
                allocation
                        .getPost()
                        .getResponses()
                        .addApiResponse(
                                "404",
                                problem(
                                        "No such client organization (code ORGANIZATION_NOT_FOUND)"))
                        .addApiResponse("409", problem(ALLOCATION_CONFLICTS))
                        .addApiResponse(
                                "422",
                                problem("Validation failed (code VALIDATION_FAILED, `fields`)"));
            }
            // WW-33 (contracts/relocation-api.md): creating, reading, and the ticket's own
            // start and completion, which for a relocation also move the vehicle.
            var relocations = openApi.getPaths().get("/api/v1/relocations");
            if (relocations != null) {
                relocations
                        .getPost()
                        .getResponses()
                        .addApiResponse("404", problem("Code VEHICLE_NOT_FOUND or HUB_NOT_FOUND"))
                        .addApiResponse("409", problem(RELOCATION_CONFLICTS));
            }
            var status = openApi.getPaths().get("/api/v1/technician/tickets/{id}/status");
            if (status != null) {
                status.getPut().getResponses().addApiResponse("409", problem(STATUS_CONFLICTS));
            }
            // WW-22: the department and membership routes name their refusal codes
            // (contracts/departments-api.md). After the shared responses, which they refine.
            openApi.getPaths()
                    .forEach((route, path) -> {
                        if (route.equals("/api/v1/departments") && path.getPost() != null) {
                            path.getPost()
                                    .getResponses()
                                    .addApiResponse(
                                            "409",
                                            problem(
                                                    "A department with this name exists (code DEPARTMENT_EXISTS)"));
                        }
                        if (route.equals("/api/v1/memberships/{subject}")) {
                            path.readOperations()
                                    .forEach(operation ->
                                            operation
                                                    .getResponses()
                                                    .addApiResponse(
                                                            "404",
                                                            problem(
                                                                    "Not found or not in the caller's organization (code MEMBER_NOT_FOUND, DEPARTMENT_NOT_FOUND)")));
                            if (path.getPut() != null) {
                                path.getPut()
                                        .getResponses()
                                        .addApiResponse(
                                                "403",
                                                problem(
                                                        "Not allowed (code ACCESS_DENIED, TARGET_NOT_ALLOWED)"))
                                        .addApiResponse("409", problem(MEMBERSHIP_CONFLICTS));
                            }
                        }
                    });
        };
    }

    private static Schema<?> allocationBody() {
        return new ObjectSchema()
                .addProperty(
                        "vehicleCount",
                        new IntegerSchema()
                                .minimum(java.math.BigDecimal.ONE)
                                .maximum(java.math.BigDecimal.valueOf(1_000)))
                .addProperty(
                        "expectedAllocatedCount",
                        new IntegerSchema()
                                .minimum(java.math.BigDecimal.ZERO)
                                .description(
                                        "Optional: refuse if the organization no longer has this many"
                                                + " vehicles. Not an idempotency key."))
                .addRequiredItem("vehicleCount");
    }

    private static ApiResponse problem(String description) {
        Schema<?> schema = new Schema<>().$ref("#/components/schemas/Problem");
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType(PROBLEM_JSON, new MediaType().schema(schema)));
    }
}
