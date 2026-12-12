package pt.ua.workwheels.organization.api;

import java.util.Collection;
import java.util.Map;

/**
 * Display names of identities. Authentik owns names (the local database keeps only the immutable
 * subject), so this is best effort: a subject whose name cannot be found is simply absent from the
 * answer and the caller shows the subject instead.
 */
public interface PersonDirectory {
    /** Subject to display name, only for the subjects that could be resolved. */
    Map<String, String> displayNames(Collection<String> subjects);
}
