package pt.ua.workwheels.organization.api;

import java.util.UUID;

/**
 * Initializes the WW-23 data of a new client organization: its rules row at the {@link
 * RuleDefaults}. Every writer of a client organization (organization creation, seeds) calls it in
 * the same transaction ({@code Propagation.MANDATORY}). Idempotent: an existing row, possibly
 * changed by its client manager, is never overwritten.
 */
public interface UseRulesProvisioning {
    void ensureDefaultRules(UUID organizationId);
}
