> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](../spec.md) status line.

# Contract: `organization.api` rules of use, eligibility and department quota

**Producer:** WW-23. **Consumers:** WW-30 (booking: rules, allowed types, quota lock), WW-31 (modify/extend: current rules), WW-29 (search: rules, allowed types, horizon), WW-87 (deposit, no-show, minimum battery), WW-24 (quota read), WW-118 (overtime and overdue defaults). WW-105 does not read margin A here: its live value is WW-105's `organization.hub_margin` (per organization, default 0.75); `RuleDefaults` only holds that 0.75 default.
**Status:** Engineering recommendation, to be published on day 1 of implementation once the consumers' owners agree (Developer contract with WW-30/WW-31/WW-87 owner — Afonso Amorim in his WW-30 developer role — and with WW-29, WW-24, WW-105, WW-118). Product semantics carry their provenance from [spec.md](../spec.md).

Consumers code against these interfaces only (ADR 0001; `ArchitectureTest.otherModulesUseOnlyOrganizationApi`). They never read the organization tables directly.

## Types (package `pt.ua.workwheels.organization.api`)

```java
/** Rule values of one client organization at one version. Immutable. */
public record UseRules(
        UUID organizationId,
        long version,                // increases on every change; WW-30 may store it as information only (XD-09)
        Duration maxDuration,        // BR3, default 120 min
        int minBatteryPercent,       // BR4, default 20
        Duration turnaround,         // BR22, default 10 min
        Duration noShow,             // BR21, default 15 min
        long depositAmountCents,     // BR12, 1000 (EUR); official default, not editable in WW-23
        String depositCurrency) {}   // "EUR"

/** Quota of one department (XD-07). */
public record DepartmentQuota(
        UUID departmentId,
        UUID organizationId,
        int configuredQuota,         // stored value, >= 0
        int allocatedVehicles,       // F, from WW-105's count port (XD-02)
        int effectiveQuota) {}       // min(configuredQuota, allocatedVehicles); what booking enforces

/** Table 3.1 Organisation-scope defaults: the single source (FR-008). */
public final class RuleDefaults { /* MAX_DURATION, MIN_BATTERY_PERCENT, TURNAROUND, NO_SHOW,
    DEPOSIT_CENTS, BOOKING_HORIZON, OVERTIME_GRACE, OVERTIME_RATE_CENTS_PER_15_MIN,
    OVERDUE_FACTOR, HUB_MARGIN_DEFAULT = 0.75 (default only: the value in use is WW-105's
    organization.hub_margin, per organization) */ }

/** Shared vehicle-type catalogue, moved from fleet.domain (Developer contract with the fleet owner). */
public enum VehicleType { ELECTRIC_BIKE, CARGO_BIKE }   // values still "proposed, not confirmed by the PO"

public interface UseRulesApi {
    /** Current rules of the organization. Empty for an unknown organization or one outside the caller's scope. */
    Optional<UseRules> rulesFor(UUID organizationId);

    /**
     * Vehicle-type eligibility (XD-10), fully resolved: catalogue minus the department's restrictions.
     * No restrictions → every type; every type restricted → empty set (no new booking).
     * Consumers never interpret restriction rows themselves. Fail-closed: a department that does not
     * exist or is outside the caller's scope throws DepartmentNotFoundException; it never yields
     * "every type" because RLS hid its restriction rows.
     */
    Set<VehicleType> eligibleTypes(UUID departmentId);

    /**
     * Read-only quota, for reporting (WW-24). No lock. Always returns BOTH configuredQuota and
     * effectiveQuota = min(configured, F), plus F, never a single quota value (XD-07): WW-24 shows
     * usage against the effective quota and the configured one when they differ.
     */
    Optional<DepartmentQuota> quotaOf(UUID departmentId);

    /**
     * Locks the department row (SELECT ... FOR UPDATE) and returns its quota with F and the effective value.
     * Must run inside the caller's transaction (Propagation.MANDATORY); throws
     * IllegalTransactionStateException otherwise. The lock is held until the caller commits or
     * rolls back, so a concurrent booking or quota change in the same department waits (ADR 0003).
     * Throws a not-found exception (no data) for a department outside the caller's scope.
     */
    DepartmentQuota lockQuota(UUID departmentId);
}
```

## As implemented (2026-12-12, branch `WW-23-rules-of-use`)

Published in `organization.api`. Differences from the draft above, each an engineering decision for the consumers' owners to confirm (T002 is still open):

| Draft | Implemented | Why |
| --- | --- | --- |
| `Set<VehicleType> eligibleTypes` with the enum moved to `organization.api` (T005) | `Set<String> eligibleTypes(UUID departmentId)`; the catalogue is the port `VehicleTypeCatalogue.vehicleTypes()`, implemented by the fleet (`fleet/application/FleetVehicleTypes`, from `fleet.domain.VehicleType`) | Moving the enum changes the fleet module's code and needs its owner. A port keeps one catalogue (the fleet's) without a move and without a second list. Fleet owner to confirm. |
| `quotaOf` on `UseRulesApi` | `DepartmentQuotaQuery.quotaOf(UUID) → Optional<DepartmentQuota>` (read-only, T009b); `UseRulesApi` keeps `rulesFor`, `eligibleTypes`, `lockQuota` | Reporting (WW-24) never sees `lockQuota` |
| `lockQuota`: department `FOR UPDATE` | organization `FOR SHARE`, then department `FOR UPDATE` (`Propagation.MANDATORY`) | F must not change while a booking holds the quota: an allocation takes the organization `FOR UPDATE` (WW-105 `admitAllocation`), so it waits for the booking, and the booking reads a stable F. Same order as XD-17 (organization before department), so no inversion. Proven by `UseRulesConcurrencyIT.anAllocationWaitsForABookingThatLockedTheQuotaSoFCannotChangeUnderIt` and its negative control. **WW-30 owner to be told** (lock contract change). |
| `lockQuota` "throws a not-found exception" | `DepartmentNotFoundException` (`organization.api`); also thrown by `eligibleTypes` (fail-closed) | |
| — | `UseRulesProvisioning.ensureDefaultRules(org)` (`MANDATORY`): inserts the Table 3.1 row if absent, never overwrites | used by `Organizations.createClient`, `DevSeeder` and the synthetic loader |
| — | `RuleDefaults.rulesFor(org)` gives the defaults as a `UseRules` at version 0 | |

