package pt.ua.workwheels.iam;

import io.swagger.v3.oas.annotations.Hidden;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands the browser its session-bound CSRF token (ADR 0014). Same-origin only (no CORS entry) and
 * never cached: the token is rotated at sign-in and sign-out, so the SPA asks again after those.
 * Safe without authentication: the token is bound to the caller's own session and a cross-site page
 * cannot read the response.
 */
@Hidden // not part of the public API documentation (ADR 0016 amendment 2026-11-27)
@RestController
class CsrfTokenController {
    @GetMapping("/api/v1/csrf")
    ResponseEntity<Map<String, String>> csrf(CsrfToken token) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("headerName", token.getHeaderName(), "token", token.getToken()));
    }
}
