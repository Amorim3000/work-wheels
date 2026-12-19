package pt.ua.workwheels.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import org.apache.catalina.Context;
import org.apache.catalina.session.StandardSession;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

/**
 * The sessions of the running Tomcat. A test makes one idle by moving its last-access time into the
 * past; whether it is still valid stays the container's decision, with the configured timeout.
 */
public final class ContainerSessions {
    private final WebServerApplicationContext server;

    public ContainerSessions(WebServerApplicationContext server) {
        this.server = server;
    }

    private StandardSession find(String id) {
        try {
            Context context =
                    (Context)
                            ((TomcatWebServer) server.getWebServer())
                                    .getTomcat()
                                    .getHost()
                                    .findChildren()[0];
            return (StandardSession) context.getManager().findSession(id);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Duration idleLimit(String id) {
        return Duration.ofSeconds(find(id).getMaxInactiveInterval());
    }

    public Duration idle(String id) {
        return Duration.ofMillis(find(id).getIdleTimeInternal());
    }

    /**
     * Tomcat writes the last-access time once more after the previous answer has left, so the
     * change counts only when it stays.
     */
    public void idleFor(String id, Duration idle) {
        StandardSession session = find(id);
        int stable = 0;
        for (int attempt = 0; attempt < 100 && stable < 4; attempt++) {
            if (session.getIdleTimeInternal() < idle.toMillis()) {
                session.setCreationTime(System.currentTimeMillis() - idle.toMillis());
                stable = 0;
            } else {
                stable++;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        if (stable < 4) {
            throw new IllegalStateException("The session did not stay idle");
        }
    }
}
