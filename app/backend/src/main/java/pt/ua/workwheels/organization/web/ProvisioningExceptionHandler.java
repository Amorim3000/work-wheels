package pt.ua.workwheels.organization.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.ua.workwheels.api.Problems;

/** RFC 9457 Problem Details with the stable refusal code as `code` (see {@link Problems}). */
@RestControllerAdvice(basePackageClasses = ProvisioningExceptionHandler.class)
class ProvisioningExceptionHandler {
    @ExceptionHandler(Conflict.class)
    ResponseEntity<ProblemDetail> conflict(Conflict e) {
        return Problems.response(
                HttpStatus.CONFLICT, e.getMessage(), "The request conflicts with existing state");
    }

    @ExceptionHandler(org.springframework.web.client.RestClientException.class)
    ResponseEntity<ProblemDetail> identityProvider(Exception e) {
        org.slf4j.LoggerFactory.getLogger(ProvisioningExceptionHandler.class)
                .warn("Identity provider call failed: {}", e.toString());
        return Problems.response(
                HttpStatus.BAD_GATEWAY,
                "IDENTITY_PROVIDER_UNAVAILABLE",
                "The identity provider is unavailable");
    }

    @ExceptionHandler(org.springframework.mail.MailException.class)
    ResponseEntity<ProblemDetail> mail(Exception e) {
        org.slf4j.LoggerFactory.getLogger(ProvisioningExceptionHandler.class)
                .warn("Invitation mail could not be sent: {}", e.toString());
        return Problems.response(
                HttpStatus.BAD_GATEWAY,
                "MAIL_UNAVAILABLE",
                "The invitation email could not be sent");
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class,
        IllegalArgumentException.class
    })
    ResponseEntity<ProblemDetail> invalid(Exception e) {
        return Problems.response(
                HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The request is invalid");
    }
}
