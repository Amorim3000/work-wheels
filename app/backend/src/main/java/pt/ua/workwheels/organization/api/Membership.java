package pt.ua.workwheels.organization.api;

import java.util.UUID;

/**
 * The locally provisioned identity: the only source of business roles (token claims are checked
 * against it).
 */
public record Membership(
        String subject,
        Role role,
        UUID organizationId,
        UUID departmentId,
        String organizationName,
        String departmentName) {}
