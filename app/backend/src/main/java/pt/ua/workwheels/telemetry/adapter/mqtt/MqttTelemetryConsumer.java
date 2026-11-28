package pt.ua.workwheels.telemetry.adapter.mqtt;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.eclipse.paho.mqttv5.client.IMqttToken;
import org.eclipse.paho.mqttv5.client.MqttActionListener;
import org.eclipse.paho.mqttv5.client.MqttAsyncClient;
import org.eclipse.paho.mqttv5.client.MqttCallback;
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions;
import org.eclipse.paho.mqttv5.client.MqttDisconnectResponse;
import org.eclipse.paho.mqttv5.client.persist.MemoryPersistence;
import org.eclipse.paho.mqttv5.common.MqttException;
import org.eclipse.paho.mqttv5.common.MqttMessage;
import org.eclipse.paho.mqttv5.common.packet.MqttProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.InvalidObservationException;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;

/**
 * MQTT adapter: the only class that knows MQTT. Connects in the background (the application starts
 * without a broker), retries the first connect with backoff, relies on Paho auto-reconnect
 * afterwards and subscribes again on every (re)connect. QoS 1 with a persistent session, so
 * messages sent while this client was away are delivered. Malformed messages are counted and
 * acknowledged, while processing failures remain unacknowledged for redelivery.
 */
