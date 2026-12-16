package pt.ua.workwheels.seed;

import java.util.HexFormat;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.DepartmentQuotaRule;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;

/**
 * Loads {@link SyntheticDataset} (WW-77; real hubs since WW-105, profile
 * synthetic-inventory-100-hubs) for staging/demo. A database already loaded with the older
 * synthetic-inventory-100 profile is refused (its vehicles carry a hub label attribute and no hub):
 * load the new profile into a fresh or explicitly reset database; nothing is deleted or overwritten
 * automatically. Lives in a composition package, outside organization and fleet, and reaches fleet
 * only through fleet.api (XD-16). Opt-in (work-wheels.seed.synthetic.enabled), independent of
 * Authentik, and idempotent: every row is keyed by a fixed id or the vehicle identifier, so
 * re-running adds nothing. Existing rows are never overwritten: an organization or department whose
 * id exists with other content, or a vehicle registered into another organization, aborts the load,
 * and the whole load is one transaction, so an aborted load writes nothing. Operational state a
 * user may change (hub capacities, a vehicle's current hub or active flag) is not checked. Single
 * backend instance assumed at startup (the deployment overlay runs one).
 */
@Component
@ConditionalOnProperty(name = "work-wheels.seed.synthetic.enabled", havingValue = "true")
public class SyntheticDataLoader implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(SyntheticDataLoader.class);
    private final JdbcClient jdbc;
    private final FleetApi fleet;
    private final TransactionTemplate tx;
    private final HubOccupancy occupancy;
    private final UseRulesProvisioning useRules;

    SyntheticDataLoader(
            JdbcClient jdbc,
            FleetApi fleet,
            TransactionTemplate tx,
            HubOccupancy occupancy,
            UseRulesProvisioning useRules) {
        this.jdbc = jdbc;
        this.fleet = fleet;
        this.tx = tx;
        this.occupancy = occupancy;
        this.useRules = useRules;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /**
     * One transaction in the system scope: a refusal anywhere (an organization, department, hub or
     * vehicle that holds other content) rolls back everything this run wrote, so a refused database
     * is left exactly as it was found.
     */
    public void load() {
        var vehicles = SyntheticDataset.vehicles(SyntheticDataset.SEED);
        TenantContext.system(() ->
                tx.execute(status -> {
                    loadIn(vehicles);
                    return null;
                }));
        LOG.info("Synthetic data loaded: {}", manifest(vehicles));
    }

    private void loadIn(java.util.List<SyntheticDataset.VehicleSpec> vehicles) {
        for (var o : SyntheticDataset.ORGANIZATIONS) {
            jdbc.sql(
                            "INSERT INTO organization (id, name, kind) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(o.id(), o.name(), o.kind())
                    .update();
            requireRow(
                    "organization " + o.id(),
                    "SELECT count(*) FROM organization WHERE id = ? AND name = ? AND kind = ?",
                    o.id(),
                    o.name(),
                    o.kind());
            if ("CLIENT".equals(o.kind())) {
                // WW-23 default rules in the same transaction; rules a client manager changed are
                // operational settings, kept and never compared.
                useRules.ensureDefaultRules(o.id());
            }
        }
        // Hubs before vehicles (FR-019): each placement goes through the BR11 check. BR23 is not
        // checked per vehicle (the seed allocates directly), so it is checked once after loading.
        // Identity is id, organization, name, location and coordinates; physical capacity (hub API)
        // and rule capacity (WW-23) are operational settings a user may change legitimately.
        for (var h : SyntheticDataset.HUBS) {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(
                            h.id(),
                            h.organizationId(),
                            h.name(),
                            h.location(),
                            h.latitude(),
                            h.longitude(),
                            h.physicalCapacity())
                    .update();
            requireRow(
                    "hub " + h.id(),
                    "SELECT count(*) FROM hub WHERE id = ? AND organization_id = ? AND name = ?"
                            + " AND location = ? AND latitude = ? AND longitude = ?",
                    h.id(),
                    h.organizationId(),
                    h.name(),
                    h.location(),
                    h.latitude(),
                    h.longitude());
        }
        vehicles.forEach(v ->
                fleet.registerIfAbsent(
                        v.identifier(), v.type(), v.attributes(), v.organizationId(), v.hubId()));
        // Departments after vehicles: WW-23's initial-quota rule gives a new department quota = F,
        // the organization's allocated vehicles now. The quota is not identity: a client manager
        // changes it (WW-23), so an existing department is never compared on it.
        for (var d : SyntheticDataset.DEPARTMENTS) {
            jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(
                            d.id(),
                            d.organizationId(),
                            d.name(),
                            d.isDefault(),
                            DepartmentQuotaRule.initialQuota(
                                    occupancy.vehiclesAllocatedTo(d.organizationId())))
                    .update();
            // Also fails closed when ON CONFLICT swallowed a second default for the organization
            // (V8's one-default-per-organization index): the row is then absent or differs.
            requireRow(
                    "department " + d.id(),
                    "SELECT count(*) FROM department WHERE id = ? AND organization_id = ? AND name = ? AND is_default = ?",
                    d.id(),
                    d.organizationId(),
                    d.name(),
                    d.isDefault());
        }
        requireBr23();
    }

    /**
     * Fails closed: a fixed id that already holds different content is somebody's data, not ours to
     * adopt.
     */
    private void requireRow(String what, String sql, Object... params) {
        if (jdbc.sql(sql).params(params).query(Long.class).single() != 1) {
            throw new IllegalStateException(
                    "Synthetic seed refused: " + what + " exists with different content");
        }
    }

    /**
     * Profile manifest (expected counts and a checksum of the generated vehicles) written to the
     * startup log.
     */
    static String manifest(java.util.List<SyntheticDataset.VehicleSpec> vehicles) {
        String digest;
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            digest =
                    HexFormat.of()
                            .formatHex(
                                    md.digest(
                                            vehicles.stream()
                                                    .map(SyntheticDataset.VehicleSpec::toString)
                                                    .collect(Collectors.joining("\n"))
                                                    .getBytes(
                                                            java.nio.charset.StandardCharsets
                                                                    .UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        return "profile="
                + SyntheticDataset.PROFILE
                + " seed="
                + SyntheticDataset.SEED
                + " organizations="
                + SyntheticDataset.ORGANIZATIONS.size()
                + " departments="
                + SyntheticDataset.DEPARTMENTS.size()
                + " hubs="
                + SyntheticDataset.HUBS.size()
                + " vehicles="
                + vehicles.size()
                + " sha256="
                + digest;
    }

    /**
     * BR23 (C >= F) on every seeded client organization, over all its vehicles. The 0.75 margin is
     * a warning, not a rule: it is a property of the dataset (SyntheticDatasetTest), and vehicles
     * added later by users must not stop the application from starting.
     */
    private void requireBr23() {
        for (UUID org :
                SyntheticDataset.HUBS.stream()
                        .map(SyntheticDataset.HubSpec::organizationId)
                        .distinct()
                        .toList()) {
            long[] cf =
                    jdbc.sql(
                                    "SELECT (SELECT coalesce(sum(coalesce(rule_capacity, physical_capacity)), 0) FROM hub WHERE organization_id = ?),"
                                            + " (SELECT count(*) FROM vehicle WHERE organization_id = ?)")
                            .params(org, org)
                            .query((rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)})
                            .single();
            if (cf[0] < cf[1]) {
                throw new IllegalStateException(
                        "Organization "
                                + org
                                + " would break BR23: "
                                + cf[0]
                                + " places for "
                                + cf[1]
                                + " vehicles");
            }
        }
    }
}
