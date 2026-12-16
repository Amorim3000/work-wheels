package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.telemetry.api.GeoPosition;

/** WW-28, R-4: a GPS fix, its bounds and the precision that decides "same position". */
class GeoPositionTest {
    private static GeoPosition at(String latitude, String longitude) {
        return new GeoPosition(new BigDecimal(latitude), new BigDecimal(longitude));
    }

    @ParameterizedTest
    @CsvSource({"90, 180", "-90, -180", "0, 0", "40.6303, -8.6575"})
    void acceptsTheBoundsInclusive(String latitude, String longitude) {
        assertThat(at(latitude, longitude).latitude()).isEqualByComparingTo(latitude);
    }

    @ParameterizedTest
    @CsvSource({"90.000001, 0", "-90.000001, 0", "0, 180.000001", "0, -180.000001"})
    void refusesAnythingBeyondTheBounds(String latitude, String longitude) {
        assertThatThrownBy(() -> at(latitude, longitude))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void roundsToSixDecimalsSoJitterBelowTenCentimetresIsTheSamePosition() {
        assertThat(at("40.63030004", "-8.65750004")).isEqualTo(at("40.6303", "-8.6575"));
        assertThat(at("40.6303", "-8.6575")).isNotEqualTo(at("40.630301", "-8.6575"));
    }

    @Test
    void aValueThatRoundsOntoTheBoundIsAccepted() {
        assertThat(at("90.0000004", "0").latitude()).isEqualByComparingTo("90");
    }

    @Test
    void bothCoordinatesAreRequired() {
        assertThatThrownBy(() -> new GeoPosition(null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GeoPosition(BigDecimal.ONE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
