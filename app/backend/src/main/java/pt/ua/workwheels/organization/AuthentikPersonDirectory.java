package pt.ua.workwheels.organization;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.organization.api.PersonDirectory;

/**
 * Resolves names through the Authentik admin API. A name that was found is kept for the life of the
 * process (a rename shows after a restart); a failure or an unknown user is not cached, so it is
 * retried on the next request and never breaks the caller.
 */
@Component
class AuthentikPersonDirectory implements PersonDirectory {
    private static final Logger LOG = LoggerFactory.getLogger(AuthentikPersonDirectory.class);
    private final AuthentikClient authentik;
    private final Map<String, String> known = new ConcurrentHashMap<>();

    AuthentikPersonDirectory(AuthentikClient authentik) {
        this.authentik = authentik;
    }

    @Override
    public Map<String, String> displayNames(Collection<String> subjects) {
        Map<String, String> names = new LinkedHashMap<>();
        for (String subject : subjects) {
            String name = known.get(subject);
            if (name == null) {
                name = lookup(subject).orElse(null);
            }
            if (name != null) {
                known.put(subject, name);
                names.put(subject, name);
            }
        }
        return names;
    }

    private Optional<String> lookup(String subject) {
        try {
            return authentik.displayName(subject);
        } catch (RuntimeException e) {
            LOG.warn("Could not read the display name of a member: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
