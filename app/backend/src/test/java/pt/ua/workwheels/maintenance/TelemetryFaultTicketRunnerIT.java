package pt.ua.workwheels.maintenance;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.adapter.persistence.JdbcFaultOutbox;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;
import pt.ua.workwheels.telemetry.support.TelemetryFixtures;

/**
 * WW-28: with the job switched on (the production default), a waiting fault becomes a ticket with
 * no test calling the job.
 */
@SpringBootTest(
        properties = {
            "work-wheels.maintenance.telemetry-tickets=true",
            "work-wheels.maintenance.telemetry-ticket-interval=PT0.2S"
        })
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TelemetryFaultTicketRunnerIT {
    @Autowired JdbcFaultOutbox outbox;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void theBackgroundJobOpensTheTicketOfAWaitingFault() {
        VehicleRef v = new VehicleRef(UUID.randomUUID(), "W28-RUN-" + UUID.randomUUID());
        TelemetryFixtures.insertVehicle(tx, jdbc, v);

        outbox.record(
                v.id(),
                "hub-001",
                Instant.now(),
                List.of(new FaultCatalog.Entry("E20", "BATTERY", true)),
                Instant.now());

        await().atMost(Duration.ofSeconds(15)).until(() -> tickets(v) == 1);
    }

    private long tickets(VehicleRef v) {
        return TenantContext.system(() ->
                tx.execute(s ->
                        jdbc.sql(
                                        "SELECT count(*) FROM maintenance_ticket WHERE vehicle_id = :v AND fault_category = 'BATTERY'")
                                .param("v", v.id())
                                .query(Long.class)
                                .single()));
    }
}
