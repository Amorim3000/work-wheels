package pt.ua.workwheels.booking.adapter.web;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
import pt.ua.workwheels.organization.api.TenantContext;

@RestController
@RequestMapping("/api/v1/availability")
public class AvailabilityController {
    static final String SEARCH_COUNTER = "workwheels.availability.searches";

    private final SearchAvailability search;
    private final MeterRegistry meters;

    public AvailabilityController(SearchAvailability search, MeterRegistry meters) {
        this.search = search;
        this.meters = meters;
    }

    @GetMapping
    public ResponseEntity<SearchAvailability.Result> search(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String hubId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String start,
            @RequestParam(required = false) String durationMinutes) {
        UUID organizationId = TenantContext.current().organizationId();
        SearchAvailability.Result result;
        try {
            result =
                    search.search(
                            new SearchAvailability.Command(
                                    jwt.getSubject(),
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

    @RestControllerAdvice(assignableTypes = AvailabilityController.class)
    static class Errors {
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
