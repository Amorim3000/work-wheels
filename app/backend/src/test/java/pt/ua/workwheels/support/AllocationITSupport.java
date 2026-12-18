package pt.ua.workwheels.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * WW-13 allocation tests share the database with every other class, and allocation picks from the
 * whole pool. So each test parks the pool it inherits (RESERVED is not eligible) and restores it
 * afterwards: the vehicles it creates are then the only eligible ones, and counts are exact.
 */
public abstract class AllocationITSupport extends LifecycleITSupport {
    private List<UUID> parked = List.of();

    @BeforeEach
    void parkThePool() {
        parked =
                jdbc().sql(
                                "UPDATE vehicle SET state = 'RESERVED' WHERE organization_id IS NULL AND state = 'AVAILABLE' RETURNING id")
                        .query(UUID.class)
                        .list();
    }

    @AfterEach
    void restoreThePool() {
        // Whatever a test left in the pool stops being eligible; then the inherited pool returns.
        jdbc().sql(
                        "UPDATE vehicle SET state = 'RESERVED' WHERE organization_id IS NULL AND state = 'AVAILABLE'")
                .update();
        parked.forEach(id ->
                jdbc().sql("UPDATE vehicle SET state = 'AVAILABLE' WHERE id = ?")
                        .param(id)
                        .update());
    }

    protected HubFixtures fixtures() {
        return new HubFixtures(jdbc(), transaction);
    }

    /** A client organization with one hub of {@code capacity} places (none when 0). */
    protected UUID client(int capacity) {
        UUID organization = fixtures().clientOrganization("Allocation");
        if (capacity > 0) {
            fixtures().hub(organization, "North", capacity);
        }
        return organization;
    }

    /** Vehicles already allocated, not at a hub: they count in F (XD-02). */
    protected void allocatedAlready(UUID organization, int count) {
        fixtures().vehicles(count, organization, null);
    }

    /** {@code count} eligible pool vehicles, returned in ascending id order. */
    protected List<UUID> pool(int count) {
        return fixtures().vehicles(count, null, null).stream()
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
    }

    protected MockHttpServletResponse allocate(String token, Object organization, String body)
            throws Exception {
        return send(
                post("/api/v1/organizations/" + organization + "/vehicle-allocations"),
                token,
                body);
    }

    protected MockHttpServletResponse allocate(UUID organization, int count) throws Exception {
        return allocate(fleet, organization, "{\"vehicleCount\":" + count + "}");
    }

    protected MockHttpServletResponse allocated(UUID organization, int count) throws Exception {
        MockHttpServletResponse response = allocate(organization, count);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response;
    }

    protected long countOf(UUID organization) {
        return jdbc().sql("SELECT count(*) FROM vehicle WHERE organization_id = ?")
                .param(organization)
                .query(Long.class)
                .single();
    }

    protected long eligible() {
        return jdbc().sql(
                        "SELECT count(*) FROM vehicle WHERE organization_id IS NULL AND state = 'AVAILABLE'")
                .query(Long.class)
                .single();
    }
}
