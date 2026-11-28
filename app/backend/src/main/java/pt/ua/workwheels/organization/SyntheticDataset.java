package pt.ua.workwheels.organization;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Representative synthetic dataset for staging/demo (WW-77): 3 organizations, 6 departments, 4 hubs
 * and {@value #VEHICLE_COUNT} vehicles. Pure: no Spring, JPA or MQTT, deterministic for a given
 * seed. Hubs have no table yet (no hub domain exists), so a hub is only the {@code hub_id}
 * attribute of a vehicle.
 */
final class SyntheticDataset {
    static final long SEED = 77L;

    /**
     * Covers the simulator at the SLO3 load (100 simulated vehicles); the 60 of SLO2 is a subset.
     */
    static final int VEHICLE_COUNT = 100;

    static final List<String> HUBS = List.of("hub-001", "hub-002", "hub-003", "hub-004");

    record Org(UUID id, String name, String kind) {}

    /**
     * {@code isDefault} is the V8 default department (where an invited user lands): exactly one per
     * organization.
     */
    record Dept(UUID id, UUID organizationId, String name, boolean isDefault) {}

    record VehicleSpec(
            String identifier, String type, Map<String, String> attributes, UUID organizationId) {}

    static final UUID RESEARCH_LOGISTICS = UUID.fromString("9a1c5e30-7b42-4d18-b6f3-0c2e8d4a5b66");

    static final List<Org> ORGANIZATIONS =
            List.of(
                    new Org(DevSeeder.WORK_WHEELS, "Work Wheels", "OPERATOR"),
                    new Org(DevSeeder.HOSPITAL, "Hospital da Ria", "CLIENT"),
                    new Org(DevSeeder.UNIVERSITY, "Universidade de Aveiro", "CLIENT"));

    /**
     * The defaults are the ones the development seed and migration V8 already use for the same ids,
     * so both seeds can run against one database in either order.
     */
    static final List<Dept> DEPARTMENTS =
            List.of(
                    new Dept(DevSeeder.OPERATIONS, DevSeeder.WORK_WHEELS, "Fleet Operations", true),
                    new Dept(
                            DevSeeder.FIELD_SERVICE, DevSeeder.WORK_WHEELS, "Field Service", false),
                    new Dept(DevSeeder.REHABILITATION, DevSeeder.HOSPITAL, "Rehabilitation", false),
                    new Dept(
                            DevSeeder.FACILITIES,
                            DevSeeder.HOSPITAL,
                            "Mobility & Facilities",
                            true),
                    new Dept(DevSeeder.CAMPUS, DevSeeder.UNIVERSITY, "Campus Mobility", true),
                    new Dept(
                            RESEARCH_LOGISTICS, DevSeeder.UNIVERSITY, "Research Logistics", false));

    private static final List<String> EBIKE_MODELS = List.of("Urban E1", "Urban E2", "Commuter E3");
    private static final List<String> CARGO_MODELS = List.of("Hauler C1", "Hauler C2");

    private SyntheticDataset() {}

    /**
     * Identifiers follow the simulator naming (bike-001...) so telemetry lands on seeded vehicles.
     */
    static List<VehicleSpec> vehicles(long seed) {
        Random rng = new Random(seed);
        // Roughly a quarter stay with the operator pool (unallocated), the rest go to the two
        // clients.
        List<UUID> allocation =
                java.util.Arrays.asList(
                        null, DevSeeder.HOSPITAL, DevSeeder.UNIVERSITY, DevSeeder.HOSPITAL);
        List<VehicleSpec> result = new ArrayList<>();
        for (int i = 1; i <= VEHICLE_COUNT; i++) {
            boolean cargo = rng.nextInt(4) == 0;
            List<String> models = cargo ? CARGO_MODELS : EBIKE_MODELS;
            String hub = HUBS.get((i - 1) % HUBS.size());
            result.add(
                    new VehicleSpec(
                            String.format("bike-%03d", i),
                            cargo ? "CARGO_BIKE" : "ELECTRIC_BIKE",
                            Map.of("model", models.get(rng.nextInt(models.size())), "hub_id", hub),
                            allocation.get(rng.nextInt(allocation.size()))));
        }
        return List.copyOf(result);
    }
}
