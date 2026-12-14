package pt.ua.workwheels.organization;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.DepartmentQuotaRule;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;

/**
 * The operator organization is required configuration (migration V4); this seed adds only synthetic
 * data. Development/E2E only (work-wheels.seed.enabled): relates the synthetic Authentik personas
 * to two client organizations plus the operator, keyed by each user's immutable Authentik UUID.
 * Idempotent; never enabled in production.
 */
@Component
@ConditionalOnProperty(name = "work-wheels.seed.enabled", havingValue = "true")
class DevSeeder implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(DevSeeder.class);
    static final UUID WORK_WHEELS = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
    static final UUID FIELD_SERVICE = UUID.fromString("0a5b6f0e-3a0c-4b0f-8f55-2c3d6b2f7a01");
    static final UUID HOSPITAL = UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");
    static final UUID REHABILITATION = UUID.fromString("ae36cc61-2211-4e75-8d55-e313d68bec3e");
    static final UUID FACILITIES = UUID.fromString("57dca3b8-ffd4-4304-bf1c-a8b09789dfb1");
    static final UUID UNIVERSITY = UUID.fromString("7d2f4c9e-5b1a-4f6e-9c3d-1e8a0b7c4d22");
    static final UUID CAMPUS = UUID.fromString("3e9c1a77-6d54-4b0a-8a2f-5f7b9c0d1e33");

    private record Persona(String username, String role, UUID organization, UUID department) {}

    private static final List<Persona> PERSONAS =
            List.of(
                    new Persona("ines.duarte", "FLEET_MANAGER", WORK_WHEELS, OPERATIONS),
                    new Persona("carlos.mendes", "TECHNICIAN", WORK_WHEELS, FIELD_SERVICE),
                    new Persona("platform.admin", "ADMIN", null, null),
                    // WW-86 / #108: one person with both roles (operator account, so ADMIN fits).
                    new Persona("ops.admin", "FLEET_MANAGER", WORK_WHEELS, OPERATIONS),
                    new Persona("ops.admin", "ADMIN", null, null),
                    new Persona("rui.tavares", "CLIENT_MANAGER", HOSPITAL, FACILITIES),
                    new Persona("marta.oliveira", "EMPLOYEE", HOSPITAL, REHABILITATION),
                    new Persona("ex.employee", "EMPLOYEE", HOSPITAL, REHABILITATION),
                    new Persona("sofia.lima", "CLIENT_MANAGER", UNIVERSITY, CAMPUS),
                    new Persona("tiago.reis", "EMPLOYEE", UNIVERSITY, CAMPUS));

    private final JdbcClient jdbc;
    private final AuthentikClient authentik;
    private final HubOccupancy occupancy;
    private final TransactionTemplate tx;
    private final UseRulesProvisioning useRules;

    DevSeeder(
            JdbcClient jdbc,
            AuthentikClient authentik,
            HubOccupancy occupancy,
            TransactionTemplate tx,
            UseRulesProvisioning useRules) {
        this.jdbc = jdbc;
        this.authentik = authentik;
        this.occupancy = occupancy;
        this.tx = tx;
        this.useRules = useRules;
    }

    /**
     * A seed has no caller: every write runs in the explicit system scope (the organization tables
     * have row-level security since WW-22).
     */
    @Override
    public void run(ApplicationArguments args) {
        org(HOSPITAL, "Hospital da Ria", "CLIENT");
        org(UNIVERSITY, "Universidade de Aveiro", "CLIENT");
        dept(REHABILITATION, HOSPITAL, "Rehabilitation", false);
        dept(FACILITIES, HOSPITAL, "Mobility & Facilities", true);
        dept(CAMPUS, UNIVERSITY, "Campus Mobility", true);
        for (Persona persona : PERSONAS) {
            try {
                authentik
                        .userUuid(persona.username())
                        .ifPresentOrElse(
                                sub ->
                                        TenantContext.system(() ->
                                                tx.execute(status -> {
                                                    jdbc.sql(
                                                                    "INSERT INTO account (subject) VALUES (?) ON CONFLICT (subject) DO NOTHING")
                                                            .param(sub)
                                                            .update();
                                                    jdbc.sql(
                                                                    """
                                                                    INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, ?, ?, ?)
                                                                    ON CONFLICT (subject, role) DO NOTHING\
                                                                    """)
                                                            .params(
                                                                    sub,
                                                                    persona.role(),
                                                                    persona.organization(),
                                                                    persona.department())
                                                            .update();
                                                    return null;
                                                })),
                                () ->
                                        LOG.warn(
                                                "Seed persona {} does not exist in Authentik",
                                                persona.username()));
            } catch (RuntimeException e) {
                LOG.warn("Could not seed persona {}: {}", persona.username(), e.getMessage());
            }
        }
        LOG.info("Development seed applied ({} personas)", PERSONAS.size());
    }

    void org(UUID id, String name, String kind) {
        // One system-scope transaction: the organization (WW-22 RLS) and, for a client, its WW-23
        // default rules; a row a client manager already changed is kept.
        TenantContext.system(() ->
                tx.execute(status -> {
                    jdbc.sql(
                                    "INSERT INTO organization (id, name, kind) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                            .params(id, name, kind)
                            .update();
                    if ("CLIENT".equals(kind)) {
                        useRules.ensureDefaultRules(id);
                    }
                    return null;
                }));
    }

    /**
     * The default department is where an invited client manager lands; one per organization (V8).
     */
    private void dept(UUID id, UUID org, String name, boolean isDefault) {
        // WW-23 initial-quota rule: quota = F of the organization now. F is read across
        // organizations (vehicle has row-level security), in the explicit system scope of a seed.
        TenantContext.system(() ->
                tx.execute(status ->
                        jdbc.sql(
                                        "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                                .params(
                                        id,
                                        org,
                                        name,
                                        isDefault,
                                        DepartmentQuotaRule.initialQuota(
                                                occupancy.vehiclesAllocatedTo(org)))
                                .update()));
    }
}
