package pt.ua.workwheels.reporting.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * WW-26 decisions that can be changed without code: W26-D3 ({@code shortage-threshold}, a client is
 * short when its available vehicles are at most this many) and W26-D4 ({@code
 * available-requires-active}, set it to true once activation exists, WW-91).
 */
@ConfigurationProperties("work-wheels.reporting")
public record ReportingProperties(
        @DefaultValue("0") int shortageThreshold,
        @DefaultValue("false") boolean availableRequiresActive) {}
