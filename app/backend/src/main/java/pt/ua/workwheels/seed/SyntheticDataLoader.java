package pt.ua.workwheels.seed;

import java.util.HexFormat;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.fleet.api.FleetApi;

/**
 * Loads {@link SyntheticDataset} (WW-77) for staging/demo. Opt-in
 * (work-wheels.seed.synthetic.enabled), independent of Authentik, and idempotent: every row is
 * keyed by a fixed id or the vehicle identifier, so re-running adds nothing. Existing rows are
 * never overwritten: an organization or department whose id exists with other content, or a vehicle
 * owned by another organization, aborts the load. Single backend instance assumed at startup (the
 * deployment overlay runs one).
 */
@Component
@ConditionalOnProperty(name = "work-wheels.seed.synthetic.enabled", havingValue = "true")
public class SyntheticDataLoader implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(SyntheticDataLoader.class);
    private final JdbcClient jdbc;
    private final FleetApi fleet;

    SyntheticDataLoader(JdbcClient jdbc, FleetApi fleet) {
        this.jdbc = jdbc;
        this.fleet = fleet;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    public void load() {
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
        }
        for (var d : SyntheticDataset.DEPARTMENTS) {
            jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(d.id(), d.organizationId(), d.name(), d.isDefault())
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
        var vehicles = SyntheticDataset.vehicles(SyntheticDataset.SEED);
        vehicles.forEach(v ->
                fleet.registerIfAbsent(
                        v.identifier(), v.type(), v.attributes(), v.organizationId()));
        LOG.info("Synthetic data loaded: {}", manifest(vehicles));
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
        return "profile=synthetic-inventory-100 seed="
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
}
