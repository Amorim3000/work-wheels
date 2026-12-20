package pt.ua.workwheels.telemetry.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("work-wheels.telemetry")
public record TelemetryProperties(
        Mqtt mqtt,
        @DefaultValue("PT5M") Duration maxFutureSkew,
        @DefaultValue("20") int lowBatteryPercent,
        @DefaultValue Alerts alerts) {

    /**
     * WW-28 AC6 thresholds: configurable defaults approved by the PO on 2026-12-20 (W28-D3). {@code
     * offlineAfter} unset means the BR5 staleness limit ({@code
     * work-wheels.telemetry.stale-after}).
     */
    public record Alerts(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("15") int batteryDropPoints,
            @DefaultValue("PT10M") Duration batteryDropWindow,
            @DefaultValue("0") double movementMinimumMeters,
            @DefaultValue("PT24H") Duration window,
            Duration offlineAfter) {}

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
