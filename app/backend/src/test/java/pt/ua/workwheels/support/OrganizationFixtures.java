package pt.ua.workwheels.support;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * WW-22 fixtures written through SQL in the explicit system scope (the organization tables have
 * row-level security). Synthetic names only; every call creates fresh ids.
 */
public final class OrganizationFixtures {
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    public OrganizationFixtures(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public record Org(UUID id, UUID defaultDepartment) {}

    public <T> T system(Supplier<T> work) {
        return TenantContext.system(() -> tx.execute(status -> work.get()));
    }

    public Org client(String name) {
        UUID id = UUID.randomUUID();
        UUID dept = UUID.randomUUID();
        system(() -> {
            jdbc.sql("INSERT INTO organization (id, name, kind) VALUES (?, ?, 'CLIENT')")
                    .params(id, name + " " + id)
                    .update();
            jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, 'General', true, 0)")
                    .params(dept, id)
                    .update();
            return null;
        });
        return new Org(id, dept);
    }

    public UUID department(UUID organization, String name) {
        UUID id = UUID.randomUUID();
        system(() ->
                jdbc.sql(
                                "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, false, 0)")
                        .params(id, organization, name)
                        .update());
        return id;
    }

    /** An ACTIVE account holding these roles in the organization, all in one department. */
    public String member(UUID organization, UUID department, Role... roles) {
        return member("sub-" + UUID.randomUUID(), organization, department, roles);
    }

    /** The same, for a chosen subject (the token's {@code sub}). */
    public String member(String subject, UUID organization, UUID department, Role... roles) {
        system(() -> {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(subject).update();
            for (Role role : roles) {
                jdbc.sql(
                                "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, ?, ?, ?)")
                        .params(subject, role.name(), organization, department)
                        .update();
            }
            return null;
        });
        return subject;
    }

    /** An ACTIVE account that holds only ADMIN (no organization). */
    public String admin(String subject) {
        system(() -> {
            jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(subject).update();
            jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                    .param(subject)
                    .update();
            return null;
        });
        return subject;
    }

    /** One more role for an account; ADMIN has no organization, the others join the account's. */
    public void addRole(String subject, Role role) {
        system(() ->
                role == Role.ADMIN
                        ? jdbc.sql("INSERT INTO membership (subject, role) VALUES (?, 'ADMIN')")
                                .param(subject)
                                .update()
                        : jdbc.sql(
                                        "INSERT INTO membership (subject, role, organization_id, department_id)"
                                                + " SELECT subject, ?, organization_id, department_id FROM membership WHERE subject = ? AND organization_id IS NOT NULL LIMIT 1")
                                .params(role.name(), subject)
                                .update());
    }

    public void deactivate(String subject) {
        system(() ->
                jdbc.sql(
                                "UPDATE account SET status = 'DEACTIVATED', deactivated_at = now() WHERE subject = ?")
                        .param(subject)
                        .update());
    }

    /** Persisted rows of one subject, read across organizations: "ROLE:department" sorted. */
    public List<String> rows(String subject) {
        return system(() ->
                jdbc.sql(
                                "SELECT role || ':' || coalesce(department_id::text, '-') FROM membership WHERE subject = ? ORDER BY role")
                        .param(subject)
                        .query(String.class)
                        .list());
    }
}
