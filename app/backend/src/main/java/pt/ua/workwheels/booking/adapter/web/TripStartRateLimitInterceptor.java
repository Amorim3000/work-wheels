package pt.ua.workwheels.booking.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.iam.Identity;

final class TripStartRateLimitInterceptor implements HandlerInterceptor {
    private final TripStartRateLimiter limiter;

    TripStartRateLimitInterceptor(TripStartRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!"POST".equals(request.getMethod())) return true;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) return true;
        if (limiter.allow(Identity.subject(authentication))) return true;
        response.setHeader(
                "Retry-After",
                Long.toString(limiter.retryAfterSeconds(Identity.subject(authentication))));
        Problems.write(response, HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS");
        return false;
    }
}