Obligations and caveats (from the independent reviews of 2026-12-12):

- F is stable during `lockQuota` only against writers that take the organization row `FOR UPDATE`. WW-105's `admitAllocation` does; WW-13 (allocation) and WW-91 (deallocation, which needs no capacity check) have no product caller yet and **must** change F under that lock. To be agreed with their owners; WW-23 cannot enforce it.
- After `lockQuota`, a caller must not take the organization row `FOR UPDATE` in the same transaction (`admitAllocation`, hub registration, capacity or rule-capacity changes, `changeHub`): two bookings doing that upgrade deadlock (40P01).
- Several departments in one transaction: lock in ascending id order.
- `lockQuota` needs a read-write transaction; `DepartmentNotFoundException` from `lockQuota` or `eligibleTypes` marks the caller's transaction rollback-only (WW-30 should treat it as a refusal of the whole booking).

Lock order with WW-23 in it: `organization (FOR SHARE: quota change, lockQuota; FOR UPDATE: allocation, hub capacity) → department (FOR UPDATE) → … → hub`. A quota change, a restriction change and `lockQuota` take the same department row; a rule change locks only its `use_rules` row; a hub rule capacity change is WW-105's `changeRuleCapacity` (organization → hub).

## Behaviour guarantees

1. **Defaults.** A client organization that never changed a rule returns the Table 3.1 defaults (120 min, 20 %, 10 min, 15 min, €10). `RuleDefaults` is the only place these numbers appear in code, traced to `product-baseline.md` by a test.
2. **Tenant scope.** All methods obey `TenantContext` and row-level security (ADR 0016, XD-16). Under an organization scope, another organization's ids behave as unknown (empty / not found). Booking runs under the employee's organization scope, so it can only lock its own departments.
3. **Lock order (XD-17).** WW-30: account `FOR SHARE` → `lockQuota` (department) → vehicle. WW-31: account `FOR SHARE` → `lockQuota` → booking → vehicle. A quota change by WW-23 takes organization `FOR SHARE` → the same department row, so a booking counts either the old or the new quota.
4. **Quota semantics (XD-07).** WW-30 accepts a new booking only if the department's peak simultaneity over the requested half-open interval, including the new booking and excluding turnaround, stays ≤ `effectiveQuota`. The algorithm and its tests are WW-30's. Counted interval (XD-22, Pending PO approval; Developer contract with WW-30): an early return frees the quota at the actual end; a late or Overdue trip never extends the counted interval; an approved extension uses the new interval. Lowering a quota never changes accepted bookings.
5. **Snapshot (XD-09).** `UseRules` is immutable. At acceptance WW-30 stores on the booking: department, vehicle type, maximum duration, minimum battery, turnaround, no-show, deposit (version as information only). Later changes apply only to new bookings. WW-87 uses the booking's own minimum battery, deposit and no-show; the start deadline is min(start + no-show, end) (Reviewer decision, XD-09). Accepted type eligibility is kept across later restrictions and transfers (Pending PO approval as a BR4 clarification). Current vehicle state, blocking faults, telemetry (D-02), account status, allocation and current hub capacity still apply. WW-23 keeps no history of old versions.
6. **Modify/extend (WW-31, D-09).** The resulting interval is revalidated against the current `rulesFor`, `eligibleTypes` and `lockQuota`, atomically; on failure the original booking stays unchanged; the department never changes (BR19). How the snapshot is updated after a successful change is agreed between WW-30 and WW-31.
7. **No enforcement.** These methods answer questions; they never refuse a booking. Refusal codes (`QUOTA_EXCEEDED`, `MAX_DURATION`, …) stay with WW-30 (ADR 0003).
8. **Consistency within a booking transaction.** `rulesFor` and `eligibleTypes` read committed data in the caller's transaction. A rule change that commits after the booking read them does not affect that booking.

## Not in this contract

- Hub rule capacity is not read through this interface. It reaches consumers as the hub's **effective capacity** in WW-105's hub query; BR11 and the current effective capacity at return are WW-105's (WW-88 consumes them, never a value stored in the booking).
- The BR11/BR23 check and its locking: WW-105 (XD-01, XD-03).
- Current quota use (simultaneous bookings): booking module (WW-30), reported by WW-24.
- User/account eligibility (account active, role allowed to book): WW-86, WW-22 (XD-10).

## Change control

Once published, a change to these signatures needs agreement from the WW-29, WW-30, WW-31, WW-87, WW-24, WW-105 and WW-118 owners.
