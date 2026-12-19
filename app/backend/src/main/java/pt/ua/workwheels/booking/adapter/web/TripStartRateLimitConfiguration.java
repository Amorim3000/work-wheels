package pt.ua.workwheels.booking.adapter.web;

import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class TripStartRateLimitConfiguration implements WebMvcConfigurer {
    private final ObjectProvider<TripStartRateLimitInterceptor> interceptor;

    TripStartRateLimitConfiguration(ObjectProvider<TripStartRateLimitInterceptor> interceptor) {
        this.interceptor = interceptor;
    }

    @Bean
    TripStartRateLimiter tripStartRateLimiter(
            @Value("${work-wheels.booking.start-rate-limit.requests:10}") int requests,
            @Value("${work-wheels.booking.start-rate-limit.window:PT60S}") Duration window,
            ObjectProvider<Clock> clocks) {
        return new TripStartRateLimiter(requests, window, clocks.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    TripStartRateLimitInterceptor tripStartRateLimitInterceptor(TripStartRateLimiter limiter) {
        return new TripStartRateLimitInterceptor(limiter);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        TripStartRateLimitInterceptor configured = interceptor.getIfAvailable();
        if (configured != null)
            registry.addInterceptor(configured)
                    .addPathPatterns("/api/v1/trips", "/api/v1/bookings/*/trip")
                    .excludePathPatterns("/api/v1/trips/*");
    }
}
