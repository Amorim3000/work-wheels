package pt.ua.workwheels.booking.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;

class SearchAvailabilityTest {
    @Test
    void reportsEveryInvalidFieldBeforeLookingUpTheHub() {
        var memberships = mock(MembershipService.class);
        var types = mock(VehicleTypeCatalogue.class);
        when(memberships.bookingDepartmentOf("employee"))
                .thenReturn(Optional.of(UUID.randomUUID()));
        when(types.vehicleTypes()).thenReturn(Set.of("ELECTRIC_BIKE"));
        var search =
                new SearchAvailability(
                        mock(BookingStore.class),
                        memberships,
                        mock(UseRulesApi.class),
                        mock(DepartmentQuotaQuery.class),
                        mock(Hubs.class),
                        types,
                        mock(HubVehicles.class),
                        mock(AvailabilityService.class),
                        Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC),
                        transactions());
        var error =
                assertThrows(
                        BookingValidationException.class,
                        () ->
                                search.search(
                                        new SearchAvailability.Command(
                                                "employee",
                                                UUID.randomUUID(),
                                                "bad",
                                                "UNKNOWN",
                                                "yesterday",
                                                "x")));
        assertEquals("VALIDATION_FAILED", error.code());
        assertEquals(
                Set.of("hubId", "type", "start", "durationMinutes"),
                error.fields().stream()
                        .map(BookingValidationException.FieldError::field)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void quotaRefusalPrecedesVehicleEvaluationAndNeverSuggestsAnotherHub() {
        var organizationId = UUID.randomUUID();
        var department = UUID.randomUUID();
        var hubId = UUID.randomUUID();
        var memberships = mock(MembershipService.class);
        var rulesApi = mock(UseRulesApi.class);
        var quotas = mock(DepartmentQuotaQuery.class);
        var hubs = mock(Hubs.class);
        var types = mock(VehicleTypeCatalogue.class);
        var store = mock(BookingStore.class);
        var fleet = mock(HubVehicles.class);
        var alternatives = mock(AvailabilityService.class);
        when(memberships.bookingDepartmentOf("employee")).thenReturn(Optional.of(department));
        when(types.vehicleTypes()).thenReturn(Set.of("ELECTRIC_BIKE"));
        when(rulesApi.rulesFor(organizationId))
                .thenReturn(
                        Optional.of(
                                new pt.ua.workwheels.organization.api.UseRules(
                                        organizationId,
                                        1,
                                        java.time.Duration.ofMinutes(120),
                                        20,
                                        java.time.Duration.ofMinutes(10),
                                        java.time.Duration.ofMinutes(15),
                                        0,
                                        "EUR")));
        var hub =
                new pt.ua.workwheels.organization.api.HubView(
                        hubId, organizationId, "Clinic", null, null, 10, 0);
        when(hubs.find(hubId)).thenReturn(Optional.of(hub));
        when(quotas.quotaOf(department))
                .thenReturn(
                        Optional.of(
                                new pt.ua.workwheels.organization.api.DepartmentQuota(
                                        department, organizationId, 0, 0, 0)));
        when(alternatives.computeAlternativesSafe(
                        organizationId,
                        department,
                        hub,
                        "ELECTRIC_BIKE",
                        Instant.parse("2026-12-16T12:00:00Z"),
                        java.time.Duration.ofMinutes(30),
                        pt.ua.workwheels.booking.domain.BookingRefusalCode.QUOTA_EXCEEDED,
                        false))
                .thenReturn(new AvailabilityService.Alternatives(null, java.util.List.of()));
        var search =
                new SearchAvailability(
                        store,
                        memberships,
                        rulesApi,
                        quotas,
                        hubs,
                        types,
                        fleet,
                        alternatives,
                        Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC),
                        transactions());
        var result =
                search.search(
                        new SearchAvailability.Command(
                                "employee",
                                organizationId,
                                hubId.toString(),
                                "ELECTRIC_BIKE",
                                "2026-12-16T12:00:00Z",
                                "30"));
        assertEquals("QUOTA_EXCEEDED", result.reason());
        assertEquals(java.util.List.of(), result.vehicles());
        org.mockito.Mockito.verifyNoInteractions(fleet);
    }

