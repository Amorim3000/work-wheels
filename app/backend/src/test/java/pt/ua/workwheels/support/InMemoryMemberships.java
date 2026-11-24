package pt.ua.workwheels.support;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;


public class InMemoryMemberships implements MembershipService {
    private static final UUID HOSPITAL_DA_RIA = UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");
    private static final UUID REHABILITATION = UUID.fromString("ae36cc61-2211-4e75-8d55-e313d68bec3e");
    private static final UUID FACILITIES = UUID.fromString("57dca3b8-ffd4-4304-bf1c-a8b09789dfb1");
    private static final UUID WORK_WHEELS = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    private final Map<String, Membership> memberships = Map.of(
            "marta.oliveira", new Membership("marta.oliveira", Role.EMPLOYEE, HOSPITAL_DA_RIA, REHABILITATION, "Hospital da Ria", "Rehabilitation"),
            "rui.tavares", new Membership("rui.tavares", Role.CLIENT_MANAGER, HOSPITAL_DA_RIA, FACILITIES, "Hospital da Ria", "Mobility & Facilities"),
            "ines.duarte", new Membership("ines.duarte", Role.FLEET_MANAGER, WORK_WHEELS, OPERATIONS, "Work Wheels", "Fleet Operations"),
            "carlos.mendes", new Membership("carlos.mendes", Role.TECHNICIAN, WORK_WHEELS, OPERATIONS, "Work Wheels", "Field Service"));

    @Override
    public Optional<Membership> findBySubject(String subject) {
        return Optional.ofNullable(memberships.get(subject));
    }

    @Override
    public Membership requireMembership(String subject, UUID organizationId) {
        Membership membership = findBySubject(subject)
                .orElseThrow(() -> new AccessDeniedException("No local membership exists for the authenticated subject"));
        if (!membership.organizationId().equals(organizationId)) {
            throw new AccessDeniedException("The authenticated subject does not belong to the requested organization");
        }
        return membership;
    }
}
