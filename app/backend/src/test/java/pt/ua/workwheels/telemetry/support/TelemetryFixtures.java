package pt.ua.workwheels.telemetry.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.eclipse.paho.mqttv5.client.MqttClient;
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions;
import org.eclipse.paho.mqttv5.client.persist.MemoryPersistence;
import org.eclipse.paho.mqttv5.common.MqttException;
import org.eclipse.paho.mqttv5.common.MqttMessage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.organization.api.TenantContext;

public final class TelemetryFixtures {
    private TelemetryFixtures() {}

    /**
     * The one place that knows the vehicle table layout. Integration with WW-25: if V1__vehicle.sql
     * has more NOT NULL columns than id and identifier, extend only this method.
     */
    public static void insertVehicle(TransactionTemplate tx, JdbcClient jdbc, VehicleRef ref) {
        // Row-level security (ADR 0016) makes the vehicle table fail-closed: the fixture inserts in
        // an operator-scoped transaction.
        TenantContext.system(() ->
                tx.execute(status ->
                        jdbc.sql(
                                        "INSERT INTO vehicle (id, identifier, type, state, version) VALUES (:id, :identifier, 'ELECTRIC_BIKE', 'AVAILABLE', 0)")
                                .param("id", ref.id())
                                .param("identifier", ref.identifier())
                                .update()));
    }

    public static String json(String vehicle, Instant observedAt, int battery, String... faults) {
        String codes =
                Stream.of(faults).map(code -> "\"" + code + "\"").collect(Collectors.joining(","));
        return """
        {"schema_version":1,"vehicle_id":"%s","observed_at":"%s","battery_percent":%d,"hub_id":"hub-001","locked":true,"fault_codes":[%s]}\
        """
                .formatted(vehicle, observedAt, battery, codes);
    }

    public static void publish(String brokerUri, String topic, String payload)
            throws MqttException {
        MqttClient publisher =
                new MqttClient(
                        brokerUri, "test-publisher-" + System.nanoTime(), new MemoryPersistence());
        try {
            publisher.connect(new MqttConnectionOptions());
            MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
            message.setQos(1);
            publisher.publish(topic, message);
            publisher.disconnect();
        } finally {
            publisher.close(true);
        }
    }
}
