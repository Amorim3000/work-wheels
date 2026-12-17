package pt.ua.workwheels.support;

import java.util.List;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleEntity;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleJpaRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.PersonDirectory;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * Test fixtures for WW-25. Fixtures act in the explicit operator scope (row-level security is
 * fail-closed without a scope). Vehicle allocation (US01) and booking (US10) do not exist yet, so
 * tests put a vehicle into a state or an organization by writing the row through the real
 * repository, never by mocking the service.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FleetTestConfiguration {
    /**
     * Synthetic second client organization: LocalMembershipService only has one client manager
     * (Hospital da Ria).
     */
    public static final String OTHER_CLIENT_MANAGER = "joana.reis";

    public static final UUID OTHER_ORGANIZATION =
            UUID.fromString("0d4e5b0c-7f0e-4c53-9d6a-5d1c3c8a7f11");

    /**
     * A signed test identity (not proof of Authentik) for the client manager of the other
     * organization.
     */
    public static String otherClientManagerToken() {
        return TestTokens.token(OTHER_CLIENT_MANAGER, "work-wheels-client-manager");
    }

    /** A client manager with a valid token but no local membership. */
    public static String clientManagerWithoutMembershipToken() {
        return TestTokens.token("nobody.example", "work-wheels-client-manager");
    }

    /**
     * A client manager whose membership carries no organization: must be denied, never treated as
     * "all organizations".
     */
    public static final String ORGLESS_CLIENT_MANAGER = "orgless.example";

    public static String orglessClientManagerToken() {
        return TestTokens.token(ORGLESS_CLIENT_MANAGER, "work-wheels-client-manager");
    }

    /**
     * WW-105 acceptance: client personas of organizations created per scenario. Synthetic subjects
     * only; a subject registered here takes precedence over the fixed ones.
     */
    public static final java.util.Map<String, List<Membership>> SCENARIO_MEMBERSHIPS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * WW-22: subjects with this prefix are resolved by the real JDBC membership service, so their
     * scenarios run against the database, its row-level security and the real role intersection.
     */
    public static final String DATABASE_SUBJECT_PREFIX = "db-";

    @Bean
    @Primary
    MembershipService membershipsWithOtherClient(
            org.springframework.beans.factory.ObjectProvider<
                            pt.ua.workwheels.organization.JdbcMembershipService>
                    databaseProvider) {
        // Lazy: the tenant filter is built while Tomcat starts, before the database is ready.
        java.util.function.Supplier<pt.ua.workwheels.organization.JdbcMembershipService> database =
                databaseProvider::getObject;
        InMemoryMemberships local = new InMemoryMemberships();
        return new MembershipService() {
            @Override
            public List<Membership> findBySubject(String subject) {
                if (subject.startsWith(DATABASE_SUBJECT_PREFIX)) {
                    return database.get().findBySubject(subject);
                }
                List<Membership> scenario = SCENARIO_MEMBERSHIPS.get(subject);
                if (scenario != null) {
                    return scenario;
                }
                if (OTHER_CLIENT_MANAGER.equals(subject)) {
                    return List.of(
                            new Membership(
                                    subject,
                                    Role.CLIENT_MANAGER,
                                    OTHER_ORGANIZATION,
                                    UUID.fromString("5c3b2a10-1111-4222-8333-444455556666"),
                                    "Clinica de Aveiro",
                                    "Facilities"));
                }
                if (ORGLESS_CLIENT_MANAGER.equals(subject)) {
                    return List.of(
                            new Membership(subject, Role.CLIENT_MANAGER, null, null, null, null));
                }
                return local.findBySubject(subject);
            }

            /** As the JDBC service does from Authentik's admin group (WW-117 admin view). */
            @Override
            public java.util.Optional<Membership> provisionAdmin(String subject) {
                return java.util.Optional.of(
                        new Membership(subject, Role.ADMIN, null, null, null, null));
            }

            @Override
            public List<Membership> findByRole(Role role) {
                return local.findByRole(role);
            }

            @Override
            public List<Membership> findOperatorMembersByRole(Role role) {
                return local.findOperatorMembersByRole(role);
            }

            @Override
            public Membership requireMembership(String subject, UUID organizationId) {
                if (subject.startsWith(DATABASE_SUBJECT_PREFIX)) {
                    return database.get().requireMembership(subject, organizationId);
                }
                return local.requireMembership(subject, organizationId);
            }

            @Override
            public boolean isDeactivated(String subject) {
                return subject.startsWith(DATABASE_SUBJECT_PREFIX)
                        ? database.get().isDeactivated(subject)
                        : local.isDeactivated(subject);
            }

            @Override
            public java.util.Optional<Membership> bindInvitation(
                    String subject, String invitationId, String role, String email) {
                if (subject.startsWith(DATABASE_SUBJECT_PREFIX)) {
                    return database.get().bindInvitation(subject, invitationId, role, email);
                }
                return MembershipService.super.bindInvitation(subject, invitationId, role, email);
            }
        };
    }

    /** Names for the demonstration technicians; Authentik is not part of the integration tests. */
    @Bean
    @Primary
    PersonDirectory personDirectory() {
        return subjects ->
                subjects.stream()
                        .filter("carlos.mendes"::equals)
                        .collect(java.util.stream.Collectors.toMap(s -> s, s -> "Carlos Mendes"));
    }

    @Bean
    VehicleFixtures vehicleFixtures(VehicleJpaRepository repository) {
        return new VehicleFixtures(repository);
    }

    public static class VehicleFixtures {
        private final VehicleJpaRepository repository;

        VehicleFixtures(VehicleJpaRepository repository) {
            this.repository = repository;
        }

        public void allocate(String identifier, UUID organizationId) {
            TenantContext.system(() -> {
                VehicleEntity entity = repository.findByIdentifier(identifier).orElseThrow();
                entity.setOrganizationId(organizationId);
                return repository.saveAndFlush(entity);
            });
        }

        public void setActive(String identifier, boolean active) {
            TenantContext.system(() -> {
                VehicleEntity entity = repository.findByIdentifier(identifier).orElseThrow();
                entity.setActive(active);
                return repository.saveAndFlush(entity);
            });
        }

        public void setState(String identifier, String state) {
            TenantContext.system(() -> {
                VehicleEntity entity = repository.findByIdentifier(identifier).orElseThrow();
                entity.setState(state);
                return repository.saveAndFlush(entity);
            });
        }

        /** A fresh query: what is really stored, independent of any HTTP response. */
        public VehicleEntity stored(String identifier) {
            return TenantContext.system(
                    () -> repository.findByIdentifier(identifier).orElseThrow());
        }

        public long count(String identifier) {
            return TenantContext.system(repository::findAll).stream()
                    .filter(v -> v.getIdentifier().equalsIgnoreCase(identifier))
                    .count();
        }
    }
}
