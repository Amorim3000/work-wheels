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
    void ranksByLargestSlackThenFreshBatteryThenIdentifierThenId() {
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
}
