package pt.ua.workwheels.reporting.adapter.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pt.ua.workwheels.reporting.application.FleetDashboard;
import pt.ua.workwheels.reporting.domain.ClientCount;
import pt.ua.workwheels.reporting.domain.FleetOverview;

/**
 * Lists (not maps) so the order of states and types is part of the contract. {@code
 * shortageThreshold} lets the screen word the shortage (W26-D3). {@code unallocated} and {@code
 * otherOrganizations} are null when a client filter excludes them (not 0).
 */
record FleetDashboardResponse(
        Instant generatedAt,
        Filter filter,
        long total,
        List<StateCount> byState,
        long active,
        long inactive,
        List<TypeCount> byType,
        List<ClientRow> clients,
        Long unallocated,
        Long otherOrganizations,
        long shortages,
        int shortageThreshold,
        List<ClientOption> clientOptions,
        List<String> typeOptions) {
    record Filter(UUID clientId, String type) {}

    record StateCount(String state, long count) {}

    record TypeCount(String type, long count) {}

    record ClientRow(UUID id, String name, long total, long available, boolean shortage) {}

    record ClientOption(UUID id, String name) {}

    static FleetDashboardResponse of(FleetDashboard dashboard) {
        FleetOverview o = dashboard.overview();
        return new FleetDashboardResponse(
                dashboard.generatedAt(),
                new Filter(o.filter().clientId(), o.filter().type()),
                o.total(),
                o.byState().entrySet().stream()
                        .map(e -> new StateCount(e.getKey(), e.getValue()))
                        .toList(),
                o.active(),
                o.inactive(),
                o.byType().entrySet().stream()
                        .map(e -> new TypeCount(e.getKey(), e.getValue()))
                        .toList(),
                o.clients().stream().map(FleetDashboardResponse::row).toList(),
                o.unallocated(),
                o.otherOrganizations(),
                o.shortages(),
                dashboard.shortageThreshold(),
                dashboard.clientOptions().stream()
                        .map(c -> new ClientOption(c.id(), c.name()))
                        .toList(),
                dashboard.typeOptions());
    }

    private static ClientRow row(ClientCount c) {
        return new ClientRow(c.clientId(), c.name(), c.total(), c.available(), c.shortage());
    }
}
