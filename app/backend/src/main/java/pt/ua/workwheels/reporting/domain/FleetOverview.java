package pt.ua.workwheels.reporting.domain;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The fleet dashboard's counts (WW-26, FR-O3 monitoring and FR-O5). Pure: computed from one list of
 * vehicles, so each vehicle is counted once, in its one lifecycle state.
 *
 * @param byState every lifecycle state in the fleet's order, zero included (W26-D5)
 * @param active vehicles with the active flag, counted apart from the states (ADR 0013)
 * @param byType every vehicle type, zero included
 * @param clients one row per client organization; only the selected one under a client filter
 * @param unallocated vehicles without an organization; null (excluded, not 0) under a client filter
 *     (W26-D6)
 * @param otherOrganizations vehicles of an organization that is not a client; null under a client
 *     filter
 * @param shortages how many client rows are short (W26-D3)
 */
public record FleetOverview(
        DashboardFilter filter,
        long total,
        Map<String, Long> byState,
        long active,
        long inactive,
        Map<String, Long> byType,
        List<ClientCount> clients,
        Long unallocated,
        Long otherOrganizations,
        long shortages) {
    public FleetOverview {
        byState = Collections.unmodifiableMap(new LinkedHashMap<>(byState));
        byType = Collections.unmodifiableMap(new LinkedHashMap<>(byType));
        clients = List.copyOf(clients);
    }

    public static FleetOverview of(
            List<String> states,
            List<String> types,
            List<VehicleFacts> vehicles,
            List<Client> clients,
            DashboardFilter filter,
            ShortagePolicy policy) {
        List<VehicleFacts> counted = vehicles.stream().filter(filter::matches).toList();

        Map<String, Long> byState = zeros(states);
        Map<String, Long> byType = zeros(types);
        long active = 0;
        for (VehicleFacts v : counted) {
            // A state or type the lists do not name is still counted, so the groups always add up.
            byState.merge(v.state(), 1L, Long::sum);
            byType.merge(v.type(), 1L, Long::sum);
            if (v.active()) {
                active++;
            }
        }

        Set<UUID> clientIds = new HashSet<>();
        clients.forEach(c -> clientIds.add(c.id()));
        List<ClientCount> rows =
                clients.stream()
                        .filter(c -> filter.clientId() == null || filter.clientId().equals(c.id()))
                        .map(c -> row(c, counted, policy))
                        .toList();

        Long unallocated = null;
        Long other = null;
        if (filter.clientId() == null) {
            unallocated = counted.stream().filter(v -> v.organizationId() == null).count();
            other =
                    counted.stream()
                            .filter(v ->
                                    v.organizationId() != null
                                            && !clientIds.contains(v.organizationId()))
                            .count();
        }
        return new FleetOverview(
                filter,
                counted.size(),
                byState,
                active,
                counted.size() - active,
                byType,
                rows,
                unallocated,
                other,
                rows.stream().filter(ClientCount::shortage).count());
    }

    private static ClientCount row(Client client, List<VehicleFacts> counted, ShortagePolicy p) {
        List<VehicleFacts> own =
                counted.stream().filter(v -> client.id().equals(v.organizationId())).toList();
        long available = own.stream().filter(p::countsAsAvailable).count();
        return new ClientCount(
                client.id(), client.name(), own.size(), available, p.isShortage(available));
    }

    private static Map<String, Long> zeros(List<String> keys) {
        Map<String, Long> map = new LinkedHashMap<>();
        keys.forEach(k -> map.put(k, 0L));
        return map;
    }
}