    @Test
    void durationOverMaximumJoinsOtherFieldErrors() {
        var organizationId = UUID.randomUUID();
        var memberships = mock(MembershipService.class);
        var types = mock(VehicleTypeCatalogue.class);
        var rulesApi = mock(UseRulesApi.class);
        when(memberships.bookingDepartmentOf("employee"))
                .thenReturn(Optional.of(UUID.randomUUID()));
        when(types.vehicleTypes()).thenReturn(Set.of("ELECTRIC_BIKE"));
        when(rulesApi.rulesFor(organizationId))
                .thenReturn(
                        Optional.of(
                                new pt.ua.workwheels.organization.api.UseRules(
                                        organizationId,
                                        1,
                                        java.time.Duration.ofMinutes(120),
                                        20,
                                        java.time.Duration.ofMinutes(10),
                                        java.time.Duration.ofMinutes(15),
                                        0,
                                        "EUR")));
        var search =
                new SearchAvailability(
                        mock(BookingStore.class),
                        memberships,
                        rulesApi,
                        mock(DepartmentQuotaQuery.class),
                        mock(Hubs.class),
                        types,
                        mock(HubVehicles.class),
                        mock(AvailabilityService.class),
                        Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC),
                        transactions());
        var error =
                assertThrows(
                        BookingValidationException.class,
                        () ->
                                search.search(
                                        new SearchAvailability.Command(
                                                "employee",
                                                organizationId,
                                                "bad",
                                                "ELECTRIC_BIKE",
                                                "2026-12-16T12:00:00Z",
                                                "121")));
        assertEquals(
                Set.of("hubId", "durationMinutes"),
                error.fields().stream()
                        .map(BookingValidationException.FieldError::field)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void anEmptyCandidateSetDoesNotReadTelemetryAgain() {
        var organizationId = UUID.randomUUID();
        var department = UUID.randomUUID();
        var hubId = UUID.randomUUID();
        var memberships = mock(MembershipService.class);
        var rulesApi = mock(UseRulesApi.class);
        var quotas = mock(DepartmentQuotaQuery.class);
        var hubs = mock(Hubs.class);
        var types = mock(VehicleTypeCatalogue.class);
        var fleet = mock(HubVehicles.class);
        var availability = mock(AvailabilityService.class);
        when(memberships.bookingDepartmentOf("employee")).thenReturn(Optional.of(department));
        when(types.vehicleTypes()).thenReturn(Set.of("ELECTRIC_BIKE"));
        when(rulesApi.rulesFor(organizationId))
                .thenReturn(
                        Optional.of(
                                new pt.ua.workwheels.organization.api.UseRules(
                                        organizationId,
                                        1,
                                        java.time.Duration.ofMinutes(120),
                                        20,
                                        java.time.Duration.ofMinutes(10),
                                        java.time.Duration.ofMinutes(15),
                                        0,
                                        "EUR")));
        var hub =
                new pt.ua.workwheels.organization.api.HubView(
                        hubId, organizationId, "Clinic", null, null, 10, 0);
        when(hubs.find(hubId)).thenReturn(Optional.of(hub));
        when(quotas.quotaOf(department))
                .thenReturn(
                        Optional.of(
                                new pt.ua.workwheels.organization.api.DepartmentQuota(
                                        department, organizationId, 1, 1, 1)));
        when(fleet.candidates(hubId, "ELECTRIC_BIKE")).thenReturn(java.util.List.of());
        when(availability.toVehicleFacts(
                        org.mockito.ArgumentMatchers.eq(organizationId),
                        org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.eq(true)))
                .thenReturn(java.util.List.of());
        var search =
                new SearchAvailability(
                        mock(BookingStore.class),
                        memberships,
                        rulesApi,
                        quotas,
                        hubs,
                        types,
                        fleet,
                        availability,
                        Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC),
                        transactions());
        search.search(
                new SearchAvailability.Command(
                        "employee",
                        organizationId,
                        hubId.toString(),
                        "ELECTRIC_BIKE",
                        "2026-12-16T12:00:00Z",
                        "30"));
        org.mockito.Mockito.verify(availability)
                .toVehicleFacts(
                        org.mockito.ArgumentMatchers.eq(organizationId),
                        org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.eq(true));
    }

    private static org.springframework.transaction.PlatformTransactionManager transactions() {
        return mock(org.springframework.transaction.PlatformTransactionManager.class);
    }
}
