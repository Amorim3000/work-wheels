package pt.ua.workwheels.organization.adapter.web;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.application.HubQueryService.HubDetails;
import pt.ua.workwheels.organization.application.HubRuleCapacityService;
import pt.ua.workwheels.organization.application.UseRulesService;
import pt.ua.workwheels.organization.application.UseRulesService.Overview;
import pt.ua.workwheels.organization.application.UseRulesService.VehicleTypes;
import pt.ua.workwheels.organization.domain.FieldError;
import pt.ua.workwheels.organization.domain.UseRulesNotFoundException;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;
import tools.jackson.databind.JsonNode;

/**
 * WW-23 client-manager API (contracts/rules-http-api.md). Route gate: CLIENT_MANAGER only
 * (SecurityConfiguration; Jira AC6, reads restricted too, RQ-12). The organization always comes
 * from the caller's client-manager membership, and every call runs in that organization's tenant
 * scope, also for a caller who holds an operator role as well (finding F-04): an id of another
 * organization is then simply not found (404, no data).
 */
@RestController
@RequestMapping("/api/v1")
class RulesController {
    /** Bound on a deny-list request; the catalogue has a handful of types. */
    private static final int MAX_TYPES = 50;

    private final UseRulesService rules;
    private final HubRuleCapacityService ruleCapacity;
    private final MembershipService memberships;

    RulesController(
            UseRulesService rules,
            HubRuleCapacityService ruleCapacity,
            MembershipService memberships) {
        this.rules = rules;
        this.ruleCapacity = ruleCapacity;
        this.memberships = memberships;
    }

    record RulesResponse(
            UUID organizationId,
            long maxDurationMinutes,
            int minBatteryPercent,
            long turnaroundMinutes,
            long noShowMinutes,
            long depositAmountCents,
            String depositCurrency,
            long version) {
        static RulesResponse of(UseRules r) {
            return new RulesResponse(
                    r.organizationId(),
                    r.maxDuration().toMinutes(),
                    r.minBatteryPercent(),
                    r.turnaround().toMinutes(),
                    r.noShow().toMinutes(),
                    r.depositAmountCents(),
                    r.depositCurrency(),
                    r.version());
        }
    }

    record QuotaResponse(
            UUID departmentId, int configuredQuota, int allocatedVehicles, int effectiveQuota) {
        static QuotaResponse of(DepartmentQuota q) {
            return new QuotaResponse(
                    q.departmentId(),
                    q.configuredQuota(),
                    q.allocatedVehicles(),
                    q.effectiveQuota());
        }
    }

    record VehicleTypesResponse(
            UUID departmentId, SortedSet<String> restricted, SortedSet<String> allowed) {
        static VehicleTypesResponse of(UUID id, VehicleTypes t) {
            return new VehicleTypesResponse(id, t.restricted(), t.allowed());
        }
    }

    record DepartmentResponse(
            UUID id,
            String name,
            boolean isDefault,
            QuotaResponse quota,
            VehicleTypesResponse vehicleTypes) {}

    record OverviewResponse(
            UUID organizationId, RulesResponse rules, List<DepartmentResponse> departments) {
        static OverviewResponse of(Overview o) {
            return new OverviewResponse(
                    o.organizationId(),
                    RulesResponse.of(o.rules()),
                    o.departments().stream()
                            .map(d ->
                                    new DepartmentResponse(
                                            d.id(),
                                            d.name(),
                                            d.isDefault(),
                                            QuotaResponse.of(d.quota()),
                                            VehicleTypesResponse.of(d.id(), d.types())))
                            .toList());
        }
    }

    record Warning(String code, String detail, long sumEffectiveCapacity, int allocatedVehicles) {}

    record RuleCapacityResponse(
            UUID hubId,
            Integer ruleCapacity,
            int physicalCapacity,
            int effectiveCapacity,
            int currentCount,
            long version,
            List<Warning> warnings) {
        static RuleCapacityResponse of(HubDetails details, CapacityDecision decision) {
            var h = details.hub();
            List<Warning> warnings =
                    decision.marginWarning()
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
            return new RuleCapacityResponse(
                    h.id(),
                    h.ruleCapacity(),
                    h.physicalCapacity(),
                    h.effectiveCapacity(),
                    details.currentCount(),
                    h.version(),
                    warnings);
        }
    }

    /** The client manager's screen: rules, and each department's quota and vehicle types. */
    @GetMapping("/rules-of-use")
    OverviewResponse overview(Authentication auth) {
        UUID organization = organizationOf(auth);
        return in(organization, () -> OverviewResponse.of(rules.overview(organization)));
    }

    @GetMapping("/organizations/{organizationId}/rules")
    RulesResponse rules(@PathVariable UUID organizationId, Authentication auth) {
        UUID organization = own(organizationId, auth);
        return in(organization, () -> RulesResponse.of(rules.rules(organization)));
    }

    @PutMapping("/organizations/{organizationId}/rules")
    RulesResponse changeRules(
            @PathVariable UUID organizationId,
            @RequestBody(required = false) JsonNode body,
            Authentication auth) {
        List<FieldError> typeErrors = new ArrayList<>();
        BigDecimal max = number(body, "maxDurationMinutes", typeErrors);
        BigDecimal battery = number(body, "minBatteryPercent", typeErrors);
        BigDecimal turnaround = number(body, "turnaroundMinutes", typeErrors);
        BigDecimal noShow = number(body, "noShowMinutes", typeErrors);
        BigDecimal version = number(body, "version", typeErrors);
        Long versionValue = null;
        if (version != null) {
            try {
                versionValue = version.stripTrailingZeros().longValueExact();
            } catch (ArithmeticException e) {
                typeErrors.add(new FieldError("version", "must be a whole number"));
            }
        }
        if (!typeErrors.isEmpty()) {
            throw new UseRulesValidationException(typeErrors);
        }
        UUID organization = organizationOf(auth);
        String subject = Identity.subject(auth);
        Long expected = versionValue;
        // Under the caller's own scope another organization's id is not found, after validation.
        return in(
                organization,
                () ->
                        RulesResponse.of(
                                rules.changeRules(
                                        organizationId,
                                        max,
                                        battery,
                                        turnaround,
                                        noShow,
                                        expected,
                                        subject)));
    }

