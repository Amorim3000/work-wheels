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
        assertThat(
                        vehicles.stream()
                                .map(v -> v.attributes().get("hub_id"))
                                .collect(Collectors.toSet()))
                .containsExactlyInAnyOrderElementsOf(SyntheticDataset.HUBS);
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
                        "profile=synthetic-inventory-100",
                        "organizations=3",
                        "departments=6",
                        "hubs=4",
                        "vehicles=100");
        assertThat(a).isNotEqualTo(SyntheticDataLoader.manifest(SyntheticDataset.vehicles(1L)));
    }
}
