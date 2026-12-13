package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.organization.AuthentikClient;
import pt.ua.workwheels.organization.IdentityProviderDoubles;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.AllocationITSupport;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.LifecycleITSupport;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-13 allocation through the real HTTP surface and the stored rows. Numbers come from the spec's
 * BR23 examples (C = 80, F = 50, margin 0.75: 60 is silent, 61 warns, 81 is refused).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    LifecycleITSupport.Consumer.class
})
class VehicleAllocationIT extends AllocationITSupport implements IdentityProviderDoubles {
    @Autowired private VehicleLifecycleHistory history;
    @Autowired private DepartmentQuotaQuery quotas;
    @Autowired private AuthentikClient authentik;

    @Test
    void allocatesExactlyTheRequestedEligibleVehiclesAndChangesNothingElse() throws Exception {
        UUID organization = client(80);
        allocatedAlready(organization, 50);
        List<UUID> pool = pool(20);

        MockHttpServletResponse response = allocated(organization, 10);

        List<String> ids = JsonPath.read(response.getContentAsString(), "$.allocatedVehicleIds");
        assertThat(ids).hasSize(10).doesNotHaveDuplicates();
        assertThat(pool).extracting(UUID::toString).containsAll(ids);
        assertThat(read(response, "$.organizationId")).isEqualTo(organization.toString());
        assertThat(read(response, "$.allocatedCount")).isEqualTo("10");
        assertThat(read(response, "$.allocatedVehiclesTotal")).isEqualTo("60");
        assertThat(JsonPath.<List<Object>>read(response.getContentAsString(), "$.warnings"))
                .isEmpty();
        assertThat(countOf(organization)).isEqualTo(60);
        assertThat(eligible()).isEqualTo(10);
        for (String id : ids) {
            UUID vehicle = UUID.fromString(id);
            assertThat(stored(vehicle)).isEqualTo("AVAILABLE/true/" + organization + "/-");
            assertThat(version(vehicle)).isEqualTo(1);
        }
    }

    @Test
    void warnsBelowTheMarginAndRefusesBeyondTheCapacity() throws Exception {
        UUID organization = client(80);
        allocatedAlready(organization, 50);
        pool(40);

        MockHttpServletResponse refused = allocate(organization, 31);

        assertThat(refused.getStatus()).as(refused.getContentAsString()).isEqualTo(409);
        assertThat(read(refused, "$.code")).isEqualTo("HUB_CAPACITY_BELOW_FLEET");
        assertThat(read(refused, "$.sumEffectiveCapacity")).isEqualTo("80");
        assertThat(read(refused, "$.allocatedVehicles")).isEqualTo("50");
        assertThat(read(refused, "$.requested")).isEqualTo("31");
        assertThat(countOf(organization)).isEqualTo(50);

        MockHttpServletResponse warned = allocated(organization, 11);

        assertThat(read(warned, "$.warnings[0].code")).isEqualTo("HUB_MARGIN_LOW");
        assertThat(read(warned, "$.warnings[0].allocatedVehicles")).isEqualTo("61");
        assertThat(read(warned, "$.warnings[0].sumEffectiveCapacity")).isEqualTo("80");
    }

    @Test
    void anOrganizationWithoutHubsIsValidAndReceivesNoVehicle() throws Exception {
        UUID organization = client(0);
        pool(1);

        MockHttpServletResponse response = allocate(organization, 1);

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("HUB_CAPACITY_BELOW_FLEET");
        assertThat(countOf(organization)).isZero();
    }

    @Test
    void aShortageAllocatesNothingAndReportsTheEligibleCount() throws Exception {
        UUID organization = client(80);
        pool(2);

        MockHttpServletResponse response = allocate(organization, 3);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("INSUFFICIENT_VEHICLES");
        assertThat(read(response, "$.available")).isEqualTo("2");
        assertThat(countOf(organization)).isZero();
        assertThat(eligible()).isEqualTo(2);
    }

    /** When BR23 and the supply would both fail, BR23 answers (plan, order of checks). */
    @Test
    void capacityIsCheckedBeforeTheSupply() throws Exception {
        UUID organization = client(2);
        pool(1);

        assertThat(read(allocate(organization, 3), "$.code")).isEqualTo("HUB_CAPACITY_BELOW_FLEET");
    }

