package pt.ua.workwheels.organization.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.api.RuleDefaults;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;
import pt.ua.workwheels.organization.domain.Eligibility;
import pt.ua.workwheels.organization.domain.QuotaPolicy;
import pt.ua.workwheels.organization.domain.RuleChange;
import pt.ua.workwheels.organization.domain.UseRulesNotFoundException;
import pt.ua.workwheels.organization.domain.UseRulesRepository;
import pt.ua.workwheels.organization.domain.UseRulesRepository.DepartmentRow;
import pt.ua.workwheels.organization.domain.UseRulesRepository.StoredRules;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;
import pt.ua.workwheels.organization.domain.UseRulesVersionConflictException;

/**
 * WW-23: rules of use, department quotas and vehicle-type restrictions. Implements the published
 * contracts ({@link UseRulesApi}, {@link DepartmentQuotaQuery}, {@link UseRulesProvisioning}) and
 * the client-manager operations of the HTTP API.
 *
 * <p>Tenant scope: every read and write uses the scope bound before the transaction began
 * (row-level security on the WW-23 tables) and repeats it as an explicit filter on {@code
 * organization} and {@code department} (FR-018). No scope means nothing is visible (fail-closed).
 *
 * <p>Locks, in the global order of XD-17 ({@code organization → department → … → hub}): a quota
 * decision (a change here or {@link #lockQuota} for booking) takes the organization row {@code FOR
 * SHARE}, then the department row {@code FOR UPDATE}, and only then reads F. A writer of F that
 * takes the organization row {@code FOR UPDATE} (today {@code HubCapacity.admitAllocation}) waits
 * for an open quota decision; WW-13 allocation and WW-91 deallocation must do the same (obligation
 * recorded in the contract, not enforced here). Restrictions take the department row; rules use
 * their own row and an optimistic version.
 */
@Service
@Transactional
public class UseRulesService implements UseRulesApi, DepartmentQuotaQuery, UseRulesProvisioning {
    private static final int SUBJECT_MAX = 64;
    private final UseRulesRepository repository;
    private final HubOccupancy occupancy;
    private final VehicleTypeCatalogue catalogue;

    UseRulesService(
            UseRulesRepository repository, HubOccupancy occupancy, VehicleTypeCatalogue catalogue) {
        this.repository = repository;
        this.occupancy = occupancy;
        this.catalogue = catalogue;
    }

    /** Restrictions of a department and the resolved allowed set. */
    public record VehicleTypes(SortedSet<String> restricted, SortedSet<String> allowed) {}

    /** One department of the client manager's overview. */
    public record DepartmentOverview(
            UUID id, String name, boolean isDefault, DepartmentQuota quota, VehicleTypes types) {}

    /** What the client manager's screen shows in one read. */
    public record Overview(
            UUID organizationId, UseRules rules, java.util.List<DepartmentOverview> departments) {}

