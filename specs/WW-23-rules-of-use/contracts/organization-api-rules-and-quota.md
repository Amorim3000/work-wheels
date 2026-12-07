> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: `organization.api` rules of use, eligibility and department quota

**Producer:** WW-23. **Consumers:** WW-30 (booking: rules, eligibility, quota lock), WW-29 (search: rules, eligibility), WW-87 (deposit, no-show, minimum battery), WW-24 (quota read).
**Status:** proposed, to be published on day 1 of implementation once the consumers' owners agree. Shapes below are engineering proposals, pending review; product values marked `[NEEDS CLARIFICATION]` follow [review-questions.md](../review-questions.md).

Consumers code against these interfaces only (ADR 0001; `ArchitectureTest.otherModulesUseOnlyOrganizationApi`). They never read the organization tables directly.

## Types (package `pt.ua.workwheels.organization.api`)

```java
/** Rule values of one client organization at one version. Immutable. */
public record UseRules(
        UUID organizationId,
        long version,                // increases on every change; WW-30 may store it with the snapshot
        Duration maxDuration,        // BR3, default 120 min
        int minBatteryPercent,       // BR4, default 20
        Duration turnaround,         // BR22, default 10 min
        Duration noShow,             // BR21, default 15 min
        long depositAmountCents,     // BR12, default 1000; currency EUR (RQ-05)
        String depositCurrency) {}   // "EUR"

/** Quota of one department as stored. */
public record DepartmentQuota(
        UUID departmentId,
        UUID organizationId,
        int quota) {}                // semantics of a department never set: RQ-07
                                     // [NEEDS CLARIFICATION]; the field may become nullable

public interface UseRulesApi {
    /** Current rules of the organization. Empty for an unknown organization or one outside the caller's scope. */
    Optional<UseRules> rulesFor(UUID organizationId);

    /**
     * The vehicle types the department may use, fully resolved: consumers never interpret
     * "no entries" themselves (RQ-08 decides how an empty configuration resolves).
     * Type codes are the fleet's type names (RQ-13).
     */
    Set<String> eligibleTypes(UUID departmentId);

    /** Read-only quota, for reporting (WW-24). No lock. */
    Optional<DepartmentQuota> quotaOf(UUID departmentId);

    /**
     * Locks the department row (SELECT ... FOR UPDATE) and returns its quota.
     * Must run inside the caller's transaction (Propagation.MANDATORY); throws
     * IllegalTransactionStateException otherwise. The lock is held until the caller commits or
     * rolls back, so a concurrent booking or quota change in the same department waits (ADR 0003).
     * Throws a not-found exception (no data) for a department outside the caller's scope.
     */
    DepartmentQuota lockQuota(UUID departmentId);
}
```

## Behaviour guarantees

1. **Defaults.** A client organization that never changed a rule returns the Table 3.1 defaults (120 min, 20%, 10 min, 15 min, €10). The defaults have a single source in the code, traced to `product-baseline.md`.
2. **Tenant scope.** All methods obey `TenantContext` and row-level security (ADR 0016). Under an organization scope, another organization's ids behave as unknown (empty / not found). Booking runs under the employee's organization scope, so it can only lock its own departments.
3. **Lock order (proposed).** WW-30 calls `lockQuota` first, then locks the vehicle (ADR 0003 order: department row before counting, then vehicle). A quota change made by WW-23 locks the same row, so a booking counts either the old or the new quota.
4. **Snapshot.** `UseRules` is immutable and carries `version`. AC2 ("new values only apply to new bookings") is met by WW-30 copying the values it needs into the booking at creation. Which values and when: RQ-10 `[NEEDS CLARIFICATION]`. WW-23 keeps no history of old versions.
5. **No enforcement.** These methods answer questions; they never refuse a booking. Refusal codes (`QUOTA_EXCEEDED`, `MAX_DURATION`, …) stay with WW-30 (ADR 0003).
6. **Consistency within a booking transaction.** `rulesFor` and `eligibleTypes` read committed data in the caller's transaction. A rule change that commits after the booking read them does not affect that booking.

## Not in this contract

- Hub rule capacity is not read through this interface. It reaches consumers as the hub's **effective capacity** in WW-105's hub query (per WW-105 plan).
- The BR23 check and its locking: WW-105 (per WW-105 plan).
- Current quota use (count of simultaneous bookings): booking module (WW-30), reported by WW-24.

## Change control

Once published, a change to these signatures needs agreement from the WW-29, WW-30, WW-87 and WW-24 owners.
