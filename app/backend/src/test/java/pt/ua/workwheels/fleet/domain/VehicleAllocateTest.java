package pt.ua.workwheels.fleet.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VehicleAllocateTest {
    @Test
    void allocatingKeepsEverythingButTheOrganization() {
        Vehicle v = Vehicle.register("bike-001", "CARGO_BIKE", Map.of("model", "m"));
        UUID org = UUID.randomUUID();

        Vehicle allocated = v.allocatedTo(org);

        assertThat(allocated.organizationId()).isEqualTo(org);
        assertThat(allocated)
                .usingRecursiveComparison()
                .ignoringFields("organizationId")
                .isEqualTo(v);
    }
}
