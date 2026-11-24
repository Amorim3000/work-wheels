package pt.ua.workwheels.organization.web;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice(basePackageClasses = ProvisioningExceptionHandler.class)
class ProvisioningExceptionHandler {
    @ExceptionHandler(Conflict.class)
    ResponseEntity<Map<String, String>> conflict(Conflict e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", e.getMessage()));
    }

    @ExceptionHandler(org.springframework.web.client.RestClientException.class)
    ResponseEntity<Map<String, String>> identityProvider(Exception e) {
        org.slf4j.LoggerFactory.getLogger(ProvisioningExceptionHandler.class).warn("Identity provider call failed: {}", e.toString());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("code", "IDENTITY_PROVIDER_UNAVAILABLE"));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class, IllegalArgumentException.class})
    ResponseEntity<Map<String, String>> invalid(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST"));
    }
}
