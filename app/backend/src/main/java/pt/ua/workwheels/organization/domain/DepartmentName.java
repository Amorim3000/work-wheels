package pt.ua.workwheels.organization.domain;

import java.util.Optional;

/**
 * DEC-14 (Engineering recommendation): a department name is trimmed and holds 1 to 120 characters
 * (Unicode code points, not bytes). Uniqueness ignoring case is the database's unique index on
 * {@code (organization_id, lower(name))}.
 */
public final class DepartmentName {
    public static final int MAX_LENGTH = 120;

    private DepartmentName() {}

    /** The stored form, or empty when the name is missing, blank or too long. */
    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String name = raw.strip();
        int length = name.codePointCount(0, name.length());
        return length == 0 || length > MAX_LENGTH ? Optional.empty() : Optional.of(name);
    }
}
