package pt.ua.workwheels.organization;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import pt.ua.workwheels.organization.api.PersonDirectory;

/**
 * Resolves names through the Authentik admin API. A name that was found is kept for the life of the
 * process (a rename shows after a restart). A failure or an unknown user is remembered for a short
 * time, so a slow or unreachable Authentik is not asked once per technician on every request; it is
 * asked again afterwards. Neither case ever breaks the caller.
 */
@Component
class AuthentikPersonDirectory implements PersonDirectory {
    private static final Logger LOG = LoggerFactory.getLogger(AuthentikPersonDirectory.class);
    static final Duration RETRY_AFTER = Duration.ofSeconds(60);
    private final AuthentikClient authentik;
    private final Clock clock;
    private final Map<String, String> known = new ConcurrentHashMap<>();
    private final Map<String, Instant> missingUntil = new ConcurrentHashMap<>();
    private volatile Instant unreachableUntil = Instant.MIN;

    AuthentikPersonDirectory(AuthentikClient authentik, Clock clock) {
        this.authentik = authentik;
        this.clock = clock;
    }

    @Override
    public Map<String, String> displayNames(Collection<String> subjects) {
        Map<String, String> names = new LinkedHashMap<>();
        boolean unreachable = clock.instant().isBefore(unreachableUntil);
        for (String subject : subjects) {
            String name = known.get(subject);
            if (name == null && !unreachable && !recentlyMissing(subject)) {
                try {
                    name = authentik.displayName(subject).orElse(null);
                } catch (HttpClientErrorException refused) {
                    // A 4xx is about this subject only (for example "telemetry", which is not a
                    // user's UUID, rejected with 400): it has no name, and Authentik is not down.
                    LOG.debug("No display name for {}: {}", subject, refused.getStatusCode());
                } catch (RuntimeException e) {
                    // One timeout per call is enough: the others are not asked while it is down.
                    LOG.warn("Could not read the display name of a member: {}", e.getMessage());
                    unreachable = true;
                    unreachableUntil = clock.instant().plus(RETRY_AFTER);
                }
                if (name == null) {
                    missingUntil.put(subject, clock.instant().plus(RETRY_AFTER));
                }
            }
            if (name != null) {
                known.put(subject, name);
                names.put(subject, name);
            }
        }
        return names;
    }

    private boolean recentlyMissing(String subject) {
        Instant until = missingUntil.get(subject);
        return until != null && clock.instant().isBefore(until);
    }
}
