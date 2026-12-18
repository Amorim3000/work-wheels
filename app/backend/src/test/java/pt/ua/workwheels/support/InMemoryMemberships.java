package pt.ua.workwheels.support;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

public class InMemoryMemberships implements MembershipService {
    private static final UUID HOSPITAL_DA_RIA =
            UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");
    private static final UUID REHABILITATION =
            UUID.fromString("ae36cc61-2211-4e75-8d55-e313d68bec3e");
    private static final UUID FACILITIES = UUID.fromString("57dca3b8-ffd4-4304-bf1c-a8b09789dfb1");
    private static final UUID WORK_WHEELS = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    /**
     * A person who holds two roles, each explicitly assigned: a fleet manager who is also the
     * client manager of Hospital da Ria.
     */
    public static final String FLEET_AND_CLIENT_MANAGER = "dual.manager";

    /**
     * A technician of a client organization: the system never creates one today, but the picker and
     * the assignment must refuse it anyway.
     */
    public static final String CLIENT_TECHNICIAN = "client.technician";

    /**
     * A client manager of Hospital da Ria who is also an employee there: the two memberships carry
     * different departments.
     */
    public static final String CLIENT_MANAGER_AND_EMPLOYEE = "dual.client";

    private final Map<String, List<Membership>> memberships =
            Map.of(
                    "marta.oliveira",
                    List.of(
                            new Membership(
                                    "marta.oliveira",
                                    Role.EMPLOYEE,
                                    HOSPITAL_DA_RIA,
                                    REHABILITATION,
                                    "Hospital da Ria",
                                    "Rehabilitation")),
                    "rui.tavares",
                    List.of(
                            new Membership(
                                    "rui.tavares",
                                    Role.CLIENT_MANAGER,
                                    HOSPITAL_DA_RIA,
                                    FACILITIES,
                                    "Hospital da Ria",
                                    "Mobility & Facilities")),
                    "ines.duarte",
                    List.of(
                            new Membership(
                                    "ines.duarte",
                                    Role.FLEET_MANAGER,
                                    WORK_WHEELS,
                                    OPERATIONS,
                                    "Work Wheels",
                                    "Fleet Operations")),
                    "carlos.mendes",
                    List.of(
                            new Membership(
                                    "carlos.mendes",
                                    Role.TECHNICIAN,
                                    WORK_WHEELS,
                                    OPERATIONS,
                                    "Work Wheels",
                                    "Field Service")),
                    "bruno.sousa",
                    List.of(
                            new Membership(
                                    "bruno.sousa",
                                    Role.TECHNICIAN,
                                    WORK_WHEELS,
                                    OPERATIONS,
                                    "Work Wheels",
                                    "Field Service")),
                    CLIENT_TECHNICIAN,
                    List.of(
                            new Membership(
                                    CLIENT_TECHNICIAN,
                                    Role.TECHNICIAN,
                                    HOSPITAL_DA_RIA,
                                    FACILITIES,
                                    "Hospital da Ria",
                                    "Mobility & Facilities")),
                    FLEET_AND_CLIENT_MANAGER,
                    List.of(
                            new Membership(
                                    FLEET_AND_CLIENT_MANAGER,
                                    Role.FLEET_MANAGER,
                                    WORK_WHEELS,
                                    OPERATIONS,
                                    "Work Wheels",
                                    "Fleet Operations"),
                            new Membership(
                                    FLEET_AND_CLIENT_MANAGER,
                                    Role.CLIENT_MANAGER,
                                    HOSPITAL_DA_RIA,
                                    FACILITIES,
                                    "Hospital da Ria",
                                    "Mobility & Facilities")),
                    CLIENT_MANAGER_AND_EMPLOYEE,
                    List.of(
                            new Membership(
                                    CLIENT_MANAGER_AND_EMPLOYEE,
                                    Role.CLIENT_MANAGER,
                                    HOSPITAL_DA_RIA,
                                    FACILITIES,
                                    "Hospital da Ria",
                                    "Mobility & Facilities"),
                            new Membership(
                                    CLIENT_MANAGER_AND_EMPLOYEE,
                                    Role.EMPLOYEE,
                                    HOSPITAL_DA_RIA,
                                    REHABILITATION,
                                    "Hospital da Ria",
                                    "Rehabilitation")));

    @Override
    public List<Membership> findBySubject(String subject) {
        return memberships.getOrDefault(subject, List.of());
    }

    /** The fixed personas are all active. */
    @Override
    public boolean isDeactivated(String subject) {
        return false;
    }

    @Override
    public List<Membership> findByRole(Role role) {
        return memberships.values().stream()
                .flatMap(List::stream)
                .filter(m -> m.role() == role)
                .toList();
    }

    @Override
    public List<Membership> findOperatorMembersByRole(Role role) {
        return findByRole(role).stream()
                .filter(m -> WORK_WHEELS.equals(m.organizationId()))
                .toList();
    }

    @Override
    public Membership requireMembership(String subject, UUID organizationId) {
        List<Membership> held = findBySubject(subject);
        if (held.isEmpty()) {
            throw new AccessDeniedException(
                    "No local membership exists for the authenticated subject");
        }
        return held.stream()
                .filter(m -> m.organizationId().equals(organizationId))
                .findFirst()
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "The authenticated subject does not belong to the requested organization"));
    }
}
