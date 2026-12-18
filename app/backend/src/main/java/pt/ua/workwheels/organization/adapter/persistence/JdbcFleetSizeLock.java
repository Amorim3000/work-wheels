package pt.ua.workwheels.organization.adapter.persistence;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.FleetSizeLock;

@Repository
class JdbcFleetSizeLock implements FleetSizeLock {
    private final JdbcClient jdbc;

    JdbcFleetSizeLock(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForFleetSizeChange(UUID organizationId) {
        jdbc.sql("SELECT id FROM organization WHERE id = ? FOR UPDATE")
                .param(organizationId)
                .query(UUID.class)
                .list(); // no row, nothing to lock: F is only checked for existing ones
    }
}