    @Test
    void onlyAvailableUnallocatedVehiclesWithoutUnresolvedTicketsAreEligible() throws Exception {
        UUID organization = client(80);
        UUID inactive = fixtures().vehicle(null, "AVAILABLE", false, null);
        UUID active = fixtures().vehicle(null, "AVAILABLE", true, null);
        for (String state : List.of("MAINTENANCE", "RESERVED", "IN_USE", "RETIRED")) {
            fixtures().vehicle(null, state, false, null);
        }
        UUID ticketed = fixtures().vehicle(null, "AVAILABLE", true, null);
        // Non-blocking: the vehicle stays AVAILABLE but must not move (FR-014).
        openTicket(ticketed, false);
        UUID elsewhere = client(80);
        UUID theirs = fixtures().vehicle(elsewhere, "AVAILABLE", true, null);

        MockHttpServletResponse shortage = allocate(organization, 3);

        assertThat(read(shortage, "$.available")).isEqualTo("2");
        MockHttpServletResponse response = allocated(organization, 2);
        assertThat(
                        JsonPath.<List<String>>read(
                                response.getContentAsString(), "$.allocatedVehicleIds"))
                .containsExactlyInAnyOrder(inactive.toString(), active.toString());
        assertThat(stored(inactive)).isEqualTo("AVAILABLE/false/" + organization + "/-");
        assertThat(stored(ticketed)).isEqualTo("AVAILABLE/true/-/-");
        assertThat(stored(theirs)).contains(elsewhere.toString());
    }

    @Test
    void aResolvedTicketNoLongerHoldsAVehicleInThePool() throws Exception {
        UUID organization = client(5);
        UUID id = fixtures().vehicle(null, "AVAILABLE", true, null);
        UUID ticket = openTicket(id, false);
        assertThat(read(allocate(organization, 1), "$.available")).isEqualTo("0");

        resolve(ticket, "carlos.mendes");

        allocated(organization, 1);
        assertThat(ticketOrganization(ticket)).as("tickets are never rewritten").isNull();
    }

    @Test
    void everyAllocatedVehicleGetsOneAllocatedHistoryEntry() throws Exception {
        UUID organization = client(20);
        UUID first = register();
        UUID second = register();
        Instant before = Instant.now();

        allocated(organization, 2);

        for (UUID id : List.of(first, second)) {
            assertThat(entries(id))
                    .extracting(VehicleLifecycleChange::cause)
                    .containsExactly("REGISTER", "ALLOCATED");
            VehicleLifecycleChange entry = entries(id).getLast();
            assertThat(entry.organizationId()).isEqualTo(organization);
            assertThat(entry.vehicleVersion()).isEqualTo(version(id));
            assertThat(entry.actorSubject()).isEqualTo("ines.duarte");
            assertThat(entry.fromState()).isEqualTo(entry.toState());
            assertThat(entry.fromActive()).isEqualTo(entry.toActive());
        }
        // Period and point-in-time reads, under the client's own row-level security (WW-90).
        List<VehicleLifecycleChange> seen =
                asClient(organization, () -> history.changesBetween(before, Instant.now()));
        assertThat(seen)
                .extracting(VehicleLifecycleChange::vehicleId)
                .containsExactlyInAnyOrder(first, second);
        assertThat(seen).allSatisfy(c -> assertThat(c.actorSubject()).isNull());
        assertThat(seen).allSatisfy(c -> assertThat(c.ticketId()).isNull());
        assertThat(asClient(organization, () -> history.latestBefore(before)))
                .as("nothing of the client before the allocation")
                .isEmpty();
        assertThat(asClient(client(1), () -> history.changesBetween(before, Instant.now())))
                .isEmpty();
    }

