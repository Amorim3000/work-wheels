package pt.ua.workwheels.organization;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.fleet.api.FleetApi;

/**
 * Loads {@link SyntheticDataset} (WW-77) for staging/demo. Opt-in (work-wheels.seed.synthetic.enabled), independent of
 * Authentik, and idempotent: every row is keyed by a fixed id or the vehicle identifier, so re-running adds nothing.
 */
@Component
@ConditionalOnProperty(name = "work-wheels.seed.synthetic.enabled", havingValue = "true")
class SyntheticDataLoader implements ApplicationRunner {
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

    void load() {
        for (var o : SyntheticDataset.ORGANIZATIONS) {
            jdbc.sql("INSERT INTO organization (id, name, kind) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(o.id(), o.name(), o.kind()).update();
        }
        for (var d : SyntheticDataset.DEPARTMENTS) {
            jdbc.sql("INSERT INTO department (id, organization_id, name) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(d.id(), d.organizationId(), d.name()).update();
        }
        var vehicles = SyntheticDataset.vehicles(SyntheticDataset.SEED);
        vehicles.forEach(v -> fleet.registerIfAbsent(v.identifier(), v.type(), v.attributes(), v.organizationId()));
        LOG.info("Synthetic data loaded ({} organizations, {} departments, {} vehicles)",
                SyntheticDataset.ORGANIZATIONS.size(), SyntheticDataset.DEPARTMENTS.size(), vehicles.size());
    }
}
