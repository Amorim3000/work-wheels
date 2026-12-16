package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AvailabilityTest {
    private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HUB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final Instant START = Instant.parse("2026-12-14T10:00:00Z");
    private static final BookingInterval BLOCKED =
            BookingInterval.of(START, Instant.parse("2026-12-14T11:10:00Z"));

    private static Availability.VehicleFacts base(
            UUID id,
            String identifier,
            String state,
            boolean active,
            boolean relocating,
            Availability.BatteryFacts battery,
            List<BookingInterval> blockedIntervals,
            Availability.PreviousBookingFacts previousBooking) {
        return new Availability.VehicleFacts(
                id,
                identifier,
                "ELECTRIC_BIKE",
                state,
                active,
                ORG,
                HUB,
                relocating,
                battery,
                blockedIntervals,
                previousBooking);
    }

    private static Availability.AssignRequest req(
            boolean startsNow, Availability.EligibilityMode mode) {
        return new Availability.AssignRequest(
                ORG, HUB, "ELECTRIC_BIKE", BLOCKED, START, startsNow, 20, mode);
    }

    @Test
    void filtersOperationalAndBatteryRulesAndDistinguishesLiveVsSnapshot() {
        UUID vRelocating = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID vInactive = UUID.fromString("00000000-0000-0000-0000-000000000011");
        UUID vMaintenance = UUID.fromString("00000000-0000-0000-0000-000000000012");
        UUID vLowBatt = UUID.fromString("00000000-0000-0000-0000-000000000013");
        UUID vStaleBatt = UUID.fromString("00000000-0000-0000-0000-000000000014");
        UUID vOverlap = UUID.fromString("00000000-0000-0000-0000-000000000015");
        UUID vOk = UUID.fromString("00000000-0000-0000-0000-000000000016");

        List<Availability.VehicleFacts> facts =
                List.of(
                        base(
                                vRelocating,
                                "V-REL",
                                "AVAILABLE",
                                true,
                                true,
                                new Availability.BatteryFacts(90, true),
                                List.of(),
                                null),
                        base(
                                vInactive,
                                "V-INA",
                                "AVAILABLE",
                                false,
                                false,
                                new Availability.BatteryFacts(90, true),
                                List.of(),
                                null),
                        base(
                                vMaintenance,
                                "V-MNT",
                                "MAINTENANCE",
                                true,
                                false,
                                new Availability.BatteryFacts(90, true),
                                List.of(),
                                null),
                        base(
                                vLowBatt,
                                "V-LOW",
                                "AVAILABLE",
                                true,
                                false,
                                new Availability.BatteryFacts(19, true),
                                List.of(),
                                null),
                        base(
                                vStaleBatt,
                                "V-STL",
                                "AVAILABLE",
                                true,
                                false,
                                new Availability.BatteryFacts(80, false),
                                List.of(),
                                null),
                        base(
                                vOverlap,
                                "V-OVL",
                                "AVAILABLE",
                                true,
                                false,
                                new Availability.BatteryFacts(90, true),
                                List.of(
                                        BookingInterval.of(
                                                START.minusSeconds(600), START.plusSeconds(600))),
                                null),
                        base(
                                vOk,
                                "V-OK",
                                "AVAILABLE",
                                true,
                                false,
                                new Availability.BatteryFacts(20, true),
                                List.of(),
                                new Availability.PreviousBookingFacts(
                                        START.minusSeconds(1800), START.minusSeconds(1200))));

        // startsNow=true in LIVE mode: MAINTENANCE, low battery (19 < 20), stale battery excluded.
        Availability.AssignResult liveNow =
                Availability.assign(req(true, Availability.EligibilityMode.LIVE), facts);
        assertThat(liveNow.ranked()).extracting(VehicleSelector.Candidate::id).containsExactly(vOk);
        assertThat(liveNow.excluded())
                .containsEntry(vRelocating, Availability.ExclusionReason.RELOCATING)
                .containsEntry(vInactive, Availability.ExclusionReason.INACTIVE)
                .containsEntry(vMaintenance, Availability.ExclusionReason.STATE)
                .containsEntry(vLowBatt, Availability.ExclusionReason.BATTERY)
                .containsEntry(vStaleBatt, Availability.ExclusionReason.BATTERY)
                .containsEntry(vOverlap, Availability.ExclusionReason.TIME_CONFLICT);

        // Future SNAPSHOT mode: battery is not checked.
        Availability.AssignResult futureSnapshot =
                Availability.assign(req(false, Availability.EligibilityMode.SNAPSHOT), facts);
        assertThat(futureSnapshot.ranked())
                .extracting(VehicleSelector.Candidate::id)
                .containsExactlyInAnyOrder(vLowBatt, vStaleBatt, vOk);
        assertThat(futureSnapshot.ranked())
                .filteredOn(candidate -> candidate.id().equals(vLowBatt))
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.batteryPercent()).isEqualTo(19);
                    assertThat(candidate.batteryUnknown()).isFalse();
                });
        assertThat(futureSnapshot.ranked())
                .filteredOn(candidate -> candidate.id().equals(vStaleBatt))
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.batteryPercent()).isNull();
                    assertThat(candidate.batteryUnknown()).isTrue();
                });
        assertThat(futureSnapshot.ranked())
                .filteredOn(candidate -> candidate.id().equals(vOk))
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.batteryPercent()).isEqualTo(20);
                    assertThat(candidate.batteryUnknown()).isFalse();
                });
    }

    @Test
    void acceptsAHealthyCandidateWithoutAnExclusionReason() {
        Availability.VehicleFacts candidate =
                base(
                        UUID.fromString("00000000-0000-0000-0000-000000000022"),
                        "V-HEALTHY",
                        "AVAILABLE",
                        true,
                        false,
                        new Availability.BatteryFacts(80, true),
                        List.of(),
                        null);

        assertThat(
                        Availability.firstFailure(
                                req(false, Availability.EligibilityMode.LIVE), candidate))
                .isNull();
        Availability.VehicleFacts otherHub =
                new Availability.VehicleFacts(
                        candidate.id(),
                        candidate.identifier(),
                        candidate.type(),
                        candidate.state(),
                        candidate.active(),
                        ORG,
                        UUID.fromString("00000000-0000-0000-0000-000000000003"),
                        false,
                        candidate.battery(),
                        List.of(),
                        null);
        Availability.VehicleFacts otherOrganization =
                new Availability.VehicleFacts(
                        candidate.id(),
                        candidate.identifier(),
                        candidate.type(),
                        candidate.state(),
                        candidate.active(),
                        UUID.fromString("00000000-0000-0000-0000-000000000004"),
                        HUB,
                        false,
                        candidate.battery(),
                        List.of(),
                        null);
        assertThat(
                        Availability.firstFailure(
                                req(false, Availability.EligibilityMode.LIVE), otherHub))
                .isEqualTo(Availability.ExclusionReason.NOT_AT_HUB);
        assertThat(
                        Availability.firstFailure(
                                req(false, Availability.EligibilityMode.LIVE), otherOrganization))
                .isEqualTo(Availability.ExclusionReason.NOT_AT_HUB);
    }

    @Test
    void excludesCandidatesWithADifferentVehicleType() {
        UUID v1 = UUID.fromString("00000000-0000-0000-0000-000000000021");
        Availability.AssignRequest restricted = req(false, Availability.EligibilityMode.LIVE);
        Availability.AssignResult res =
                Availability.assign(
                        restricted,
                        List.of(
                                new Availability.VehicleFacts(
                                        v1,
                                        "V-1",
                                        "CARGO_BIKE",
                                        "AVAILABLE",
                                        true,
                                        ORG,
                                        HUB,
                                        false,
                                        new Availability.BatteryFacts(90, true),
                                        List.of(),
                                        null)));
        assertThat(res.ranked()).isEmpty();
        assertThat(res.excluded()).containsEntry(v1, Availability.ExclusionReason.TYPE_MISMATCH);
    }

    @Test
    void ranksOnUnbufferedPreviousBookingGapAfterEligibilityFiltering() {
        UUID highBattery = UUID.fromString("00000000-0000-0000-0000-000000000031");
        UUID threshold = UUID.fromString("00000000-0000-0000-0000-000000000032");
        UUID ineligibleLongGap = UUID.fromString("00000000-0000-0000-0000-000000000033");
        Availability.AssignResult result =
                Availability.assign(
                        req(false, Availability.EligibilityMode.LIVE),
                        List.of(
                                base(
                                        highBattery,
                                        "V-HIGH",
                                        "AVAILABLE",
                                        true,
                                        false,
                                        new Availability.BatteryFacts(90, true),
                                        List.of(),
                                        new Availability.PreviousBookingFacts(
                                                START.minusSeconds(59 * 60L),
                                                START.minusSeconds(49 * 60L))),
                                base(
                                        threshold,
                                        "V-THRESHOLD",
                                        "AVAILABLE",
                                        true,
                                        false,
                                        new Availability.BatteryFacts(40, true),
                                        List.of(),
                                        new Availability.PreviousBookingFacts(
                                                START.minusSeconds(60 * 60L),
                                                START.minusSeconds(50 * 60L))),
                                base(
                                        ineligibleLongGap,
                                        "V-INELIGIBLE",
                                        "MAINTENANCE",
                                        true,
                                        false,
                                        new Availability.BatteryFacts(100, true),
                                        List.of(),
                                        new Availability.PreviousBookingFacts(
                                                START.minusSeconds(90 * 60L),
                                                START.minusSeconds(80 * 60L)))));

        assertThat(result.ranked())
                .extracting(VehicleSelector.Candidate::id)
                .containsExactly(highBattery, threshold);
        assertThat(result.excluded())
                .containsEntry(ineligibleLongGap, Availability.ExclusionReason.STATE);
    }
}
