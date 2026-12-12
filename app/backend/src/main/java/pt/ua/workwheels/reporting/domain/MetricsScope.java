package pt.ua.workwheels.reporting.domain;

import java.util.Objects;
import java.util.UUID;

/** What the figures cover. Built from the authorized caller, never from request text. */
public sealed interface MetricsScope {
    record Platform() implements MetricsScope {}

    record Organization(UUID organizationId) implements MetricsScope {
        public Organization {
            Objects.requireNonNull(organizationId, "organizationId");
        }
    }
}
