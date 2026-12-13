package pt.ua.workwheels.organization.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.domain.Hub;
import pt.ua.workwheels.organization.domain.HubRepository;

/** {@link Hubs} for other modules: a plain read in the caller's scope, never a decision. */
@Service
@Transactional(readOnly = true)
public class HubQueryService implements Hubs {
    private final HubRepository hubs;
    private final HubOccupancy occupancy;

    HubQueryService(HubRepository hubs, HubOccupancy occupancy) {
        this.hubs = hubs;
        this.occupancy = occupancy;
    }

    @Override
    public List<HubView> list(UUID organizationIdOrNull) {
        return views(hubs.list(organizationIdOrNull));
    }

    @Override
    public Optional<HubView> find(UUID hubId) {
        return hubs.find(hubId).map(h -> views(List.of(h)).get(0));
    }

    /** Hubs with their current count, for the operator API (organization-internal). */
    public List<HubDetails> details(List<Hub> list) {
        Map<UUID, Integer> counts = occupancy.vehiclesAt(list.stream().map(Hub::id).toList());
        return list.stream().map(h -> new HubDetails(h, counts.getOrDefault(h.id(), 0))).toList();
    }

    public List<HubDetails> listDetails(UUID organizationIdOrNull) {
        return details(hubs.list(organizationIdOrNull));
    }

    public Optional<HubDetails> findDetails(UUID hubId) {
        return hubs.find(hubId).map(h -> details(List.of(h)).get(0));
    }

    private List<HubView> views(List<Hub> list) {
        return details(list).stream().map(HubDetails::view).toList();
    }

    public record HubDetails(Hub hub, int currentCount) {
        HubView view() {
            return new HubView(
                    hub.id(),
                    hub.organizationId(),
                    hub.name(),
                    hub.latitude(),
                    hub.longitude(),
                    hub.effectiveCapacity(),
                    currentCount);
        }
    }
}
