package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingValidationException;
import pt.ua.workwheels.booking.application.SearchAvailability;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Reading;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;

/** What the search decides before it looks at vehicles, and what it does when a fact is missing. */
class SearchDecisionTest {
    private static final String IN_ONE_HOUR = "2026-12-14T10:00:00Z";

    private final InMemoryAvailabilityWorld world =
            new InMemoryAvailabilityWorld(
                    new AvailabilityScenario(
                            Rules.DEFAULT,
                            5,
                            List.of(
                                    Bike.at(Place.REQUESTED, "EB-1")
                                            .withReading(Reading.of(80, 50))),
                            List.of(),
                            Request.at(60, 30)));

    private SearchAvailability.Result search(String hubId, String start, String duration) {
        return world.search(hubId, "ELECTRIC_BIKE", start, duration);
    }

    private String here() {
        return world.hubIds.get(Place.REQUESTED).toString();
    }

    private static Map<String, String> fields(BookingValidationException error) {
        Map<String, String> fields = new TreeMap<>();
        error.fields().forEach(f -> fields.put(f.field(), f.message()));
        assertThat(fields).as("one message per field").hasSameSizeAs(error.fields());
        return fields;
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {
                // start, duration, fields in error, code
                "yesterday, x, durationMinutes+hubId+start, VALIDATION_FAILED",
                "2026-12-14T10:00:00Z, 121, durationMinutes+hubId, VALIDATION_FAILED",
                "yesterday, 121, durationMinutes+hubId+start, VALIDATION_FAILED",
                "2026-12-14T08:59:59Z, 0, durationMinutes+hubId+start, VALIDATION_FAILED",
                "2026-12-14T08:59:59Z, x, durationMinutes+hubId+start, VALIDATION_FAILED",
                "2026-12-14T09:04:59Z, 0, durationMinutes+hubId+start, VALIDATION_FAILED",
                "2027-01-13T09:00:01Z, 0, durationMinutes+hubId+start, VALIDATION_FAILED",
                "2026-12-14T10:00:00Z, 0, durationMinutes+hubId, VALIDATION_FAILED",
                "-, -, durationMinutes+hubId+start, VALIDATION_FAILED"
            })
    void everyWrongFieldIsReportedOnce(String start, String duration, String fields, String code) {
        var error =
                catchThrowableOfType(
                        BookingValidationException.class, () -> search("bad", start, duration));
        assertThat(error.code()).isEqualTo(code);
        assertThat(String.join("+", fields(error).keySet())).isEqualTo(fields);
    }

    @ParameterizedTest
    @CsvSource({
        "2026-12-14T09:00:00Z, true",
        "2026-12-14T08:59:59.999999Z, false",
        "2026-12-14T09:05:00Z, true",
        "2026-12-14T09:04:59.999999Z, false",
        "2026-12-14T09:00:00.000001Z, false",
        "2027-01-13T09:00:00Z, true",
        "2027-01-13T09:00:00.000001Z, false"
    })
    void theStartIsNowOrBetweenFiveMinutesAndThirtyDays(String start, boolean accepted) {
        if (accepted) {
            assertThat(search(here(), start, "30").vehicles()).hasSize(1);
        } else {
            var error =
                    catchThrowableOfType(
                            BookingValidationException.class, () -> search(here(), start, "30"));
            assertThat(fields(error)).containsOnlyKeys("start");
        }
    }

    @Test
    void onlyATooLongDurationHasItsOwnCode() {
        assertThat(search(here(), IN_ONE_HOUR, "120").vehicles()).hasSize(1);
        var error =
                catchThrowableOfType(
                        BookingValidationException.class, () -> search(here(), IN_ONE_HOUR, "121"));
        assertThat(error.code()).isEqualTo("MAX_DURATION");
        assertThat(fields(error)).containsOnlyKeys("durationMinutes");
    }

    @Test
    void aForeignHubIsAsUnknownAsAnIdThatDoesNotExist() {
        for (UUID hub : List.of(world.hubIds.get(Place.FOREIGN), UUID.randomUUID())) {
            assertThatThrownBy(() -> search(hub.toString(), IN_ONE_HOUR, "30"))
                    .isInstanceOf(BookingNotFoundException.class)
                    .hasMessage("Hub not found");
        }
    }

    @Test
    void aCallerWithoutADepartmentIsRefusedBeforeValidation() {
        world.department = Optional.empty();
        assertThatThrownBy(() -> search("bad", "bad", "bad"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingRulesAreAnErrorAndNotAFreePass() {
        world.rules = organization -> Optional.empty();
        assertThatThrownBy(() -> search(here(), IN_ONE_HOUR, "30"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aDepartmentWithoutQuotaInformationGetsNoVehicle() {
        world.quota = department -> Optional.empty();
        var result = search(here(), IN_ONE_HOUR, "30");
        assertThat(result.reason()).isEqualTo("QUOTA_EXCEEDED");
        assertThat(result.vehicles()).isEmpty();
        assertThat(result.alternatives().nextFreeStart()).isNull();
    }

    @Test
    void aFailedFleetReadIsAnErrorAndNotAnEmptyList() {
        world.onFleetRead =
                () -> {
                    throw new IllegalStateException("fleet read failed");
                };
        assertThatThrownBy(() -> search(here(), IN_ONE_HOUR, "30"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("fleet read failed");
    }

    @Test
    void aFullQuotaIsDecidedWithoutReadingVehicles() {
        world.quota = department -> Optional.empty();
        int[] reads = {0};
        world.onFleetRead = () -> reads[0]++;
        search(here(), IN_ONE_HOUR, "30");
        assertThat(reads[0]).as("only the next start reads them").isLessThanOrEqualTo(1);
        assertThat(world.telemetryReads).isZero();
    }

    /** C-12: the reading is 50 s old at first; one second later it no longer counts. */
    @Test
    void aReadingGoesStaleBetweenTwoSearches() {
        assertThat(world.search(Request.now(30)).bikes()).containsExactly(new Listed("EB-1", 80));
        world.clock.advance(Duration.ofSeconds(1));
        assertThat(search(here(), "now", "30").reason()).isEqualTo("NO_VEHICLE_AVAILABLE");
        var later = search(here(), IN_ONE_HOUR, "30").vehicles();
        assertThat(later).hasSize(1);
        assertThat(later.getFirst().batteryUnknown()).isTrue();
        assertThat(later.getFirst().batteryObservedAt())
                .isEqualTo(AvailabilityScenario.NOW.minusSeconds(50));
    }

    @Test
    void theTelemetryOfVehiclesAtOtherHubsIsNotRead() {
        UUID here = world.vehicles.getFirst().id();
        for (int i = 0; i < 3; i++) {
            world.add(
                    Bike.at(Place.NEAR, "EB-N" + i),
                    InMemoryAvailabilityWorld.OWN_ORGANIZATION,
                    world.hubIds.get(Place.NEAR),
                    false);
        }
        search(here(), "now", "30");
        assertThat(world.telemetryAsked).containsExactly(here);
    }
}
