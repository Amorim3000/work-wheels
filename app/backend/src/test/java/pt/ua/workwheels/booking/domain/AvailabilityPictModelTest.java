package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Executes the checked-in Microsoft PICT vectors against the shared availability rule. */
class AvailabilityPictModelTest {
    private static final UUID ORGANIZATION =
            UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HUB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");

    private record Vector(String[] values) {
        String get(int index) {
            return values[index];
        }
    }

    @Test
    void generatedPairwiseRowsMatchIndependentEligibilityOracle() throws IOException {
        assertRowsMatchOracle("/availability/availability-pairwise.tsv", 55);
    }

    @Test
    void generatedThreeWayRowsMatchIndependentEligibilityOracle() throws IOException {
        assertRowsMatchOracle("/availability/availability-3way.tsv", 267);
    }

    private static void assertRowsMatchOracle(String resource, int expectedRows)
            throws IOException {
        List<Vector> vectors = loadVectors(resource);
        assertThat(vectors).hasSize(expectedRows);

        int row = 0;
        for (Vector vector : vectors) {
            row++;
            Availability.VehicleFacts vehicle = vehicle(vector, row);
            boolean expected = independentOracle(vector);
            BookingInterval requestInterval =
                    new BookingInterval(
                            requestStart(vector), requestStart(vector).plusSeconds(3600));
            Availability.AssignRequest request =
                    new Availability.AssignRequest(
                            ORGANIZATION,
                            HUB,
                            "ELECTRIC_BIKE",
                            requestInterval,
                            requestStart(vector),
                            vector.get(6).equals("Now"),
                            20,
                            Availability.EligibilityMode.LIVE);

            var result = Availability.assign(request, List.of(vehicle));
            assertThat(result.ranked().isEmpty())
                    .as("PICT row %s: %s", row, String.join("\t", vector.values()))
                    .isEqualTo(!expected);
            if (expected) {
                var candidate = result.ranked().getFirst();
                boolean expectedUnknownBattery =
                        !List.of("FreshAgeLimit_minus1", "FreshAgeEqualsLimit")
                                .contains(vector.get(10));
                assertThat(candidate.batteryUnknown()).isEqualTo(expectedUnknownBattery);
                assertThat(candidate.batteryPercent())
                        .isEqualTo(
                                expectedUnknownBattery
                                        ? null
                                        : Integer.parseInt(vector.get(9).substring(1)));
            }
        }
    }

    private static Availability.VehicleFacts vehicle(Vector vector, int row) {
        UUID organization =
                switch (vector.get(2)) {
                    case "Own" -> ORGANIZATION;
                    case "Other" -> UUID.fromString("00000000-0000-0000-0000-000000000003");
                    case "Unallocated" -> null;
                    default -> throw new AssertionError(vector.get(2));
                };
        UUID hub =
                switch (vector.get(1)) {
                    case "Requested" -> HUB;
                    case "NoHub" -> UUID.fromString("00000000-0000-0000-0000-000000000005");
                    case "OtherHubSameOrg" ->
                            UUID.fromString("00000000-0000-0000-0000-000000000004");
                    default -> throw new AssertionError(vector.get(1));
                };
        Availability.BatteryFacts battery =
                switch (vector.get(10)) {
                    case "FreshAgeLimit_minus1", "FreshAgeEqualsLimit" ->
                            new Availability.BatteryFacts(
                                    Integer.parseInt(vector.get(9).substring(1)), true);
                    case "StaleLimit_plus1" ->
                            new Availability.BatteryFacts(
                                    Integer.parseInt(vector.get(9).substring(1)), false);
                    case "NeverReported" -> null;
                    default -> throw new AssertionError(vector.get(10));
                };
        List<BookingInterval> blocked = new ArrayList<>();
        if (isBookingBlock(vector)) {
            blocked.add(
                    new BookingInterval(
                            requestStart(vector).minusSeconds(1),
                            requestStart(vector).plusSeconds(1)));
        }
        return new Availability.VehicleFacts(
                UUID.nameUUIDFromBytes(("pict-" + row).getBytes(StandardCharsets.UTF_8)),
                "PICT-" + row,
                vector.get(0).equals("Allowed") ? "ELECTRIC_BIKE" : "CARGO_BIKE",
                vector.get(4),
                vector.get(3).equals("Yes"),
                organization,
                hub,
                vector.get(5).equals("Yes"),
                battery,
                blocked,
                null);
    }

    /**
     * Independent rule transcription; quota and telemetry failures are asserted at the API layer.
     */
    private static boolean independentOracle(Vector vector) {
        boolean eligible =
                vector.get(2).equals("Own")
                        && vector.get(1).equals("Requested")
                        && vector.get(3).equals("Yes")
                        && List.of("AVAILABLE", "RESERVED").contains(vector.get(4))
                        && vector.get(5).equals("No")
                        && vector.get(0).equals("Allowed");
        if (!eligible || isBookingBlock(vector)) {
            return false;
        }
        if (!vector.get(6).equals("Now")) {
            return true;
        }
        return List.of("FreshAgeLimit_minus1", "FreshAgeEqualsLimit").contains(vector.get(10))
                && Integer.parseInt(vector.get(9).substring(1)) >= 20;
    }

    private static boolean isBookingBlock(Vector vector) {
        return List.of("Confirmed", "Started").contains(vector.get(8))
                && List.of("Overlap", "EndsAtStartMinus9", "StartsAfterEndPlus9")
                        .contains(vector.get(7));
    }

    private static Instant requestStart(Vector vector) {
        return vector.get(6).equals("Now") ? NOW : NOW.plusSeconds(86_400);
    }

    private static List<Vector> loadVectors(String resource) throws IOException {
        var stream = AvailabilityPictModelTest.class.getResourceAsStream(resource);
        assertThat(stream).as("checked-in PICT evidence %s", resource).isNotNull();
        try (stream;
                var reader =
                        new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            assertThat(header.split("\t"))
                    .containsExactly(
                            "Type",
                            "Hub",
                            "Org",
                            "Active",
                            "State",
                            "Relocating",
                            "Start",
                            "BookingGap",
                            "BookingStatus",
                            "Battery",
                            "Reading",
                            "Quota",
                            "Telemetry");
            return reader.lines().map(line -> new Vector(line.split("\t"))).toList();
        }
    }
}
