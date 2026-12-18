package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VehicleSelectorTest {
    @Test
    void ranksExplicitlyUnknownBatteryAfterKnownBatteryEvenIfPercentIsPresent() {
        UUID knownId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID unknownId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var known = new VehicleSelector.Candidate(knownId, "WW-001", null, 20, false);
        var inconsistentUnknown =
                new VehicleSelector.Candidate(unknownId, "WW-002", null, 100, true);

        assertThat(VehicleSelector.rank(List.of(inconsistentUnknown, known)))
                .containsExactly(known, inconsistentUnknown);
    }

    @Test
    void belowThresholdRanksByLargestPreviousBookingGapThenBatteryAndTieBreaks() {
        UUID id1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID id2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID id3 = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID id4 = UUID.fromString("00000000-0000-0000-0000-000000000004");

        var unlimitedLowBat = new VehicleSelector.Candidate(id4, "WW-004", null, 30, false);
        var smallSlackHighBat =
                new VehicleSelector.Candidate(id1, "WW-001", Duration.ofMinutes(15), 100, false);
        var unlimitedUnknownBat = new VehicleSelector.Candidate(id2, "WW-002", null, null, true);
        var unlimitedHighBat = new VehicleSelector.Candidate(id3, "WW-003", null, 80, false);

        List<VehicleSelector.Candidate> ranked =
                VehicleSelector.rank(
                        List.of(
                                smallSlackHighBat,
                                unlimitedUnknownBat,
                                unlimitedLowBat,
                                unlimitedHighBat));

        assertThat(ranked)
                .extracting(VehicleSelector.Candidate::id)
                .containsExactly(id3, id4, id2, id1);
    }

    @Test
    void givesEverySixtyMinuteGroupCandidatePriorityOverShorterGaps() {
        var a = candidate("000000000001", "WW-A", 50, 90);
        var b = candidate("000000000002", "WW-B", 70, 40);
        var c = candidate("000000000003", "WW-C", 55, 85);

        assertThat(VehicleSelector.rank(List.of(b, c, a)).getFirst()).isEqualTo(b);
    }

    @Test
    void appliesTheSixtyMinuteBoundaryAndBatteryThenGapExamples() {
        var a30_90 = candidate("000000000001", "WW-A", 30, 90);
        var b50_40 = candidate("000000000002", "WW-B", 50, 40);
        var a50_90 = candidate("000000000003", "WW-C", 50, 90);
        var b60_40 = candidate("000000000004", "WW-D", 60, 40);
        var a70_90 = candidate("000000000005", "WW-E", 70, 90);
        var b180_40 = candidate("000000000006", "WW-F", 180, 40);
        var a70_80 = candidate("000000000007", "WW-G", 70, 80);
        var b180_80 = candidate("000000000008", "WW-H", 180, 80);
        var a50_90_at60 = candidate("000000000009", "WW-I", 50, 90);
        var b60_40_at60 = candidate("000000000010", "WW-J", 60, 40);
        var noPrevious25 =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000011"),
                        "WW-NONE",
                        null,
                        25,
                        false);
        var gap70_90 = candidate("000000000021", "WW-K", 70, 90);
        var gap70_80 = candidate("000000000022", "WW-L", 70, 80);
        var gap180_80 = candidate("000000000023", "WW-M", 180, 80);

        assertThat(VehicleSelector.rank(List.of(a30_90, b50_40)).getFirst()).isEqualTo(b50_40);
        assertThat(VehicleSelector.rank(List.of(a50_90, b60_40)).getFirst()).isEqualTo(b60_40);
        assertThat(VehicleSelector.rank(List.of(a70_90, b180_40)).getFirst()).isEqualTo(a70_90);
        assertThat(VehicleSelector.rank(List.of(a70_80, b180_80)).getFirst()).isEqualTo(b180_80);
        assertThat(VehicleSelector.rank(List.of(a50_90_at60, b60_40_at60)).getFirst())
                .isEqualTo(b60_40_at60);
        assertThat(VehicleSelector.rank(List.of(noPrevious25, b50_40)).getFirst())
                .isEqualTo(noPrevious25);
        assertThat(
                        VehicleSelector.rank(
                                        List.of(
                                                noPrevious25,
                                                candidate("000000000024", "WW-70-90", 70, 90)))
                                .getFirst())
                .isEqualTo(candidate("000000000024", "WW-70-90", 70, 90));
        assertThat(VehicleSelector.rank(List.of(gap70_90, b180_40)).getFirst()).isEqualTo(gap70_90);
        assertThat(VehicleSelector.rank(List.of(gap70_80, gap180_80)).getFirst())
                .isEqualTo(gap180_80);
    }

    @Test
    void switchesAtSixtyButNotOneMinuteBelowOrAbove() {
        var gap59Battery40 = candidate("000000000013", "WW-59-40", 59, 40);
        var gap58Battery90 = candidate("000000000014", "WW-58-90", 58, 90);
        var gap61Battery40 = candidate("000000000015", "WW-61-40", 61, 40);
        var gap59Battery90 = candidate("000000000016", "WW-59-90", 59, 90);

        assertThat(VehicleSelector.rank(List.of(gap58Battery90, gap59Battery40)).getFirst())
                .isEqualTo(gap59Battery40);
        assertThat(VehicleSelector.rank(List.of(gap61Battery40, gap59Battery90)).getFirst())
                .isEqualTo(gap61Battery40);
    }

    @Test
    void staleBatteryRemainsUnknownWhenBatteryPriorityIsActive() {
        var staleHigh =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000017"),
                        "WW-STALE",
                        Duration.ofMinutes(60),
                        100,
                        true);
        var freshLower = candidate("000000000018", "WW-FRESH", 60, 40);

        assertThat(VehicleSelector.rank(List.of(staleHigh, freshLower)).getFirst())
                .isEqualTo(freshLower);
    }

    @Test
    void finalTieBreakUsesIdentifierThenVehicleIdAndIgnoresInputOrder() {
        var lowerId =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000027"),
                        "WW-A",
                        Duration.ofMinutes(10),
                        80,
                        false);
        var higherIdSameIdentifier =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000028"),
                        "WW-A",
                        Duration.ofMinutes(10),
                        80,
                        false);
        var laterIdentifier =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000026"),
                        "WW-B",
                        Duration.ofMinutes(10),
                        80,
                        false);

        assertThat(VehicleSelector.rank(List.of(laterIdentifier, higherIdSameIdentifier, lowerId)))
                .containsExactly(lowerId, higherIdSameIdentifier, laterIdentifier);
        assertThat(VehicleSelector.rank(List.of(lowerId, higherIdSameIdentifier, laterIdentifier)))
                .containsExactly(lowerId, higherIdSameIdentifier, laterIdentifier);
    }

    @Test
    void preservesUnlimitedGapForVehiclesWithoutAPreviousBooking() {
        var noPreviousBooking =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000011"),
                        "WW-NONE",
                        null,
                        40,
                        false);
        var shortGapHighBattery = candidate("000000000012", "WW-SHORT", 20, 99);

        assertThat(VehicleSelector.rank(List.of(shortGapHighBattery, noPreviousBooking)).getFirst())
                .isEqualTo(noPreviousBooking);
    }

    @Test
    void noPreviousBookingCanWinByBatteryWhenGlobalBatteryPriorityIsActive() {
        var noPreviousHighBattery =
                new VehicleSelector.Candidate(
                        UUID.fromString("00000000-0000-0000-0000-000000000019"),
                        "WW-NONE-HIGH",
                        null,
                        95,
                        false);
        var previousThresholdLowBattery = candidate("000000000020", "WW-60-LOW", 60, 40);

        assertThat(
                        VehicleSelector.rank(
                                        List.of(previousThresholdLowBattery, noPreviousHighBattery))
                                .getFirst())
                .isEqualTo(noPreviousHighBattery);
    }

    private static VehicleSelector.Candidate candidate(
            String idSuffix, String identifier, long gapMinutes, int batteryPercent) {
        return new VehicleSelector.Candidate(
                UUID.fromString("00000000-0000-0000-0000-" + idSuffix),
                identifier,
                Duration.ofMinutes(gapMinutes),
                batteryPercent,
                false);
    }
}
