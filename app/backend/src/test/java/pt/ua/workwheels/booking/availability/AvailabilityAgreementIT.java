package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.RandomGenerator;
import net.jqwik.api.sessions.JqwikSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.PictScenarios.Row;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * FR-017 and SC-003 on the real system: the same PICT rows, and generated states, through {@code
 * GET /api/v1/availability} and {@code POST /api/v1/bookings} with PostgreSQL and row-level
 * security.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class
})
@org.junit.jupiter.api.Tag("REQ_WW-29")
class AvailabilityAgreementIT {
    private static final int GENERATED_STATES = 150;
    private static final long SEED = 20261216;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    static List<Row> valid() {
        return PictScenarios.rows(PictScenarios.VALID);
    }

    static List<Row> singleFault() {
        return PictScenarios.rows(PictScenarios.SINGLE_FAULT);
    }

    private PostgresAvailabilityWorld world(AvailabilityScenario scenario) {
        return new PostgresAvailabilityWorld(mvc, jdbc, tx, scenario);
    }

    @ParameterizedTest
    @MethodSource("valid")
    void aStateWithoutFaultsIsListedAndBooked(Row row) {
        Agreement.checkValid(world(PictScenarios.scenario(row)), row);
    }

    @ParameterizedTest
    @MethodSource("singleFault")
    void oneFaultAloneIsEnoughToRefuse(Row row) {
        Agreement.checkSingleFault(world(PictScenarios.scenario(row)), row);
    }

    @Test
    void generatedStatesAgreeWithTheOracleAndWithTheBooking() {
        List<AvailabilityScenario> states = new ArrayList<>();
        JqwikSession.run(() -> {
            Random random = new Random(SEED);
            RandomGenerator<AvailabilityScenario> any =
                    ScenarioArbitraries.scenarios().generator(1_000, false);
            RandomGenerator<AvailabilityScenario> contended =
                    ScenarioArbitraries.contended().generator(1_000, false);
            for (int i = 0; i < GENERATED_STATES; i++) {
                states.add((i % 2 == 0 ? any : contended).next(random).value());
            }
        });
        int suggested = 0;
        for (int i = 0; i < states.size(); i++) {
            AvailabilityScenario state = states.get(i);
            try {
                if (Agreement.check(world(state), state).nextFreeStart() != null) {
                    suggested++;
                }
            } catch (AssertionError e) {
                throw new AssertionError("state " + i + " of seed " + SEED + ": " + state, e);
            }
        }
        assertThat(suggested).as("states with a next free start").isGreaterThan(30);
    }
}
