package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.domain.AlertKind;
import pt.ua.workwheels.telemetry.domain.AlertRules;
import pt.ua.workwheels.telemetry.domain.AlertRules.Thresholds;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * WW-28 AC6 rules with the default thresholds (W28-D3, approved 20 Dec): a drop of at least 15
 * points in less than 10 minutes, any movement, and nothing while the vehicle is in a trip.
 * Expected values are written out by hand, not computed with the rule.
 */
class AlertRulesTest {
    private static final Instant T0 = Instant.parse("2026-12-19T10:00:00Z");
    private static final GeoPosition HERE = at("40.630000", "-8.650000");
    private static final Thresholds PROPOSED = Thresholds.proposed();

    private static GeoPosition at(String lat, String lon) {
        return new GeoPosition(new BigDecimal(lat), new BigDecimal(lon));
    }

    private static VehicleObservation reading(Instant when, int battery, GeoPosition where) {
        return new VehicleObservation("WW-1", when, battery, "hub", true, List.of(), where);
    }

    private static List<AlertKind> kinds(
            VehicleObservation before, VehicleObservation after, boolean inTrip) {
        return AlertRules.detect(before, after, inTrip, PROPOSED).stream()
                .map(AlertRules.Raised::kind)
                .toList();
    }

    @Test
    void theProposedThresholdsAreFifteenPointsTenMinutesAndAnyMovement() {
        assertThat(PROPOSED).isEqualTo(new Thresholds(15, Duration.ofMinutes(10), 0));
    }

    @Test
    void aDropOfExactlyFifteenPointsJustInsideTheWindowRaisesAnAlert() {
        var before = reading(T0, 80, HERE);
        var after = reading(T0.plus(Duration.ofMinutes(10)).minusSeconds(1), 65, HERE);
        List<AlertRules.Raised> raised = AlertRules.detect(before, after, false, PROPOSED);
        assertThat(raised)
                .extracting(AlertRules.Raised::kind)
                .containsExactly(AlertKind.BATTERY_DROP);
        assertThat(raised.getFirst().detail())
                .isEqualTo("Battery fell from 80% to 65% in 9 min with no trip");
    }

    @Test
    void fourteenPointsOrAGapOfTenMinutesRaiseNothing() {
        assertThat(kinds(reading(T0, 80, HERE), reading(T0.plusSeconds(10), 66, HERE), false))
                .isEmpty();
        assertThat(
                        kinds(
                                reading(T0, 80, HERE),
                                reading(T0.plus(Duration.ofMinutes(10)), 10, HERE),
                                false))
                .isEmpty();
    }

    @Test
    void aRisingBatteryRaisesNothing() {
        assertThat(kinds(reading(T0, 40, HERE), reading(T0.plusSeconds(10), 90, HERE), false))
                .isEmpty();
    }

    @Test
    void anyMovementWithNoTripRaisesAnAlertWithTheDistance() {
        // 0.001 degree of latitude is about 111 m.
        var after = reading(T0.plusSeconds(10), 80, at("40.631000", "-8.650000"));
        List<AlertRules.Raised> raised =
                AlertRules.detect(reading(T0, 80, HERE), after, false, PROPOSED);
        assertThat(raised)
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.kind()).isEqualTo(AlertKind.MOVEMENT_WITHOUT_TRIP);
                    assertThat(r.detail()).isEqualTo("Moved about 111 m with no trip");
                });
        // The smallest step the contract can express (1e-6 degree, about 0.1 m) also counts
        // (W28-D4).
        assertThat(
                        kinds(
                                reading(T0, 80, HERE),
                                reading(T0.plusSeconds(10), 80, at("40.630001", "-8.650000")),
                                false))
                .containsExactly(AlertKind.MOVEMENT_WITHOUT_TRIP);
    }

    @Test
    void aMinimumDistanceIgnoresSmallerMoves() {
        var tolerant = new Thresholds(15, Duration.ofMinutes(10), 150);
        var after = reading(T0.plusSeconds(10), 80, at("40.631000", "-8.650000"));
        assertThat(AlertRules.detect(reading(T0, 80, HERE), after, false, tolerant)).isEmpty();
    }

    @Test
    void noFixOnEitherSideIsNotMovement() {
        assertThat(kinds(reading(T0, 80, null), reading(T0.plusSeconds(10), 80, HERE), false))
                .isEmpty();
        assertThat(kinds(reading(T0, 80, HERE), reading(T0.plusSeconds(10), 80, null), false))
                .isEmpty();
    }

    @Test
    void bothAlertsCanComeFromOneReading() {
        var after = reading(T0.plusSeconds(30), 50, at("40.631000", "-8.650000"));
        assertThat(kinds(reading(T0, 80, HERE), after, false))
                .containsExactly(AlertKind.BATTERY_DROP, AlertKind.MOVEMENT_WITHOUT_TRIP);
    }

    @Test
    void theFirstReadingOrAnOlderOrEqualOneRaisesNothing() {
        assertThat(AlertRules.detect(null, reading(T0, 10, HERE), false, PROPOSED)).isEmpty();
        assertThat(kinds(reading(T0, 80, HERE), reading(T0, 10, at("41.0", "-8.0")), false))
                .isEmpty();
        assertThat(
                        kinds(
                                reading(T0, 80, HERE),
                                reading(T0.minusSeconds(5), 10, at("41.0", "-8.0")),
                                false))
                .isEmpty();
    }

    @Test
    void theDistanceIsAboutOneHundredElevenKilometresPerDegreeOfLatitude() {
        assertThat(AlertRules.distanceMeters(at("40.0", "-8.0"), at("41.0", "-8.0")))
                .isCloseTo(111_195, within(50.0));
    }

    @Test
    void invalidThresholdsAreRejected() {
        assertThatThrownBy(() -> new Thresholds(0, Duration.ofMinutes(1), 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Thresholds(15, Duration.ZERO, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Thresholds(15, Duration.ofMinutes(1), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** A vehicle in a trip never raises an alert, whatever the readings (AC6: "without a trip"). */
    @Property
    void nothingIsRaisedDuringATrip(
            @ForAll @IntRange(min = 0, max = 100) int before,
            @ForAll @IntRange(min = 0, max = 100) int after,
            @ForAll @IntRange(min = 1, max = 3600) int seconds,
            @ForAll @IntRange(min = -5000, max = 5000) int micro) {
        var moved = at("40.63", "-8.65").latitude().add(BigDecimal.valueOf(micro, 6));
        var a = reading(T0, before, HERE);
        var b = reading(T0.plusSeconds(seconds), after, new GeoPosition(moved, HERE.longitude()));
        assertThat(AlertRules.detect(a, b, true, PROPOSED)).isEmpty();
    }
}
