package pt.ua.workwheels.organization.adapter.persistence;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.organization.api.AvailabilityTargets;

/**
 * Reads {@code use_rules.availability_target_percent} (V28) in the caller's transaction and scope.
 */
@Repository
class JdbcAvailabilityTargets implements AvailabilityTargets {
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
}
