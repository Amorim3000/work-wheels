package pt.ua.workwheels.telemetry.support;

import java.io.IOException;
import java.net.ServerSocket;
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

/** Real Mosquitto on a fixed host port, so a stopped and restarted broker keeps the same URI. */
public final class MosquittoBroker {
    private final int port;
    private final FixedHostPortGenericContainer<?> container;

    public MosquittoBroker() {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        container = new FixedHostPortGenericContainer<>("eclipse-mosquitto:2")
                .withFixedExposedPort(port, 1883)
                .withCopyToContainer(Transferable.of("listener 1883\nallow_anonymous true\n"), "/mosquitto/config/mosquitto.conf")
                .waitingFor(Wait.forLogMessage(".*mosquitto version .* running.*", 1));
    }

    public MosquittoBroker start() {
        container.start();
        return this;
    }

    public void stop() {
        container.stop();
    }

    public String uri() {
        return "tcp://localhost:" + port;
    }
}
