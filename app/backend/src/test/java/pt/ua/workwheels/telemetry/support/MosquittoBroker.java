package pt.ua.workwheels.telemetry.support;

import java.io.IOException;
import java.net.ServerSocket;
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

/** Real Mosquitto on a fixed host port, so a stopped and restarted broker keeps the same URI. */
public final class MosquittoBroker {
    private static final String DENY_SUBSCRIBE =
            """
            {"defaultACLAccess":{"publishClientToBroker":true,"publishBrokerToClient":true,"subscribe":false,"unsubscribe":true},"clients":[],"groups":[],"roles":[]}\
            """;

    private final int port;
    private FixedHostPortGenericContainer<?> container;

    public MosquittoBroker() {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        container = build(false);
    }

    /**
     * A broker whose dynamic-security default ACL refuses every SUBSCRIBE (SUBACK reason code 0x87,
     * not authorized).
     */
    public static MosquittoBroker denyingSubscribe() {
        MosquittoBroker broker = new MosquittoBroker();
        broker.container = broker.build(true);
        return broker;
    }

    private FixedHostPortGenericContainer<?> build(boolean denySubscribe) {
        String config =
                "listener 1883\nallow_anonymous true\n"
                        + (denySubscribe
                                ? "plugin /usr/lib/mosquitto_dynamic_security.so\nplugin_opt_config_file /mosquitto/data/dynamic-security.json\n"
                                : "");
        FixedHostPortGenericContainer<?> built =
                new FixedHostPortGenericContainer<>("eclipse-mosquitto:2")
                        .withFixedExposedPort(port, 1883)
                        .withCopyToContainer(
                                Transferable.of(config), "/mosquitto/config/mosquitto.conf")
                        .waitingFor(Wait.forLogMessage(".*mosquitto version .* running.*", 1));
        if (denySubscribe)
            built.withCopyToContainer(
                    Transferable.of(DENY_SUBSCRIBE), "/mosquitto/data/dynamic-security.json");
        return built;
    }

    public MosquittoBroker start() {
        container.start();
        return this;
    }

    /**
     * Replaces the refusing broker by an ordinary one on the same port: the policy "was fixed",
     * clients reconnect.
     */
    public void restartAllowingSubscribe() {
        container.stop();
        container = build(false);
        container.start();
    }

    public void stop() {
        container.stop();
    }

    public String uri() {
        return "tcp://localhost:" + port;
    }
}