    @GetMapping("/departments/{departmentId}/quota")
    QuotaResponse quota(@PathVariable UUID departmentId, Authentication auth) {
        return in(organizationOf(auth), () -> QuotaResponse.of(rules.quota(departmentId)));
    }

    @PutMapping("/departments/{departmentId}/quota")
    QuotaResponse changeQuota(
            @PathVariable UUID departmentId,
            @RequestBody(required = false) JsonNode body,
            Authentication auth) {
        List<FieldError> typeErrors = new ArrayList<>();
        BigDecimal quota = number(body, "quota", typeErrors);
        if (!typeErrors.isEmpty()) {
            throw new UseRulesValidationException(typeErrors);
        }
        return in(
                organizationOf(auth),
                () -> QuotaResponse.of(rules.changeQuota(departmentId, quota)));
    }

    @GetMapping("/departments/{departmentId}/vehicle-types")
    VehicleTypesResponse vehicleTypes(@PathVariable UUID departmentId, Authentication auth) {
        return in(
                organizationOf(auth),
                () -> VehicleTypesResponse.of(departmentId, rules.vehicleTypes(departmentId)));
    }

    @PutMapping("/departments/{departmentId}/vehicle-types")
    VehicleTypesResponse changeVehicleTypes(
            @PathVariable UUID departmentId,
            @RequestBody(required = false) JsonNode body,
            Authentication auth) {
        List<String> restricted = strings(body, "restricted");
        return in(
                organizationOf(auth),
                () ->
                        VehicleTypesResponse.of(
                                departmentId, rules.changeRestrictions(departmentId, restricted)));
    }

    /** {@code {"ruleCapacity": n}} sets it; {@code {"ruleCapacity": null}} clears it. */
    @PutMapping("/hubs/{hubId}/rule-capacity")
    RuleCapacityResponse changeRuleCapacity(
            @PathVariable UUID hubId,
            @RequestBody(required = false) JsonNode body,
            Authentication auth) {
        if (body == null || !body.isObject() || !body.has("ruleCapacity")) {
            throw UseRulesValidationException.of(
                    "ruleCapacity", "is required: a whole number of at least 0, or null to clear");
        }
        JsonNode value = body.get("ruleCapacity");
        boolean clear = value.isNull();
        if (!clear && (!value.isNumber() || !finite(value))) {
            throw UseRulesValidationException.of(
                    "ruleCapacity", "must be a whole number of at least 0, or null to clear");
        }
        BigDecimal rule = clear ? null : value.decimalValue();
        return in(
                organizationOf(auth),
                () -> {
                    var result = ruleCapacity.change(hubId, clear, rule);
                    return RuleCapacityResponse.of(result.hub(), result.decision());
                });
    }

    // ---- helpers --------------------------------------------------------------------------

    /**
     * The organization of the caller's client-manager membership. The route gate already demands
     * the role; a token with the role but no membership in an organization is refused.
     */
    private UUID organizationOf(Authentication auth) {
        return memberships
                .findBySubjectAndRole(Identity.subject(auth), Role.CLIENT_MANAGER)
                .map(m -> m.organizationId())
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "No client-manager membership in an organization"));
    }

    /** The path organization when it is the caller's; another one is "not found" (XD-14). */
    private UUID own(UUID organizationId, Authentication auth) {
        UUID organization = organizationOf(auth);
        if (!organization.equals(organizationId)) {
            throw new UseRulesNotFoundException();
        }
        return organization;
    }

    /** Runs the call (and its transaction) in the caller's organization scope only. */
    private static <T> T in(UUID organization, Supplier<T> work) {
        return TenantContext.call(TenantContext.Scope.of(organization), work);
    }

    /** A JSON number as a decimal, null when absent or null; anything else is a field error. */
    private static BigDecimal number(JsonNode body, String field, List<FieldError> errors) {
        if (body == null || !body.isObject()) {
            return null;
        }
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber() || !finite(value)) {
            errors.add(new FieldError(field, "must be a number"));
            return null;
        }
        return value.decimalValue();
    }

    /**
     * A JSON number read as a double can be infinite (e.g. 1e400); it has no decimal value and must
     * be a field error, not a 500.
     */
    private static boolean finite(JsonNode value) {
        return !value.isFloatingPointNumber() || Double.isFinite(value.doubleValue());
    }

    private static List<String> strings(JsonNode body, String field) {
        JsonNode value = body == null || !body.isObject() ? null : body.get(field);
        if (value == null || !value.isArray() || value.size() > MAX_TYPES) {
            throw UseRulesValidationException.of(
                    field, "must be a list of at most " + MAX_TYPES + " vehicle types");
        }
        List<String> result = new ArrayList<>();
        for (JsonNode item : value) {
            if (!item.isString()) {
                throw UseRulesValidationException.of(field, "every entry must be a type name");
            }
            result.add(item.asString());
        }
        return result;
    }
}
