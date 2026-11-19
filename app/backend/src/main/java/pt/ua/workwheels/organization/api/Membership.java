package pt.ua.workwheels.organization.api;

import java.util.UUID;

public record Membership(String subject, UUID organizationId, UUID departmentId, String organizationName, String departmentName) {}
