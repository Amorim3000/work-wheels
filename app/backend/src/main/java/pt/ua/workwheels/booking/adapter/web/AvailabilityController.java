package pt.ua.workwheels.booking.adapter.web;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingValidationException;
import pt.ua.workwheels.booking.application.SearchAvailability;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.api.RuleDefaults;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;

@RestController
@RequestMapping("/api/v1/availability")
public class AvailabilityController {
    private static final Logger LOG = LoggerFactory.getLogger(AvailabilityController.class);
    static final String SEARCH_COUNTER = "workwheels.availability.searches";

    private final SearchAvailability search;
    private final MeterRegistry meters;
    private final VehicleTypeCatalogue types;

    public AvailabilityController(
            SearchAvailability search, MeterRegistry meters, VehicleTypeCatalogue types) {
        this.search = search;
        this.meters = meters;
        this.types = types;
    }

    /** What the search form offers (RQ-11); the search itself stays the authority. */
    public record Options(
            java.util.List<String> eligibleTypes, long maxDurationMinutes, long horizonDays) {}

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The values the search form offers"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED")
    })
    @GetMapping("/options")
    public Options options() {
        return new Options(
                types.vehicleTypes().stream().sorted().toList(),
                RuleDefaults.MAX_DURATION.toMinutes(),
                RuleDefaults.BOOKING_HORIZON.toDays());
    }

    // Required in the contract; checked by the service so a missing value is a 422 with the field,
    // not a 400.
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "The ranked candidates, or the refusal reasons"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED"),
        @ApiResponse(responseCode = "404", description = "The hub is not visible to the caller"),
        @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED")
    })
    @GetMapping
    public ResponseEntity<SearchAvailability.Result> search(
            Authentication authentication,
            @RequestParam(required = false) @Parameter(required = true) String hubId,
            @RequestParam(required = false) @Parameter(required = true) String type,
            @RequestParam(required = false) @Parameter(required = true) String start,
            @RequestParam(required = false) @Parameter(required = true) String durationMinutes) {
        UUID organizationId = TenantContext.current().organizationId();
        SearchAvailability.Result result;
        try {
            result =
                    search.search(
                            new SearchAvailability.Command(
                                    Identity.subject(authentication),
                                    organizationId,
                                    hubId,
                                    type,
                                    start,
                                    durationMinutes));
        } catch (BookingValidationException ex) {
            count("validation");
            throw ex;
        } catch (BookingNotFoundException ex) {
            count("hub_not_found");
            throw ex;
        } catch (AccessDeniedException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            count("error");
            throw new TechnicalFailure(ex);
        }
        count(
                result.reason() == null
                        ? "found"
                        : result.reason().equals("QUOTA_EXCEEDED") ? "quota" : "empty");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    private void count(String outcome) {
        meters.counter(SEARCH_COUNTER, Tags.of("outcome", outcome)).increment();
    }

    /**
     * A fact could not be read. Answered here: an unhandled error would reach the client as 403.
     */
    private static final class TechnicalFailure extends RuntimeException {
        private TechnicalFailure(RuntimeException cause) {
            super(cause);
        }
    }

    @RestControllerAdvice(assignableTypes = AvailabilityController.class)
    static class Errors {
        @ExceptionHandler(TechnicalFailure.class)
        ResponseEntity<ProblemDetail> technical(TechnicalFailure ex) {
            LOG.error("Availability search failed", ex.getCause());
            return Problems.response(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "INTERNAL_ERROR",
                    "The search could not be completed");
        }

        @ExceptionHandler(BookingValidationException.class)
        ResponseEntity<ProblemDetail> validation(BookingValidationException ex) {
            ProblemDetail detail =
                    Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.code(), ex.getMessage());
            detail.setProperty("fields", ex.fields());
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(detail);
        }

        @ExceptionHandler(BookingNotFoundException.class)
        ResponseEntity<ProblemDetail> notFound(BookingNotFoundException ex) {
            return Problems.response(HttpStatus.NOT_FOUND, ex.code(), ex.getMessage());
        }
    }
}
