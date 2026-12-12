package pt.ua.workwheels.organization.domain;

import java.util.Collection;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Vehicle-type eligibility of a department (XD-10), stored as a deny-list (FR-010/FR-011; Reviewer
 * decision, Pending PO approval RQ-08): allowed = catalogue minus restrictions. No restriction =
 * every catalogue type; every type restricted = none. The catalogue is the fleet's, read through
 * {@code organization.api.VehicleTypeCatalogue}; this class never lists types itself.
 */
public final class Eligibility {
    private Eligibility() {}

    public static SortedSet<String> allowed(Set<String> catalogue, Set<String> restricted) {
        SortedSet<String> allowed = new TreeSet<>(catalogue);
        allowed.removeAll(restricted);
        return allowed;
    }

    /** The requested deny-list as a sorted set; an unknown or missing type is a 422 on it. */
    private static final int MAX_ECHO = 32;

    public static SortedSet<String> requireKnown(
            Set<String> catalogue, Collection<String> requested) {
        if (requested == null) {
            throw UseRulesValidationException.of(
                    "restricted", "must be a list of vehicle types (empty allows every type)");
        }
        SortedSet<String> result = new TreeSet<>();
        SortedSet<String> unknown = new TreeSet<>();
        for (String type : requested) {
            if (type == null || !catalogue.contains(type)) {
                // Echo only short names back (the column holds 32 characters); never unbounded
                // input.
                unknown.add(
                        type == null
                                ? "null"
                                : type.length() > MAX_ECHO
                                        ? type.substring(0, MAX_ECHO) + "…"
                                        : type);
            } else {
                result.add(type);
            }
        }
        if (!unknown.isEmpty()) {
            throw UseRulesValidationException.of(
                    "restricted",
                    "unknown vehicle type(s) "
                            + String.join(", ", unknown)
                            + "; known types: "
                            + String.join(", ", new TreeSet<>(catalogue)));
        }
        return result;
    }
}
