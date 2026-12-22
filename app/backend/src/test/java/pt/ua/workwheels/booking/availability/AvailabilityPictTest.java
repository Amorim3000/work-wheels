package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import pt.ua.workwheels.booking.availability.PictScenarios.Row;

/** Every PICT row through the real search and the real booking, without a database. */
@org.junit.jupiter.api.Tag("REQ_WW-29")
class AvailabilityPictTest {
    static List<Row> valid() {
        return PictScenarios.rows(PictScenarios.VALID);
    }

    static List<Row> singleFault() {
        return PictScenarios.rows(PictScenarios.SINGLE_FAULT);
    }

    @ParameterizedTest
    @MethodSource("valid")
    void aStateWithoutFaultsIsListedAndBooked(Row row) {
        Agreement.checkValid(new InMemoryAvailabilityWorld(PictScenarios.scenario(row)), row);
    }

    @ParameterizedTest
    @MethodSource("singleFault")
    void oneFaultAloneIsEnoughToRefuse(Row row) {
        Agreement.checkSingleFault(new InMemoryAvailabilityWorld(PictScenarios.scenario(row)), row);
    }

    /** Guards against masking: the previous model had only three rows with a bookable vehicle. */
    @Test
    void theModelsKeepTheirProportionOfAcceptedAndRefusedStates() {
        assertThat(valid()).hasSize(256);
        assertThat(singleFault()).hasSize(80);
        assertThat(
                        Stream.concat(valid().stream(), singleFault().stream())
                                .map(PictScenarios::scenario)
                                .filter(s -> AvailabilityOracle.search(s).reason() == null))
                .hasSizeGreaterThanOrEqualTo(256);
    }
}
