package pt.ua.workwheels.api;

import java.util.List;
import java.util.UUID;

public record MeResponse(
        String subject, String name, String email, List<String> roles, Organization organization) {
    public record Organization(UUID id, String name, UUID departmentId, String departmentName) {}
}
