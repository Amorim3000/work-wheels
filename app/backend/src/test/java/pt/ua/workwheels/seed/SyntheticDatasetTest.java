package pt.ua.workwheels.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SyntheticDatasetTest {
    @Test
    void sameSeedGivesIdenticalDataset() {
        assertThat(SyntheticDataset.vehicles(SyntheticDataset.SEED))
                .isEqualTo(SyntheticDataset.vehicles(SyntheticDataset.SEED));
    }

    @Test
    void differentSeedGivesDifferentAllocation() {
        assertThat(SyntheticDataset.vehicles(1)).isNotEqualTo(SyntheticDataset.vehicles(2));
    }

    @Test
    void sizesMatchTheAgreedRepresentativeShape() {
        assertThat(SyntheticDataset.ORGANIZATIONS).hasSize(3);
        assertThat(SyntheticDataset.DEPARTMENTS).hasSize(6);
        assertThat(SyntheticDataset.HUBS).hasSize(4);
        var vehicles = SyntheticDataset.vehicles(SyntheticDataset.SEED);
        assertThat(vehicles).hasSize(SyntheticDataset.VEHICLE_COUNT);
        assertThat(SyntheticDataset.VEHICLE_COUNT).isGreaterThanOrEqualTo(100);
        assertThat(
                        new HashSet<>(
                                vehicles.stream()
                                        .map(SyntheticDataset.VehicleSpec::identifier)
                                        .toList()))
                .hasSameSizeAs(vehicles);
    }

    @Test
    void identifiersFollowTheSimulatorNaming() {
        var first = SyntheticDataset.vehicles(SyntheticDataset.SEED).get(0);
        assertThat(first.identifier()).isEqualTo("bike-001");
    }

    @Test
    void everyDepartmentBelongsToAKnownOrganization() {
        var orgIds =
                SyntheticDataset.ORGANIZATIONS.stream()
                        .map(SyntheticDataset.Org::id)
                        .collect(Collectors.toSet());
        assertThat(SyntheticDataset.DEPARTMENTS)
                .allSatisfy(d -> assertThat(orgIds).contains(d.organizationId()));
    }

    @Test
    void everyOrganizationHasExactlyOneDefaultDepartmentAndItMatchesTheDevelopmentSeed() {
        // V8: one default per organization, where an invited user lands. Both seeds share ids, so
        // they must agree on which department is the default.
        assertThat(SyntheticDataset.ORGANIZATIONS)
                .allSatisfy(o ->
                        assertThat(
                                        SyntheticDataset.DEPARTMENTS.stream()
                                                .filter(d ->
                                                        d.organizationId().equals(o.id())
                                                                && d.isDefault())
                                                .count())
                                .as("default departments of %s", o.name())
                                .isEqualTo(1));
        assertThat(
                        SyntheticDataset.DEPARTMENTS.stream()
                                .filter(SyntheticDataset.Dept::isDefault)
                                .map(SyntheticDataset.Dept::id))
                .containsExactlyInAnyOrder(
                        SyntheticDataset.OPERATIONS,
                        SyntheticDataset.FACILITIES,
                        SyntheticDataset.CAMPUS);
    }

    @Test
    void manifestIsDeterministicAndStatesTheExpectedShape() {
        String a = SyntheticDataLoader.manifest(SyntheticDataset.vehicles(SyntheticDataset.SEED));
        assertThat(a)
                .isEqualTo(
                        SyntheticDataLoader.manifest(
                                SyntheticDataset.vehicles(SyntheticDataset.SEED)))
                .contains(
                        "profile=synthetic-inventory-100-hubs",
                        "organizations=3",
                        "departments=6",
                        "hubs=4",
                        "vehicles=100");
        assertThat(a).isNotEqualTo(SyntheticDataLoader.manifest(SyntheticDataset.vehicles(1L)));
    }

    // ---- WW-105: real hubs (FR-019, SC-005; research.md R6) ---------------------------------

    private static long allocatedTo(java.util.UUID organization) {
        return SyntheticDataset.vehicles(SyntheticDataset.SEED).stream()
                .filter(v -> organization.equals(v.organizationId()))
                .count();
    }

    @Test
    void theAllocationOfSeed77IsUnchangedFromTheFirstProfile() {
        // Cross-checked with java.util.Random(77) when the spec was written (research.md R6).
        assertThat(allocatedTo(SyntheticDataset.HOSPITAL)).isEqualTo(48);
        assertThat(allocatedTo(SyntheticDataset.UNIVERSITY)).isEqualTo(29);
        assertThat(
                        SyntheticDataset.vehicles(SyntheticDataset.SEED).stream()
                                .filter(v -> v.organizationId() == null)
                                .count())
                .isEqualTo(23);
    }

    @Test
    void fourHubsWithFixedIdsTwoPerClientOrganization() {
        assertThat(SyntheticDataset.HUBS)
                .extracting(
                        SyntheticDataset.HubSpec::name, SyntheticDataset.HubSpec::physicalCapacity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Hospital - Main Entrance", 40),
                        org.assertj.core.groups.Tuple.tuple("Hospital - Outpatient Wing", 30),
                        org.assertj.core.groups.Tuple.tuple("Campus - North", 25),
                        org.assertj.core.groups.Tuple.tuple("Campus - South", 20));
        assertThat(SyntheticDataset.HUBS)
                .allSatisfy(h -> {
                    assertThat(h.organizationId())
                            .isIn(SyntheticDataset.HOSPITAL, SyntheticDataset.UNIVERSITY);
                    assertThat(h.latitude().abs())
                            .isLessThanOrEqualTo(new java.math.BigDecimal(90));
                    assertThat(h.longitude().abs())
                            .isLessThanOrEqualTo(new java.math.BigDecimal(180));
                });
    }

    @Test
    void everyClientVehicleIsAtAHubOfItsOrganizationAndThePoolIsAtNoHub() {
        var hubOrg =
                SyntheticDataset.HUBS.stream()
                        .collect(
                                Collectors.toMap(
                                        SyntheticDataset.HubSpec::id,
                                        SyntheticDataset.HubSpec::organizationId));
        assertThat(SyntheticDataset.vehicles(SyntheticDataset.SEED))
                .allSatisfy(v -> {
                    if (v.organizationId() == null) {
                        assertThat(v.hubId()).isNull();
                    } else {
                        assertThat(hubOrg.get(v.hubId())).isEqualTo(v.organizationId());
                    }
                    assertThat(v.attributes()).containsOnlyKeys("model");
                });
    }

    @Test
    void noHubIsOverCapacityAndPlacementMatchesTheLayout() {
        var perHub =
                SyntheticDataset.vehicles(SyntheticDataset.SEED).stream()
                        .filter(v -> v.hubId() != null)
                        .collect(
                                Collectors.groupingBy(
                                        SyntheticDataset.VehicleSpec::hubId,
                                        Collectors.counting()));
        assertThat(SyntheticDataset.HUBS)
                .extracting(h -> perHub.getOrDefault(h.id(), 0L))
                .containsExactly(24L, 24L, 15L, 14L);
        SyntheticDataset.HUBS.forEach(h ->
                assertThat(perHub.getOrDefault(h.id(), 0L))
                        .isLessThanOrEqualTo(h.physicalCapacity()));
    }

    @Test
    void everyClientOrganizationKeepsBr23WithoutTheMarginWarning() {
        // Oracle computed here, not with CapacityRule: C >= F and 0.75 x C >= F, i.e. 3C >= 4F.
        for (var org : java.util.List.of(SyntheticDataset.HOSPITAL, SyntheticDataset.UNIVERSITY)) {
            long c =
                    SyntheticDataset.HUBS.stream()
                            .filter(h -> h.organizationId().equals(org))
                            .mapToLong(SyntheticDataset.HubSpec::physicalCapacity)
                            .sum();
            long f = allocatedTo(org);
            assertThat(c).isGreaterThanOrEqualTo(f);
            assertThat(3 * c).as("no HUB_MARGIN_LOW for %s", org).isGreaterThanOrEqualTo(4 * f);
        }
    }
}
