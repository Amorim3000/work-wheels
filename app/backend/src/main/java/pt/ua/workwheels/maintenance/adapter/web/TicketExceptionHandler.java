package pt.ua.workwheels.maintenance.adapter.web;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.fleet.api.RelocationRefusedException;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.maintenance.domain.NotATechnicianException;
import pt.ua.workwheels.maintenance.domain.RelocationAlreadyOpenException;
import pt.ua.workwheels.maintenance.domain.TicketNotAssignableException;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketTransitionException;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVehicleNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;
import pt.ua.workwheels.maintenance.domain.VehicleHasBookingsException;
import pt.ua.workwheels.maintenance.domain.VehicleRetiredException;

/** RFC 9457 Problem Details with a stable {@code code} (see {@link Problems}). */
@RestControllerAdvice(
        assignableTypes = {
            TicketController.class,
            TechnicianTicketController.class,
            RelocationController.class,
            FaultReportController.class
        })
class TicketExceptionHandler {
    @ExceptionHandler(TicketValidationException.class)
    ResponseEntity<ProblemDetail> validation(TicketValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "Ticket data is invalid");
        problem.setProperty("fields", e.fields());
        return ResponseEntity.unprocessableContent().body(problem);
    }

    @ExceptionHandler(TicketVehicleNotFoundException.class)
    ResponseEntity<ProblemDetail> vehicleNotFound(TicketVehicleNotFoundException e) {
        return Problems.response(HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND", "Vehicle not found");
    }

    /** WW-33: what fleet refused; nothing changed (contracts/relocation-api.md). */
    @ExceptionHandler(RelocationRefusedException.class)
    ResponseEntity<ProblemDetail> relocationRefused(RelocationRefusedException e) {
        return switch (e.outcome()) {
            case VEHICLE_NOT_FOUND ->
                    Problems.response(
                            HttpStatus.NOT_FOUND, e.outcome().name(), "Vehicle not found");
            case HUB_NOT_FOUND ->
                    Problems.response(HttpStatus.NOT_FOUND, e.outcome().name(), "Hub not found");
            default ->
                    Problems.response(
                            HttpStatus.CONFLICT,
                            e.outcome().name(),
                            switch (e.outcome()) {
                                case VEHICLE_IN_TRIP -> "The vehicle is in a trip";
                                case VEHICLE_NOT_RELOCATABLE ->
                                        "Only an available vehicle can be relocated";
                                case HUB_NOT_IN_VEHICLE_ORGANIZATION ->
                                        "Both hubs must belong to the vehicle's organization";
                                case ORIGIN_MISMATCH -> "The vehicle is not at the origin hub";
                                case HUB_FULL -> "The destination hub is full";
                                default -> "The vehicle cannot be relocated";
                            });
        };
    }

    @ExceptionHandler(RelocationAlreadyOpenException.class)
    ResponseEntity<ProblemDetail> alreadyOpen(RelocationAlreadyOpenException e) {
        return Problems.response(HttpStatus.CONFLICT, "RELOCATION_ALREADY_OPEN", e.getMessage());
    }

    @ExceptionHandler(VehicleHasBookingsException.class)
    ResponseEntity<ProblemDetail> hasBookings(VehicleHasBookingsException e) {
        return Problems.response(HttpStatus.CONFLICT, "VEHICLE_HAS_BOOKINGS", e.getMessage());
    }

    @ExceptionHandler(VehicleRetiredException.class)
    ResponseEntity<ProblemDetail> retired(VehicleRetiredException e) {
        return Problems.response(HttpStatus.CONFLICT, "VEHICLE_RETIRED", e.getMessage());
    }

    /** A malformed id cannot name an existing ticket. */
    @ExceptionHandler({TicketNotFoundException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException e) {
        return Problems.response(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "Ticket not found");
    }

    @ExceptionHandler(NotATechnicianException.class)
    ResponseEntity<ProblemDetail> notATechnician(NotATechnicianException e) {
        return Problems.response(
                HttpStatus.UNPROCESSABLE_CONTENT, "NOT_A_TECHNICIAN", e.getMessage());
    }

    @ExceptionHandler(TicketNotAssignableException.class)
    ResponseEntity<ProblemDetail> notAssignable(TicketNotAssignableException e) {
        return Problems.response(HttpStatus.CONFLICT, "TICKET_NOT_ASSIGNABLE", e.getMessage());
    }

    /** WW-35 AC3: the current status is returned, so the client can show what happened. */
    @ExceptionHandler(TicketTransitionException.class)
    ResponseEntity<ProblemDetail> invalidTransition(TicketTransitionException e) {
        ResponseEntity<ProblemDetail> response =
                Problems.response(HttpStatus.CONFLICT, "TICKET_TRANSITION_INVALID", e.getMessage());
        response.getBody().setProperty("currentStatus", e.currentStatus().name());
        return response;
    }

    /** The stored version is returned when known, so the client can reload and retry. */
    @ExceptionHandler({
        TicketVersionConflictException.class,
        OptimisticLockingFailureException.class
    })
    ResponseEntity<ProblemDetail> versionConflict(RuntimeException e) {
        ResponseEntity<ProblemDetail> response =
                Problems.response(
                        HttpStatus.CONFLICT,
                        "TICKET_VERSION_CONFLICT",
                        "The ticket was changed by someone else; reload and retry");
        if (e instanceof TicketVersionConflictException conflict) {
            response.getBody().setProperty("currentVersion", conflict.currentVersion());
        }
        return response;
    }

    /** The winner of a concurrent open was resolved before this request could read it. */
    @ExceptionHandler(UnresolvedTicketExistsException.class)
    ResponseEntity<ProblemDetail> lostRace(UnresolvedTicketExistsException e) {
        return Problems.response(
                HttpStatus.CONFLICT,
                "TICKET_CONFLICT",
                "The ticket changed while it was being opened; retry");
    }

    /**
     * The ticket is saved but the vehicle could not be blocked because it kept changing; the same
     * request repeats the block (opening is idempotent).
     */
    @ExceptionHandler(VehicleBusyException.class)
    ResponseEntity<ProblemDetail> vehicleBusy(VehicleBusyException e) {
        return Problems.response(
                HttpStatus.CONFLICT,
                "VEHICLE_BUSY",
                "The ticket was saved, but the vehicle was being changed by someone else; repeat the request to block it");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return Problems.response(
                HttpStatus.BAD_REQUEST,
                "MALFORMED_REQUEST",
                "The request body is not valid JSON of the expected shape");
    }
}
