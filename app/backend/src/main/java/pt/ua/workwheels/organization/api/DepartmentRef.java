package pt.ua.workwheels.organization.api;

import java.util.UUID;

/** A department of one organization (WW-22, contracts/organization-api.md §1). */
public record DepartmentRef(UUID id, UUID organizationId, String name, boolean isDefault) {}