    // ---- published contract -------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public Optional<UseRules> rulesFor(UUID organizationId) {
        return visibleOrganization(organizationId)
                .flatMap(repository::findRules)
                .map(UseRulesService::toApi);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> eligibleTypes(UUID departmentId) {
        return vehicleTypes(visibleDepartment(departmentId)).allowed();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DepartmentQuota> quotaOf(UUID departmentId) {
        Visibility visible = visibility();
        if (visible.none() || departmentId == null) {
            return Optional.empty();
        }
        return repository.findDepartment(departmentId, visible.only()).map(this::quota);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DepartmentQuota> quotasOf(UUID organizationId) {
        if (visibleOrganization(organizationId).isEmpty()) {
            return List.of();
        }
        int allocated = occupancy.vehiclesAllocatedTo(organizationId);
        return repository.departmentsOf(organizationId).stream()
                .map(d -> quota(d.id(), organizationId, d.quota(), allocated))
                .toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public DepartmentQuota lockQuota(UUID departmentId) {
        return quota(lockForQuota(visibleDepartment(departmentId)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void ensureDefaultRules(UUID organizationId) {
        repository.insertRulesIfAbsent(organizationId, defaults(), Instant.now());
    }

    // ---- client-manager operations (HTTP; the caller's organization is the bound scope) ---

    @Transactional(readOnly = true)
    public UseRules rules(UUID organizationId) {
        return rulesFor(organizationId).orElseThrow(UseRulesNotFoundException::new);
    }

    /**
     * FR-005/FR-009: all four values or none, optimistic version. Repeating the stored values is
     * answered with the current state and changes nothing (XD-14), whatever the version.
     */
    public UseRules changeRules(
            UUID organizationId,
            BigDecimal maxDurationMinutes,
            BigDecimal minBatteryPercent,
            BigDecimal turnaroundMinutes,
            BigDecimal noShowMinutes,
            Long version,
            String subject) {
        RuleChange.Values values;
        try {
            values =
                    RuleChange.of(
                            maxDurationMinutes,
                            minBatteryPercent,
                            turnaroundMinutes,
                            noShowMinutes);
        } catch (UseRulesValidationException e) {
            throw version == null ? withVersionError(e) : e;
        }
        if (version == null) {
            throw UseRulesValidationException.of("version", "is required");
        }
        StoredRules current =
                visibleOrganization(organizationId)
                        .flatMap(repository::lockRules)
                        .orElseThrow(UseRulesNotFoundException::new);
        if (current.values().equals(values)) {
            return toApi(current);
        }
        if (current.version() != version) {
            throw new UseRulesVersionConflictException();
        }
        repository.updateRules(
                organizationId, values, current.version() + 1, Instant.now(), shorten(subject));
        return toApi(repository.findRules(organizationId).orElseThrow());
    }

    /** The client manager's screen: rules, and each department's quota and vehicle types. */
    @Transactional(readOnly = true)
    public Overview overview(UUID organizationId) {
        UseRules rules = rules(organizationId);
        int allocated = occupancy.vehiclesAllocatedTo(organizationId);
        var departments =
                repository.departmentsOf(organizationId).stream()
                        .map(d -> {
                            DepartmentRow row =
                                    new DepartmentRow(d.id(), organizationId, d.quota());
                            return new DepartmentOverview(
                                    d.id(),
                                    d.name(),
                                    d.isDefault(),
                                    quota(d.id(), organizationId, d.quota(), allocated),
                                    vehicleTypes(row));
                        })
                        .toList();
        return new Overview(organizationId, rules, departments);
    }

    @Transactional(readOnly = true)
    public DepartmentQuota quota(UUID departmentId) {
        return quotaOf(departmentId).orElseThrow(DepartmentNotFoundException::new);
    }

    /** FR-001/FR-002/FR-004: 0 ≤ quota ≤ F at the moment of the change; bookings are not read. */
    public DepartmentQuota changeQuota(UUID departmentId, BigDecimal rawQuota) {
        int quota = QuotaPolicy.parse(rawQuota);
        DepartmentRow locked = lockForQuota(visibleDepartment(departmentId));
        int allocated = occupancy.vehiclesAllocatedTo(locked.organizationId());
        QuotaPolicy.requireWithinAllocation(quota, allocated);
        if (quota != locked.quota()) {
            repository.updateQuota(departmentId, quota);
        }
        return quota(departmentId, locked.organizationId(), quota, allocated);
    }

    @Transactional(readOnly = true)
    public VehicleTypes vehicleTypes(UUID departmentId) {
        return vehicleTypes(visibleDepartment(departmentId));
    }

    /** FR-010: replaces the deny-list atomically under the department lock (finding F-03). */
    public VehicleTypes changeRestrictions(UUID departmentId, Collection<String> requested) {
        SortedSet<String> restricted =
                Eligibility.requireKnown(catalogue.vehicleTypes(), requested);
        DepartmentRow department =
                repository
                        .lockDepartment(departmentId, visibleFilter())
                        .orElseThrow(DepartmentNotFoundException::new);
        if (!new TreeSet<>(repository.restrictions(departmentId)).equals(restricted)) {
            repository.replaceRestrictions(departmentId, department.organizationId(), restricted);
        }
        return vehicleTypes(department);
    }

    // ---- internals ------------------------------------------------------------------------

    /** Organization share lock, then department update lock (XD-17); F is read after both. */
    private DepartmentRow lockForQuota(DepartmentRow seen) {
        UUID only = visibleFilter();
        if (!repository.lockOrganizationShared(seen.organizationId(), only)) {
            throw new DepartmentNotFoundException();
        }
        return repository
                .lockDepartment(seen.id(), only)
                .filter(d -> d.organizationId().equals(seen.organizationId()))
                .orElseThrow(DepartmentNotFoundException::new);
    }

    private DepartmentQuota quota(DepartmentRow d) {
        return quota(
                d.id(),
                d.organizationId(),
                d.quota(),
                occupancy.vehiclesAllocatedTo(d.organizationId()));
    }

    private static DepartmentQuota quota(
            UUID departmentId, UUID organizationId, int configured, int allocated) {
        return new DepartmentQuota(
                departmentId,
                organizationId,
                configured,
                allocated,
                QuotaPolicy.effective(configured, allocated));
    }

    private VehicleTypes vehicleTypes(DepartmentRow department) {
        Set<String> types = catalogue.vehicleTypes();
        SortedSet<String> restricted = new TreeSet<>(repository.restrictions(department.id()));
        restricted.retainAll(types);
        return new VehicleTypes(restricted, Eligibility.allowed(types, restricted));
    }

    private DepartmentRow visibleDepartment(UUID departmentId) {
        if (departmentId == null) {
            throw new DepartmentNotFoundException();
        }
        return repository
                .findDepartment(departmentId, visibleFilter())
                .orElseThrow(DepartmentNotFoundException::new);
    }

    /** The organization when the caller's scope may see it; empty otherwise or without scope. */
    private Optional<UUID> visibleOrganization(UUID organizationId) {
        Visibility visible = visibility();
        if (visible.none() || organizationId == null) {
            return Optional.empty();
        }
        return visible.only() == null || visible.only().equals(organizationId)
                ? Optional.of(organizationId)
                : Optional.empty();
    }

    /** The explicit filter for a scope that must exist; no scope sees no department. */
    private UUID visibleFilter() {
        Visibility visible = visibility();
        if (visible.none()) {
            throw new DepartmentNotFoundException();
        }
        return visible.only();
    }

    /**
     * What the caller's scope may see: nothing ({@code none}, no scope bound: fail-closed), every
     * organization ({@code only == null}) or one organization ({@code only}).
     */
    private record Visibility(boolean none, UUID only) {}

    private static Visibility visibility() {
        TenantContext.Scope scope = TenantContext.current();
        if (scope == null) {
            return new Visibility(true, null);
        }
        return new Visibility(false, scope.allOrganizations() ? null : scope.organizationId());
    }

    private static RuleChange.Values defaults() {
        return new RuleChange.Values(
                Math.toIntExact(RuleDefaults.MAX_DURATION.toMinutes()),
                RuleDefaults.MIN_BATTERY_PERCENT,
                Math.toIntExact(RuleDefaults.TURNAROUND.toMinutes()),
                Math.toIntExact(RuleDefaults.NO_SHOW.toMinutes()));
    }

    private static UseRules toApi(StoredRules s) {
        return new UseRules(
                s.organizationId(),
                s.version(),
                java.time.Duration.ofMinutes(s.values().maxDurationMinutes()),
                s.values().minBatteryPercent(),
                java.time.Duration.ofMinutes(s.values().turnaroundMinutes()),
                java.time.Duration.ofMinutes(s.values().noShowMinutes()),
                RuleDefaults.DEPOSIT_CENTS,
                RuleDefaults.DEPOSIT_CURRENCY);
    }

    private static UseRulesValidationException withVersionError(UseRulesValidationException e) {
        var fields = new java.util.ArrayList<>(e.fields());
        fields.add(new pt.ua.workwheels.organization.domain.FieldError("version", "is required"));
        return new UseRulesValidationException(fields);
    }

    private static String shorten(String subject) {
        return subject == null || subject.length() <= SUBJECT_MAX
                ? subject
                : subject.substring(0, SUBJECT_MAX);
    }
}
