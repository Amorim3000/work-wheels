package pt.ua.workwheels.organization.adapter.web;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.application.HubQueryService;
import pt.ua.workwheels.organization.application.HubQueryService.HubDetails;
import pt.ua.workwheels.organization.application.HubService;
import pt.ua.workwheels.organization.domain.Hub;
import pt.ua.workwheels.organization.domain.HubNotFoundException;

/**
 * Hub REST API (WW-105, contracts/hubs-rest-api.md). Role gates live in SecurityConfiguration; the
 * tenant scope comes from the web filter and row-level security, so a hub of another organization
 * is simply not found.
 */
@RestController
@RequestMapping("/api/v1/hubs")
class HubController {
    private final HubService hubs;
    private final HubQueryService query;

    HubController(HubService hubs, HubQueryService query) {
        this.hubs = hubs;
        this.query = query;
    }

    /** Every field is nullable or text on purpose: the domain decides what is invalid (422). */
    record HubRequest(
            String organizationId,
            String name,
            String location,
            BigDecimal latitude,
            BigDecimal longitude,
            BigDecimal physicalCapacity) {}

    record CapacityRequest(BigDecimal physicalCapacity, Long version) {}

    record Warning(String code, String detail, long sumEffectiveCapacity, int allocatedVehicles) {}

    record HubResponse(
            UUID id,
            UUID organizationId,
            String name,
            String location,
            BigDecimal latitude,
            BigDecimal longitude,
            int physicalCapacity,
            Integer ruleCapacity,
            int effectiveCapacity,
            int currentCount,
            long version,
            List<Warning> warnings) {
        static HubResponse of(HubDetails details, CapacityDecision decision) {
            Hub h = details.hub();
            List<Warning> warnings =
                    decision != null && decision.marginWarning()
                            ? List.of(
                                    new Warning(
                                            "HUB_MARGIN_LOW",
                                            "Fewer than the margin of places would stay free: "
                                                    + decision.sumEffectiveCapacity()
                                                    + " effective places for "
                                                    + decision.allocatedVehicles()
                                                    + " allocated vehicles",
                                            decision.sumEffectiveCapacity(),
                                            decision.allocatedVehicles()))
                            : List.of();
            return new HubResponse(
                    h.id(),
                    h.organizationId(),
                    h.name(),
                    h.location(),
                    h.latitude(),
                    h.longitude(),
                    h.physicalCapacity(),
                    h.ruleCapacity(),
                    h.effectiveCapacity(),
                    details.currentCount(),
                    h.version(),
                    warnings);
        }
    }

    @PostMapping
    ResponseEntity<HubResponse> register(@RequestBody HubRequest request) {
        HubService.Result result =
                hubs.register(
                        request.organizationId(),
                        request.name(),
                        request.location(),
                        request.latitude(),
                        request.longitude(),
                        request.physicalCapacity());
        HubResponse body = HubResponse.of(result.hub(), result.decision());
        return ResponseEntity.created(URI.create("/api/v1/hubs/" + body.id())).body(body);
    }

    /**
     * Operator roles see every hub; client roles only their organization's. The filter narrows,
     * never widens: a client filtering by another organization gets an empty list. A malformed
     * filter matches no hub.
     */
    @GetMapping
    List<HubResponse> list(@RequestParam(required = false) String organizationId) {
        UUID filter = null;
        if (organizationId != null && !organizationId.isBlank()) {
            try {
                filter = UUID.fromString(organizationId.strip());
            } catch (IllegalArgumentException e) {
                return List.of();
            }
        }
        return query.listDetails(filter).stream().map(d -> HubResponse.of(d, null)).toList();
    }

    @GetMapping("/{id}")
    HubResponse get(@PathVariable UUID id) {
        return HubResponse.of(query.findDetails(id).orElseThrow(HubNotFoundException::new), null);
    }

    @PutMapping("/{id}/capacity")
    HubResponse changeCapacity(@PathVariable UUID id, @RequestBody CapacityRequest request) {
        HubService.Result result =
                hubs.changePhysicalCapacity(id, request.physicalCapacity(), request.version());
        return HubResponse.of(result.hub(), result.decision());
    }
}
