package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Decisions W26-D3 (threshold) and W26-D4 (does an inactive available vehicle count). */
class ShortagePolicyTest {
    private static VehicleFacts vehicle(String state, boolean active) {
        return new VehicleFacts("ELECTRIC_BIKE", state, active, null);
    }

    @ParameterizedTest
    @CsvSource({"0,true", "1,false", "2,false"})
    void w26D3ByDefaultOnlyAClientWithNoAvailableVehicleIsShort(long available, boolean short_) {
        assertThat(ShortagePolicy.defaults().isShortage(available)).isEqualTo(short_);
    }

    @ParameterizedTest
    @CsvSource({"0,true", "1,true", "2,false"})
    void w26D3TheThresholdIsInclusive(long available, boolean short_) {
        assertThat(new ShortagePolicy(1, false).isShortage(available)).isEqualTo(short_);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -10})
    void w26D3ANegativeThresholdIsRefusedAtStartup(int threshold) {
        assertThatThrownBy(() -> new ShortagePolicy(threshold, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "AVAILABLE,true,true",
        "AVAILABLE,false,true",
        "RESERVED,true,false",
        "IN_USE,true,false",
        "MAINTENANCE,true,false",
        "RETIRED,true,false"
    })
    void w26D4ByDefaultAvailableMeansTheAvailableStateWhateverTheActiveFlag(
            String state, boolean active, boolean counts) {
        assertThat(ShortagePolicy.defaults().countsAsAvailable(vehicle(state, active)))
                .isEqualTo(counts);
    }

    @ParameterizedTest
    @CsvSource({
        "AVAILABLE,true,true",
        "AVAILABLE,false,false",
        "RESERVED,true,false",
        "RETIRED,false,false"
    })
    void w26D4WhenRequiredOnlyAnActiveAvailableVehicleCounts(
            String state, boolean active, boolean counts) {
        assertThat(new ShortagePolicy(0, true).countsAsAvailable(vehicle(state, active)))
                .isEqualTo(counts);
    }
}
