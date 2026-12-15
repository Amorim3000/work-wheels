package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Field rules of a hub (FR-001, FR-003; contracts/hubs-rest-api.md "Field rules"). */
class HubTest {
    private static final UUID ORG = UUID.randomUUID();

    private static BigDecimal d(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static Hub register(String name, String location, String lat, String lon, String cap) {
        return Hub.register(ORG, null, name, location, d(lat), d(lon), d(cap));
    }

    private static HubValidationException invalid(
            String name, String location, String lat, String lon, String cap) {
        return catchThrowableOfType(
                HubValidationException.class, () -> register(name, location, lat, lon, cap));
    }

    @Test
    void aValidHubIsTrimmedAndHasNoRuleCapacity() {
        Hub hub = register("  North  ", " Gate 1 ", "40.630312", "-8.657512", "25");

        assertThat(hub.name()).isEqualTo("North");
        assertThat(hub.location()).isEqualTo("Gate 1");
        assertThat(hub.organizationId()).isEqualTo(ORG);
        assertThat(hub.physicalCapacity()).isEqualTo(25);
        assertThat(hub.ruleCapacity()).isNull();
        assertThat(hub.effectiveCapacity()).isEqualTo(25);
        assertThat(hub.id()).isNotNull();
    }

    @ParameterizedTest(name = "lat {0}, lon {1}, capacity {2}")
    @CsvSource({
        "0, 0, 1",
        "-90, -180, 2",
        "90, 180, 3",
        "40.630312, -8.657512, 6",
        "1, 1, 2147483647"
    })
    void boundaryValuesAreAccepted(String lat, String lon, String cap) {
        assertThat(register("Hub", "Gate", lat, lon, cap).physicalCapacity())
                .isEqualTo(Integer.parseInt(cap));
    }

    @ParameterizedTest(name = "{5}: name={0} location={1} lat={2} lon={3} cap={4}")
    @CsvSource(
            nullValues = "(missing)",
            value = {
                "'', Gate, 40.63, -8.65, 10, name",
                "'   ', Gate, 40.63, -8.65, 10, name",
                "(missing), Gate, 40.63, -8.65, 10, name",
                "North, '', 40.63, -8.65, 10, location",
                "North, (missing), 40.63, -8.65, 10, location",
                "North, Gate, 40.63, -8.65, 0, physicalCapacity",
                "North, Gate, 40.63, -8.65, -1, physicalCapacity",
                "North, Gate, 40.63, -8.65, 2147483648, physicalCapacity",
                "North, Gate, 40.63, -8.65, 1.5, physicalCapacity",
                "North, Gate, 40.63, -8.65, (missing), physicalCapacity",
                "North, Gate, 90.000001, -8.65, 10, latitude",
                "North, Gate, -90.000001, -8.65, 10, latitude",
                "North, Gate, (missing), -8.65, 10, latitude",
                "North, Gate, 40.6303121, -8.65, 10, latitude",
                "North, Gate, 40.63, 180.000001, 10, longitude",
                "North, Gate, 40.63, -180.000001, 10, longitude",
                "North, Gate, 40.63, (missing), 10, longitude",
                "North, Gate, 40.63, -8.6575121, 10, longitude"
            })
    void eachInvalidFieldIsReported(
            String name, String location, String lat, String lon, String cap, String field) {
        assertThat(invalid(name, location, lat, lon, cap).fields())
                .extracting(FieldError::field)
                .containsExactly(field);
    }

    @Test
    void lengthLimitsAreInclusive() {
        assertThat(register("n".repeat(120), "l".repeat(200), "1", "1", "1")).isNotNull();
        assertThat(invalid("n".repeat(121), "Gate", "1", "1", "1").fields())
                .extracting(FieldError::field)
                .containsExactly("name");
        assertThat(invalid("North", "l".repeat(201), "1", "1", "1").fields())
                .extracting(FieldError::field)
                .containsExactly("location");
    }

    @Test
    void trailingZerosDoNotCountAsDecimals() {
        assertThat(
                        register("North", "Gate", "40.6303000000", "-8.6500000", "10.000")
                                .physicalCapacity())
                .isEqualTo(10);
    }

    @Test
    void allInvalidFieldsAreReportedTogetherWithTheOrganizationProblem() {
        HubValidationException e =
                catchThrowableOfType(
                        HubValidationException.class,
                        () ->
                                Hub.register(
                                        null,
                                        "must be an existing client organization",
                                        "",
                                        "Gate",
                                        d("91"),
                                        d("-8.65"),
                                        d("0")));

        assertThat(e.fields())
                .extracting(FieldError::field)
                .containsExactlyInAnyOrder(
                        "organizationId", "name", "latitude", "physicalCapacity");
    }

    @Test
    void aCapacityChangeNeedsACapacityOfAtLeastOneAndAVersion() {
        assertThat(Hub.validCapacityChange(d("1"), 0L)).isEqualTo(1);
        assertThat(
                        catchThrowableOfType(
                                        HubValidationException.class,
                                        () -> Hub.validCapacityChange(d("0"), null))
                                .fields())
                .extracting(FieldError::field)
                .containsExactly("physicalCapacity", "version");
    }
}