public class MqttTelemetryConsumer implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(MqttTelemetryConsumer.class);
    private static final int MAX_RETRY_SECONDS = 30;

    private final String brokerUri;
    private final String clientId;
    private final String topicFilter;
    private final int keepAliveSeconds;
    private final TelemetryMessageParser parser;
    private final TelemetryIngestion ingestion;
    private final TelemetryMetrics metrics;
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "mqtt-telemetry-connect");
                thread.setDaemon(true);
                return thread;
            });
    private String username = "";
    private String password = "";
    private volatile MqttAsyncClient client;
    private volatile boolean running;
    private volatile boolean subscribed;
    private final java.util.concurrent.atomic.AtomicInteger consecutiveFailures =
            new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicBoolean recycling =
            new java.util.concurrent.atomic.AtomicBoolean();

    public MqttTelemetryConsumer(
            String brokerUri,
            String clientId,
            String topicFilter,
            int keepAliveSeconds,
            TelemetryMessageParser parser,
            TelemetryIngestion ingestion,
            TelemetryMetrics metrics) {
        this.brokerUri = brokerUri;
        this.clientId = clientId;
        this.topicFilter = topicFilter;
        this.keepAliveSeconds = keepAliveSeconds;
        this.parser = parser;
        this.ingestion = ingestion;
        this.metrics = metrics;
    }

    /**
     * Broker credentials; empty username keeps the anonymous connection of the local development
     * broker. Call before start().
     */
    public void setCredentials(String username, String password) {
        this.username = username;
        this.password = password;
    }

    /**
     * True only while the broker accepted the subscription; a connection without it consumes
     * nothing.
     */
    public boolean isSubscribed() {
        return subscribed && isConnected();
    }

    public boolean isConnected() {
        MqttAsyncClient current = client;
        return current != null && current.isConnected();
    }

    @Override
    public void start() {
        running = true;
        try {
            client = new MqttAsyncClient(brokerUri, clientId, new MemoryPersistence());
        } catch (MqttException e) {
            running = false;
            throw new IllegalStateException("Invalid MQTT configuration", e);
        }
        client.setManualAcks(true);
        client.setCallback(new Callback());
        scheduler.execute(() -> connect(1));
    }

    @Override
    public void stop() {
        running = false;
        scheduler.shutdownNow();
        MqttAsyncClient current = client;
        if (current == null) return;
        try {
            if (current.isConnected()) current.disconnect(2000).waitForCompletion(3000);
            current.close(true);
        } catch (MqttException e) {
            log.warn("MQTT shutdown was not clean: {}", e.getMessage());
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void connect(int attempt) {
        if (!running) return;
        MqttConnectionOptions options = new MqttConnectionOptions();
        options.setCleanStart(false);
        options.setSessionExpiryInterval(3600L);
        options.setAutomaticReconnect(true);
        options.setAutomaticReconnectDelay(1, MAX_RETRY_SECONDS);
        options.setKeepAliveInterval(keepAliveSeconds);
        options.setConnectionTimeout(10);
        if (!username.isEmpty()) {
            options.setUserName(username);
            options.setPassword(password.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            client.connect(
                    options,
                    null,
                    new MqttActionListener() {
                        @Override
                        public void onSuccess(IMqttToken token) {
                            log.info("MQTT connected to {}", brokerUri);
                        }

                        @Override
                        public void onFailure(IMqttToken token, Throwable error) {
                            retry(attempt, error);
                        }
                    });
        } catch (MqttException e) {
            retry(attempt, e);
        }
    }

    private void retry(int attempt, Throwable error) {
        if (!running) return;
        int delay = Math.min(MAX_RETRY_SECONDS, 1 << Math.min(attempt, 5));
        log.warn(
                "MQTT broker {} not reachable ({}); retrying in {}s",
                brokerUri,
                error.getMessage(),
                delay);
        try {
            scheduler.schedule(() -> connect(attempt + 1), delay, TimeUnit.SECONDS);
        } catch (RuntimeException rejected) {
            // scheduler already shut down
        }
    }

    private void subscribe() {
        subscribed = false;
        try {
            client.subscribe(
                    topicFilter,
                    1,
                    null,
                    new MqttActionListener() {
                        @Override
                        public void onSuccess(IMqttToken token) {
                            // A SUBACK completes the token even when the broker refused the filter
                            // (reason code >= 0x80, e.g. 0x87 not authorized).
                            int[] reasons = token.getReasonCodes();
                            log.info(
                                    "MQTT SUBACK for {}: reason codes {}",
                                    topicFilter,
                                    java.util.Arrays.toString(reasons));
                            if (reasons != null
                                    && java.util.Arrays.stream(reasons)
                                            .anyMatch(code -> code >= 0x80)) {
                                log.error(
                                        "MQTT subscription to {} refused by the broker (SUBACK reason code {})",
                                        topicFilter,
                                        reasons[0]);
                                retrySubscribe();
                                return;
                            }
                            subscribed = true;
                            log.info("MQTT subscribed to {} (QoS 1)", topicFilter);
                        }

                        @Override
                        public void onFailure(IMqttToken token, Throwable error) {
                            log.error(
                                    "MQTT subscription to {} failed: {}",
                                    topicFilter,
                                    error.getMessage());
                            retrySubscribe();
                        }
                    });
        } catch (MqttException e) {
            log.error("MQTT subscription to {} failed: {}", topicFilter, e.getMessage());
            retrySubscribe();
        }
    }

    /**
     * MQTT 5 never redelivers an unacknowledged message on the connection that received it, only
     * when the session resumes. After a processing failure the connection is therefore dropped and
     * reopened (persistent session), so the broker sends the unacknowledged message again instead
     * of it waiting until some unrelated disconnect.
     */
    private void recycleConnection() {
        if (!running || !recycling.compareAndSet(false, true)) return;
        try {
            scheduler.schedule(
                    () -> {
                        try {
                            subscribed = false;
                            client.disconnectForcibly(0, 1000, false);
                        } catch (MqttException e) {
                            log.warn(
                                    "MQTT connection could not be recycled cleanly: {}",
                                    e.getMessage());
                        } finally {
                            recycling.set(false);
                        }
                        connect(1);
                    },
                    Math.min(MAX_RETRY_SECONDS, 1 << Math.min(consecutiveFailures.get(), 5)),
                    TimeUnit.SECONDS); // 2 s, 4 s ... 30 s while failures continue
        } catch (RuntimeException rejected) {
            recycling.set(false); // scheduler already shut down
        }
    }

    private void retrySubscribe() {
        if (!running) return;
        try {
            scheduler.schedule(this::subscribe, MAX_RETRY_SECONDS, TimeUnit.SECONDS);
        } catch (RuntimeException rejected) {
            // scheduler already shut down
        }
    }

    boolean handle(String topic, byte[] payload) {
        try {
            ingestion.ingest(parser.parse(topic, payload));
            consecutiveFailures.set(0);
            return true;
        } catch (InvalidObservationException invalid) {
            metrics.count(IngestOutcome.INVALID);
            log.warn("Telemetry rejected on topic {}: {}", topic, invalid.getMessage());
            return true;
        } catch (RuntimeException failure) {
            metrics.count(IngestOutcome.ERROR);
            log.error("Telemetry processing failed on topic {}", topic, failure);
            return false;
        }
    }

    private final class Callback implements MqttCallback {
        @Override
        public void messageArrived(String topic, MqttMessage message) {
            if (!handle(topic, message.getPayload())) {
                consecutiveFailures.incrementAndGet();
                recycleConnection();
                return;
            }
            if (message.getQos() == 0) return;
            try {
                client.messageArrivedComplete(message.getId(), message.getQos());
            } catch (MqttException e) {
                log.warn("Could not acknowledge telemetry on topic {}: {}", topic, e.getMessage());
            }
        }

        @Override
        public void connectComplete(boolean reconnect, String serverUri) {
            subscribe();
        }

        @Override
        public void disconnected(MqttDisconnectResponse response) {
            subscribed = false;
            log.warn("MQTT disconnected (reason code {}); reconnecting", response.getReturnCode());
        }

        @Override
        public void mqttErrorOccurred(MqttException exception) {
            log.warn("MQTT client error: {}", exception.getMessage());
        }

        @Override
        public void deliveryComplete(IMqttToken token) {}

        @Override
        public void authPacketArrived(int reasonCode, MqttProperties properties) {}
    }
}
