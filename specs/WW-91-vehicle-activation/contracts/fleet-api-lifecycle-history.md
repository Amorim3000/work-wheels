> Status: Draft — review consolidated 2026-12-07; not approved.

# C3 — `fleet.api` lifecycle history query (owner: WW-91; consumer: WW-90)

**Proposed.** Field list: Reviewer decision ([Q11](../review-questions.md#q11-history-details)). Query shape: Developer contract with the WW-90 owner. Allocation history for per-organization KPIs: WW-91 writes an ALLOCATED entry inside WW-13's allocation operation (merge after WW-13); Developer contract with WW-13 and WW-90.

## Shape (package `pt.ua.workwheels.fleet.api`)

```java
public interface VehicleLifecycleHistory {
    /** Entries with from <= changedAt < to, ordered by vehicle then vehicleVersion. Tenant scope of the caller applies (RLS). */
    List<VehicleLifecycleChange> changesBetween(Instant from, Instant to);

    /** The last entry before `at` per vehicle (a transition, REGISTER or BASELINE), to know each vehicle's state and flag at the period start. */
    List<VehicleLifecycleChange> latestBefore(Instant at);
}

public record VehicleLifecycleChange(
        UUID vehicleId,
        UUID organizationId,      // organization at the time of the change
        long vehicleVersion,      // version after the change; deterministic order
        Instant changedAt,
        ActorKind actorKind,      // USER or SYSTEM
        String actorSubject,      // OIDC subject for USER; null for SYSTEM
        String cause,             // ACTIVATE, DEACTIVATE, RETIRE, REGISTER, BASELINE, ALLOCATED, DEALLOCATED (FR-006a), or another story's cause (e.g. BLOCKING_FAULT, MAINTENANCE_RELEASED with the WW-35 ticket id)
        String fromState, String toState,   // null fromState only for REGISTER/BASELINE
        Boolean fromActive, boolean toActive) {
    public enum ActorKind { USER, SYSTEM }
}
```

States are plain strings, as in PR #84's `VehicleSnapshot`, so callers do not depend on `fleet.domain`.

## Guarantees

- **Completeness:** one entry per change of state or active flag on any path, written in the same transaction as the change (FR-010), plus one REGISTER entry per new vehicle and one BASELINE entry per vehicle existing at migration. REGISTER and BASELINE are initial entries, not transitions; no earlier history is invented.
- **Append-only:** entries are never updated or deleted.
- **Half-open intervals:** `[from, to)`, consistent with booking intervals (BR1).
- **Tenant scope:** an organization-scoped caller sees only rows of its organization at the time of the change. Operator and system scope see all rows (V7 policy pattern).
- **No personal data beyond the OIDC subject.** WW-90 must not expose it in KPI output.
- **KPIs it supports (ADR 0013, unchanged):** utilization = time in use during active periods ÷ time active; availability = time available during active periods ÷ time active; uses per vehicle-day = trips started ÷ active vehicle-days. Time before a vehicle's first entry is unknown, never zero. These are not WW-24's quota usage.

## As implemented (2026-12-12)

- The record also has `UUID ticketId`, after `actorSubject`: the ticket behind `BLOCKING_FAULT` and `MAINTENANCE_RELEASED`, else null.
- `changedAt` is stamped by fleet when it writes the entry, so it follows the version order. `actorSubject` null means `SYSTEM`.
- **`actorSubject` and `ticketId` are operator-only.** Row-level security limits which rows an organization sees, not which columns: a report shown to a client organization must drop both.
- `ALLOCATED` is reserved: no allocation operation exists yet (WW-13).
