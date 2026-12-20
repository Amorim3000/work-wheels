package pt.ua.workwheels.organization.adapter.persistence;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.organization.api.AvailabilityTargets;
import pt.ua.workwheels.organization.application.AvailabilityTargetStore;

/**
 * Reads and, for the operator (WW-90 Q-06), changes {@code use_rules.availability_target_percent}
 * (V28) in the caller's transaction and scope.
 */
@Repository
class JdbcAvailabilityTargets implements AvailabilityTargets, AvailabilityTargetStore {
    private final JdbcClient jdbc;

    JdbcAvailabilityTargets(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BigDecimal> targetPercentOf(UUID organizationId) {
        return jdbc.sql(
                        "SELECT availability_target_percent FROM use_rules WHERE organization_id = ?")
                .param(organizationId)
                .query((rs, n) -> Optional.ofNullable(rs.getBigDecimal(1)))
                .optional()
                .flatMap(target -> target);
    }

    @Override
    public Optional<Target> find(UUID organizationId) {
        return jdbc.sql(
                        "SELECT availability_target_percent FROM use_rules WHERE organization_id = ?")
                .param(organizationId)
                .query((rs, n) -> new Target(organizationId, rs.getBigDecimal(1)))
                .optional();
    }

    @Override
    public boolean change(UUID organizationId, BigDecimal targetPercent) {
        return jdbc.sql(
                                "UPDATE use_rules SET availability_target_percent = ? WHERE organization_id = ?")
                        .params(targetPercent, organizationId)
                        .update()
                == 1;
    }
}
