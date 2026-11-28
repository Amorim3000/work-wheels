package pt.ua.workwheels.telemetry.adapter.mqtt;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

public class MqttHealthIndicator implements HealthIndicator {
    private final MqttTelemetryConsumer consumer;

    public MqttHealthIndicator(MqttTelemetryConsumer consumer) {
        this.consumer = consumer;
    }

    @Override
    public Health health() {
        return (consumer.isSubscribed() ? Health.up() : Health.down())
                .withDetail(
                        "mqtt",
                        consumer.isSubscribed()
                                ? "subscribed"
                                : consumer.isConnected()
                                        ? "connected, not subscribed"
                                        : "disconnected")
                .build();
    }
}
