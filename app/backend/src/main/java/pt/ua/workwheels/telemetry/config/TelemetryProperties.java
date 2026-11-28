package pt.ua.workwheels.telemetry.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("work-wheels.telemetry")
public record TelemetryProperties(
        Mqtt mqtt,
        @DefaultValue("PT5M") Duration maxFutureSkew,
        @DefaultValue("20") int lowBatteryPercent) {

    public record Mqtt(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("tcp://localhost:1883") String brokerUri,
            @DefaultValue("fleet/+/telemetry") String topicFilter,
            @DefaultValue("work-wheels-backend") String clientId,
            @DefaultValue("4096") int maxPayloadBytes,
            @DefaultValue("30") int keepAliveSeconds,
            /**
             * Broker credentials; empty (local dev broker) means anonymous. The deployment broker
             * requires them (ADR 0015).
             */
            @DefaultValue("") String username,
            @DefaultValue("") String password) {}
}
