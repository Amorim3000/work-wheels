package pt.ua.workwheels.organization;

import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.organization.api.ClientOrganization;
import pt.ua.workwheels.organization.api.DepartmentQuotaRule;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;
import pt.ua.workwheels.organization.web.Conflict;

/** Minimal organization persistence for provisioning; full management belongs to US01/US02. */
@Service
public class Organizations implements ClientDirectory {
    public record OrganizationView(UUID id, String name, String kind, UUID defaultDepartmentId) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final UseRulesProvisioning useRules;

    Organizations(JdbcClient jdbc, TransactionTemplate tx, UseRulesProvisioning useRules) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.useRules = useRules;
    }

    @Transactional
    public OrganizationView createClient(String name) {
        UUID id = UUID.randomUUID();
        UUID department = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO organization (id, name, kind) VALUES (?, ?, 'CLIENT')")
                    .params(id, name.strip())
                    .update();
        } catch (DuplicateKeyException e) {
            throw new Conflict("ORGANIZATION_EXISTS");
        }
        // WW-23 initial-quota rule: quota = F; a new organization has no vehicle yet, so F = 0
        // (XD-07).
        jdbc.sql(
                        "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, 'General', true, ?)")
                .params(department, id, DepartmentQuotaRule.initialQuota(0))
                .update();
        // WW-23: the Table 3.1 default rules, in the same transaction (T009).
        useRules.ensureDefaultRules(id);
        return new OrganizationView(id, name.strip(), "CLIENT", department);
    }

    private static final String SELECT =
            """
            SELECT o.id, o.name, o.kind, (SELECT d.id FROM department d WHERE d.organization_id = o.id AND d.is_default) AS dept
            FROM organization o
            WHERE (CAST(:only AS uuid) IS NULL OR o.id = CAST(:only AS uuid)) AND (NOT :clientsOnly OR o.kind = 'CLIENT')
            ORDER BY o.name\
            """;

    // A transaction, so the caller's tenant scope applies (row-level security since WW-22).
    @Transactional(readOnly = true)
    public List<OrganizationView> list(UUID onlyOrganization) {
        return query(onlyOrganization, false);
    }

    /**
     * What an ADMIN needs to invite client managers: the client organizations only, never the
     * operator.
     */
    public List<OrganizationView> listClients() {
        // ADMIN has no tenant scope (ADR 0016): bounded system-scope read no. 3 of research R6,
        // reached only through the ADMIN route rule, read-only, client organizations only.
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The client list opens its own system-scope read");
        }
        return TenantContext.system(() -> tx.execute(status -> query(null, true)));
    }

    /**
     * {@link ClientDirectory}: the same list as {@link #listClients}, without the department.
     *
     * <p>Inside a transaction it reads in the caller's transaction and tenant scope, as on {@code
     * main}: the fleet dashboard (WW-26) reads the clients and the vehicles in one REPEATABLE READ
     * transaction (W26-F-12), and a separate transaction would read the client list from a second
     * snapshot. Row-level security still applies: an operator-scoped caller sees every client, an
     * organization-scoped caller only its own. Outside a transaction it is the ADMIN system-scope
     * read of {@link #listClients}.
     */
    @Override
    public List<ClientOrganization> clients() {
        List<OrganizationView> rows =
                TransactionSynchronizationManager.isActualTransactionActive()
                        ? query(null, true)
                        : listClients();
        return rows.stream().map(o -> new ClientOrganization(o.id(), o.name())).toList();
    }

    private List<OrganizationView> query(UUID only, boolean clientsOnly) {
        return jdbc.sql(SELECT)
                .param("only", only, java.sql.Types.OTHER)
                .param("clientsOnly", clientsOnly)
                .query((rs, n) ->
                        new OrganizationView(
                                rs.getObject("id", UUID.class),
                                rs.getString("name"),
                                rs.getString("kind"),
                                rs.getObject("dept", UUID.class)))
                .list();
    }

    // A transaction, so the caller's tenant scope applies (row-level security since WW-22).
    @Transactional(readOnly = true)
    public java.util.Optional<OrganizationView> find(UUID id) {
        return list(id).stream().findFirst();
    }

    // A transaction, so the caller's tenant scope applies (row-level security since WW-22).
    @Transactional(readOnly = true)
    public boolean departmentBelongsTo(UUID departmentId, UUID organizationId) {
        return jdbc.sql("SELECT count(*) FROM department WHERE id = ? AND organization_id = ?")
                        .params(departmentId, organizationId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    // A transaction, so the caller's tenant scope applies (row-level security since WW-22).
    @Transactional(readOnly = true)
    public UUID operatorOrganization() {
        return jdbc.sql("SELECT id FROM organization WHERE kind = 'OPERATOR' ORDER BY name LIMIT 1")
                .query(UUID.class)
                .single();
    }
}
