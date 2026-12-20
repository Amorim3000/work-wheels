package pt.ua.workwheels.reporting.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.ua.workwheels.booking.support.TripITSupport;

/**
 * Review of 20 Dec (#179): without configuration, trip recording starts when the trip table was
 * created in this database (V24), never earlier.
 */
class TripsRecordedSinceIT extends TripITSupport {
    @Autowired JdbcClient database;

    @Test
    void theDefaultIsTheInstantTheTripTableMigrationRan() {
        Instant installed =
                database.sql("SELECT installed_on FROM flyway_schema_history WHERE version = '24'")
                        .query(Timestamp.class)
                        .single()
                        .toInstant();

        Instant since = ReportingConfiguration.tripTableInstalledAt(database).get();

        assertThat(since).isEqualTo(installed).isBeforeOrEqualTo(Instant.now());
    }
}