    /**
     * The third vehicle's history write fails (its next version is already taken), after two
     * vehicles were changed: nothing of the request may stay.
     */
    @Test
    void aFailureHalfWayLeavesNoAllocationAndNoHistory() throws Exception {
        UUID organization = client(20);
        List<UUID> pool = java.util.stream.Stream.of(register(), register(), register()).toList();
        UUID last =
                pool.stream()
                        .max(
                                java.util.Comparator.<UUID>comparingInt(UUID::hashCode)
                                        .thenComparing(UUID::toString))
                        .orElseThrow();
        jdbc().sql(
                        "INSERT INTO vehicle_lifecycle_change (vehicle_id, vehicle_version, changed_at, actor_kind, cause, from_state, to_state, from_active, to_active)"
                                + " VALUES (?, 1, now(), 'SYSTEM', 'ALLOCATED', 'AVAILABLE', 'AVAILABLE', false, false)")
                .param(last)
                .update();

        // MockMvc rethrows an unmapped server error: the planted history row is what failed.
        assertThatThrownBy(() -> allocate(organization, 3))
                .hasStackTraceContaining("vehicle_lifecycle_change");

        assertThat(countOf(organization)).isZero();
        assertThat(eligible()).isEqualTo(3);
        for (UUID id : pool) {
            assertThat(version(id)).isZero();
        }
        assertThat(
                        jdbc().sql(
                                        "SELECT count(*) FROM vehicle_lifecycle_change WHERE organization_id = ?")
                                .param(organization)
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void theExpectedCountRefusesAStaleOrRepeatedSubmission() throws Exception {
        UUID organization = client(80);
        pool(4);
        String body = "{\"vehicleCount\":2,\"expectedAllocatedCount\":0}";
        assertThat(allocate(fleet, organization, body).getStatus()).isEqualTo(200);

        MockHttpServletResponse again = allocate(fleet, organization, body);

        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(409);
        assertThat(read(again, "$.code")).isEqualTo("ALLOCATION_CHANGED");
        assertThat(read(again, "$.allocatedVehicles")).isEqualTo("2");
        assertThat(countOf(organization)).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"vehicleCount\":null}",
                "{\"vehicleCount\":0}",
                "{\"vehicleCount\":-1}",
                "{\"vehicleCount\":1.5}",
                "{\"vehicleCount\":1.0}",
                "{\"vehicleCount\":\"1\"}",
                "{\"vehicleCount\":true}",
                "{\"vehicleCount\":1001}",
                "{\"vehicleCount\":4294967297}",
                "{\"vehicleCount\":99999999999999999999}",
                "{\"vehicleCount\":1e400}",
                "{\"vehicleCount\":1,\"expectedAllocatedCount\":-1}",
                "{\"vehicleCount\":1,\"expectedAllocatedCount\":0.5}",
                "[]"
            })
    void invalidInputSavesNothing(String body) throws Exception {
        UUID organization = client(80);
        pool(2);

        MockHttpServletResponse response = allocate(fleet, organization, body);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(422);
        assertThat(read(response, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(JsonPath.<List<Object>>read(response.getContentAsString(), "$.fields"))
                .isNotEmpty();
        assertThat(countOf(organization)).isZero();
    }

    /** The most one operation takes; a larger fleet is allocated in several operations. */
    @Test
    void theLargestRequestPassesValidationAndIsJudgedOnSupply() throws Exception {
        UUID organization = client(2000);
        pool(2);

        MockHttpServletResponse response = allocate(organization, 1000);

        assertThat(read(response, "$.code")).isEqualTo("INSUFFICIENT_VEHICLES");
    }

    /** What the operator is shown is what an allocation could take: the same rule, counted now. */
    @Test
    void thePoolCountLeavesOutWhatAnAllocationWouldRefuse() throws Exception {
        List<UUID> pool = pool(4);
        assertThat(openBlockingTicket(pool.get(0)).getStatus()).isEqualTo(201);
        jdbc().sql("UPDATE vehicle SET state = 'RESERVED' WHERE id = ?")
                .param(pool.get(1))
                .update();
        allocatedAlready(client(80), 1);

        MockHttpServletResponse response = send(get("/api/v1/vehicle-pool"), fleet, null);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(read(response, "$.availableVehicles")).isEqualTo("2");
    }

    @ParameterizedTest
    @CsvSource({
        "work-wheels-client-manager, maria",
        "work-wheels-employee, rui",
        "work-wheels-technician, carlos.mendes",
        "work-wheels-admin, ana"
    })
    void onlyTheFleetManagerReadsThePoolCount(String group, String subject) throws Exception {
        String token = TestTokens.token(subject, group);

        assertThat(send(get("/api/v1/vehicle-pool"), token, null).getStatus()).isEqualTo(403);
        assertThat(send(head("/api/v1/vehicle-pool"), token, null).getStatus()).isEqualTo(403);
    }

    @Test
    void thePoolCountNeedsAuthentication() throws Exception {
        assertThat(send(get("/api/v1/vehicle-pool"), null, null).getStatus()).isEqualTo(401);
    }

    @Test
    void aBodyThatIsNotJsonIsMalformed() throws Exception {
        assertThat(allocate(fleet, client(1), "{").getStatus()).isEqualTo(400);
    }

    /** The system picks: ids in the body are ignored. */
    @Test
    void theCallerCannotChooseVehicles() throws Exception {
        UUID organization = client(80);
        List<UUID> pool = pool(3);
        UUID elsewhere = fixtures().vehicle(client(80), "AVAILABLE", true, null);

        MockHttpServletResponse response =
                allocate(
                        fleet,
                        organization,
                        "{\"vehicleCount\":1,\"vehicleIds\":[\"" + elsewhere + "\"]}");

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(pool)
                .extracting(UUID::toString)
                .contains(
                        JsonPath.<String>read(
                                response.getContentAsString(), "$.allocatedVehicleIds[0]"));
    }

    @Test
    void unknownMalformedAndOperatorOrganizationsAreNotFound() throws Exception {
        pool(1);
        for (String id :
                List.of(
                        UUID.randomUUID().toString(),
                        "not-a-uuid",
                        "bf1e5b18-4b4e-42df-874e-899838608531")) {
            MockHttpServletResponse response = allocate(fleet, id, "{\"vehicleCount\":1}");
            assertThat(response.getStatus()).as(id).isEqualTo(404);
            assertThat(read(response, "$.code")).isEqualTo("ORGANIZATION_NOT_FOUND");
        }
        assertThat(eligible()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
        "work-wheels-client-manager,rui.tavares",
        "work-wheels-employee,marta.oliveira",
        "work-wheels-technician,carlos.mendes",
        "work-wheels-admin,platform.admin",
        "work-wheels-client-manager,nobody.example",
        "no-such-group,stranger.example"
    })
    void onlyTheFleetManagerAllocatesOrCreatesOrganizations(String group, String subject)
            throws Exception {
        UUID organization = client(80);
        pool(1);
        String token = TestTokens.token(subject, group);

        assertThat(allocate(token, organization, "{\"vehicleCount\":1}").getStatus())
                .isEqualTo(403);
        assertThat(allocate(token, UUID.randomUUID(), "{\"vehicleCount\":1}").getStatus())
                .as("no existence leak")
                .isEqualTo(403);
        assertThat(send(post("/api/v1/organizations"), token, "{\"name\":\"Nope\"}").getStatus())
                .isEqualTo(403);
        assertThat(countOf(organization)).isZero();
    }

    @Test
    void anUnauthenticatedRequestIsRefused() throws Exception {
        assertThat(allocate(null, client(80), "{\"vehicleCount\":1}").getStatus()).isEqualTo(401);
    }

    @Test
    void anIdentityThatAlsoHoldsAClientRoleStillAllocatesAsFleetManager() throws Exception {
        UUID organization = client(80);
        pool(1);
        String token =
                TestTokens.token(
                        "ines.duarte",
                        "work-wheels-fleet-manager",
                        "work-wheels-client-manager",
                        "work-wheels-admin");

        assertThat(allocate(token, organization, "{\"vehicleCount\":1}").getStatus())
                .isEqualTo(200);
    }

    @Test
    void allocatedVehiclesBecomeVisibleToTheirOrganizationOnly() throws Exception {
        UUID organization = client(80);
        List<UUID> pool = pool(3);
        String own = clientManagerOf(organization);
        String other = clientManagerOf(client(80));
        assertThat(send(get("/api/v1/vehicles"), own, null).getContentAsString()).isEqualTo("[]");

        allocated(organization, 3);

        List<String> seen =
                JsonPath.read(
                        send(get("/api/v1/vehicles"), own, null).getContentAsString(), "$[*].id");
        assertThat(seen)
                .containsExactlyInAnyOrderElementsOf(pool.stream().map(UUID::toString).toList());
        assertThat(send(get("/api/v1/vehicles"), other, null).getContentAsString()).isEqualTo("[]");
    }

    private String clientManagerOf(UUID organization) {
        String subject = "allocation-cm-" + UUID.randomUUID().toString().substring(0, 8);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                subject,
                List.of(
                        new pt.ua.workwheels.organization.api.Membership(
                                subject,
                                pt.ua.workwheels.organization.api.Role.CLIENT_MANAGER,
                                organization,
                                UUID.randomUUID(),
                                "Allocation",
                                "Synthetic")));
        return TestTokens.token(subject, "work-wheels-client-manager");
    }

    @Test
    void clientRolesSeeNeitherThePoolNorAnotherOrganizationsVehicles() throws Exception {
        UUID organization = FleetTestConfiguration.OTHER_ORGANIZATION;
        jdbc().sql(
                        "INSERT INTO organization (id, name, kind) VALUES (?, 'Clinica de Aveiro (WW-13)', 'CLIENT') ON CONFLICT DO NOTHING")
                .param(organization)
                .update();
        List<UUID> pool = pool(2);
        UUID elsewhere = fixtures().vehicle(client(80), "AVAILABLE", true, null);
        String manager = FleetTestConfiguration.otherClientManagerToken();

        MockHttpServletResponse list = send(get("/api/v1/vehicles"), manager, null);

        assertThat(list.getStatus()).isEqualTo(200);
        assertThat(list.getContentAsString())
                .doesNotContain(elsewhere.toString(), pool.get(0).toString());
        assertThat(send(get("/api/v1/vehicles/" + pool.get(0)), manager, null).getStatus())
                .isEqualTo(404);
        assertThat(send(get("/api/v1/vehicles/" + elsewhere), manager, null).getStatus())
                .isEqualTo(404);
        assertThat(send(get("/api/v1/vehicles"), TestTokens.employee(), null).getStatus())
                .isEqualTo(403);
    }

    /** WW-23: the effective quota is min(configured, F), read live; XD-07 keeps General at 0. */
    @Test
    void anAllocationRaisesFButNeverTheConfiguredQuota() throws Exception {
        MockHttpServletResponse created =
                send(
                        post("/api/v1/organizations"),
                        fleet,
                        "{\"name\":\"Quota " + UUID.randomUUID() + "\"}");
        assertThat(created.getStatus()).isEqualTo(201);
        UUID organization = UUID.fromString(read(created, "$.id"));
        UUID general = UUID.fromString(read(created, "$.defaultDepartmentId"));
        fixtures().hub(organization, "North", 10);
        pool(3);
        assertThat(quota(general))
                .extracting(q -> q.allocatedVehicles(), q -> q.effectiveQuota())
                .containsExactly(0, 0);

        allocated(organization, 3);

        assertThat(quota(general))
                .extracting(
                        q -> q.configuredQuota(),
                        q -> q.allocatedVehicles(),
                        q -> q.effectiveQuota())
                .containsExactly(0, 3, 0);
        jdbc().sql("UPDATE department SET quota = 5 WHERE id = ?").param(general).update();
        assertThat(quota(general).effectiveQuota()).isEqualTo(3);
    }

    /** AC3: the existing invitation flow, on its own; its failure does not touch the fleet. */
    @Test
    void theFirstClientManagerIsInvitedSeparatelyAndAProviderOutageKeepsTheAllocation()
            throws Exception {
        MockHttpServletResponse created =
                send(
                        post("/api/v1/organizations"),
                        fleet,
                        "{\"name\":\"Invite " + UUID.randomUUID() + "\"}");
        UUID organization = UUID.fromString(read(created, "$.id"));
        fixtures().hub(organization, "North", 10);
        pool(2);
        allocated(organization, 2);
        given(authentik.userExists(anyString())).willReturn(false);
        given(authentik.createInvitation(anyString(), any(), any()))
                .willThrow(
                        new org.springframework.web.client.ResourceAccessException(
                                "provider down"));
        String body =
                "{\"email\":\"first-"
                        + UUID.randomUUID()
                        + "@example.test\",\"name\":\"First Manager\",\"role\":\"CLIENT_MANAGER\",\"organizationId\":\""
                        + organization
                        + "\"}";

        MockHttpServletResponse down = send(post("/api/v1/invitations"), fleet, body);
        assertThat(down.getStatus()).as(down.getContentAsString()).isEqualTo(502);
        assertThat(read(down, "$.code")).isEqualTo("IDENTITY_PROVIDER_UNAVAILABLE");
        assertThat(countOf(organization)).isEqualTo(2);

        org.mockito.BDDMockito.willAnswer(call -> UUID.randomUUID())
                .given(authentik)
                .createInvitation(anyString(), any(), any());
        assertThat(send(post("/api/v1/invitations"), fleet, body).getStatus()).isEqualTo(201);
        assertThat(countOf(organization)).isEqualTo(2);
    }

    private DepartmentQuota quota(UUID department) {
        return TenantContext.system(() -> quotas.quotaOf(department).orElseThrow());
    }

    private <T> T asClient(UUID organization, java.util.function.Supplier<T> work) {
        return TenantContext.call(
                Scope.of(organization), () -> transaction.execute(status -> work.get()));
    }

    private UUID openTicket(UUID vehicle, boolean blocking) throws Exception {
        MockHttpServletResponse response =
                send(
                        post("/api/v1/tickets"),
                        fleet,
                        "{\"vehicleId\":\""
                                + vehicle
                                + "\",\"kind\":\"REPAIR\",\"priority\":\"P3\",\"blocking\":"
                                + blocking
                                + ",\"faultCategory\":\"BRAKES\",\"description\":\"Synthetic\"}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return UUID.fromString(read(response, "$.id"));
    }

    private UUID ticketOrganization(UUID ticket) {
        return jdbc().sql("SELECT organization_id FROM maintenance_ticket WHERE id = ?")
                .param(ticket)
                .query((rs, n) -> java.util.Optional.ofNullable(rs.getObject(1, UUID.class)))
                .single()
                .orElse(null);
    }
}
