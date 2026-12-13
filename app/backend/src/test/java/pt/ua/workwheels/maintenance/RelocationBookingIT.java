package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.maintenance.RelocationFixture.Answer;
import pt.ua.workwheels.maintenance.api.VehicleBookingsQuery;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.LifecycleITSupport;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-33 as a consumer of {@link VehicleBookingsQuery}, with a source controlled by the test. It
 * shows what the start does with each answer; it is not evidence for FR-008 or FR-009, which need
 * the real booking module (WW-30).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    RelocationBookingIT.Source.class
})
class RelocationBookingIT extends LifecycleITSupport {
    static final Set<UUID> BOOKED = ConcurrentHashMap.newKeySet();
    static final Set<UUID> UNAVAILABLE = ConcurrentHashMap.newKeySet();

    @TestConfiguration(proxyBeanMethods = false)
    static class Source {
        @Bean
        VehicleBookingsQuery bookings() {
            return vehicle -> {
                if (UNAVAILABLE.contains(vehicle)) {
                    throw new IllegalStateException("booking source down (test)");
                }
                return BOOKED.contains(vehicle);
            };
        }
    }

    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private RelocationFixture f;

    @BeforeEach
    void twoHubs() {
        f = new RelocationFixture(mvc, jdbc, tx);
    }

    /** The vehicle is already written when bookings are read: the refusal rolls that back. */
    @Test
    void anUnfinishedBookingRefusesTheStartAndRollsEverythingBack() {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        BOOKED.add(bike);
        var before = f.row(bike);

        Answer refused = f.start(ticket);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo("VEHICLE_HAS_BOOKINGS");
        assertThat(f.row(bike)).isEqualTo(before);
        assertThat(f.history(ticket)).containsExactly("OPENED", "ASSIGNED");

        BOOKED.remove(bike);
        assertThat(f.start(ticket).status()).isEqualTo(200);
    }

    /**
     * The start must read the bookings after it holds the vehicle row, or a booking committed while
     * it waited would be missed.
     */
    @Test
    void aBookingCommittedWhileTheStartWaitsForTheVehicleIsSeen() throws Exception {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        Call start =
                () ->
                        send(
                                put(RelocationFixture.MINE + "/" + ticket + "/status"),
                                f.carlos,
                                "{\"status\":\"IN_PROGRESS\",\"version\":1}");

        var responses =
                whileHolding(
                        () ->
                                holder.queryForList(
                                        "SELECT id FROM vehicle WHERE id = ? FOR UPDATE", bike),
                        List.of(start),
                        () -> BOOKED.add(bike));

        assertThat(read(responses.getFirst(), "$.code")).isEqualTo("VEHICLE_HAS_BOOKINGS");
        assertThat(f.row(bike).hub()).isEqualTo(f.north);
    }

    /** A source that cannot answer is not an absent one: the start fails and nothing changes. */
    @Test
    void aBookingSourceThatFailsNeverLetsTheVehicleLeave() {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        UNAVAILABLE.add(bike);
        var before = f.row(bike);

        int status;
        try {
            status = f.start(ticket).status();
        } catch (IllegalStateException propagatedByMockMvc) {
            status = 500;
        }

        assertThat(status).isEqualTo(500);
        assertThat(f.row(bike)).isEqualTo(before);
        assertThat(f.ticketStatus(ticket)).isEqualTo("ASSIGNED");
    }
}
