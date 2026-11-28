package pt.ua.workwheels.telemetry.adapter.mqtt;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.paho.mqttv5.client.MqttAsyncClient;
import org.eclipse.paho.mqttv5.client.MqttCallback;
import org.eclipse.paho.mqttv5.common.MqttMessage;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;

class MqttTelemetryConsumerTest {
    private static final String TOPIC = "fleet/bike-001/telemetry";
    private static final byte[] PAYLOAD =
            ("{\"schema_version\":1,\"vehicle_id\":\"bike-001\","
                            + "\"observed_at\":\"2026-11-19T10:00:00Z\",\"battery_percent\":80,"
                            + "\"hub_id\":\"hub-001\",\"locked\":true,\"fault_codes\":[]}")
                    .getBytes();

    @Test
    void persistenceFailureLeavesQosOneDeliveryUnacknowledgedForRedelivery() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        TelemetryIngestion ingestion =
                observation -> {
                    if (attempts.getAndIncrement() == 0)
                        throw new IllegalStateException("temporary store failure");
                    return IngestOutcome.APPLIED;
                };
        MqttTelemetryConsumer consumer =
                new MqttTelemetryConsumer(
                        "tcp://localhost:1883",
                        "test",
                        "fleet/+/telemetry",
                        30,
                        new TelemetryMessageParser(4096),
                        ingestion,
                        new TelemetryMetrics(new SimpleMeterRegistry()));
        MqttAsyncClient client = mock(MqttAsyncClient.class);
        setField(consumer, "client", client);
        MqttCallback callback = callback(consumer);
        MqttMessage delivery = new MqttMessage(PAYLOAD);
        delivery.setQos(1);
        delivery.setId(42);

        callback.messageArrived(TOPIC, delivery);
        verify(client, never()).messageArrivedComplete(42, 1);

        // The broker redelivers the still-unacknowledged QoS 1 packet after reconnect.
        callback.messageArrived(TOPIC, delivery);
        verify(client).messageArrivedComplete(42, 1);
    }

    private static MqttCallback callback(MqttTelemetryConsumer consumer) throws Exception {
        Class<?> callbackType = Class.forName(MqttTelemetryConsumer.class.getName() + "$Callback");
        Constructor<?> constructor =
                callbackType.getDeclaredConstructor(MqttTelemetryConsumer.class);
        constructor.setAccessible(true);
        return (MqttCallback) constructor.newInstance(consumer);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
