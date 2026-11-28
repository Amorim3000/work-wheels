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
        };
    }

    private static ApiResponse problem(String description) {
        Schema<?> schema = new Schema<>().$ref("#/components/schemas/Problem");
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType(PROBLEM_JSON, new MediaType().schema(schema)));
    }
}
