> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: `organization.api` hub query

**Owner (producer):** WW-105. **Status:** proposed, to be published day 1 (an interface and its read implementation merged first, before the rest of WW-105, so WW-23, WW-29 and WW-30 can build against it).
**Consumers:** WW-23, WW-13, WW-33, WW-29, WW-30, WW-88. Consumers cite this file ("per WW-105 plan") and do not redefine it.
**Sources:** Jira WW-105 design ("Publish the `organization.api` hub query (id, organization, effective capacity, current count) on day 1"); Spec Table 4.4 (organization owns hubs); ADR 0001 (modules expose only `api`); ADR 0016 (tenant scope); D-05 (tier b, counting).

## Shape (Java, package `pt.ua.workwheels.organization.api`)

```java
public interface Hubs {
    /** Hubs visible in the caller's tenant scope, ordered by name. Operator scope: all, or one organization. */
    List<HubView> list(UUID organizationIdOrNull);

    /** Empty when the hub does not exist or is outside the caller's scope (indistinguishable, ADR 0016). */
    Optional<HubView> find(UUID hubId);
}

public record HubView(
        UUID id,
        UUID organizationId,
        String name,              // proposed addition: consumers (WW-29 search, WW-88 "nearest hub") need a label
        int effectiveCapacity,    // ADR 0011: client rule within physical capacity; interim value open (RQ-03)
        int currentCount) {       // D-05: vehicles whose current hub is this hub
    public int freePlaces() { return Math.max(0, effectiveCapacity - currentCount); }
}
```

The four fields named in Jira (id, organization, effective capacity, current count) are the contract. `name` and `freePlaces()` are proposed additions, pending review. Physical capacity and location are not in the cross-module view: only the hub REST API ([hubs-rest-api.md](hubs-rest-api.md)) shows them, to operators.

## Semantics

- `currentCount` counts vehicles whose `currentHub` is this hub, in any lifecycle state (D-05). Vehicles in use or in transit have no current hub and are not counted.
- `effectiveCapacity` = the client's rule capacity for the hub when WW-23 has set one, never above the physical capacity (ADR 0011). Without a rule: open, RQ-03.
- **Consistency:** a plain read. The values may be stale as soon as they are returned. Consumers MUST NOT decide a placement or a capacity change from this view; they use the capacity check ([capacity-check.md](capacity-check.md)), which takes the locks.
- **Tenant scope:** the caller's scope (`TenantContext`) applies through row-level security on `hub`. A client-scope caller sees only its organization's hubs; an operator or system scope sees all.
- **Transactions:** `Propagation.REQUIRED`, read-only: joins the caller's transaction when there is one, otherwise opens a read-only one in the caller's bound scope.
- **Ordering of `list`:** by name, then id (deterministic). "Nearest hub" ordering for WW-88 is WW-88's concern.

## How `currentCount` is obtained without reversing module dependencies

Table 4.4 lets `fleet` depend on `organization` and `organization` only on `iam`. The vehicle's current hub is stored by `fleet`. So `organization` reads the counts through an occupancy port it declares in `organization.api` and `fleet` implements (dependency inversion; the compile-time arrow stays fleet → organization.api):

```java
/** Declared by organization, implemented by fleet. Runs in the caller's transaction and scope. */
public interface HubOccupancy {
    Map<UUID, Integer> vehiclesAt(Collection<UUID> hubIds);   // D-05 counting
    int vehiclesAllocatedTo(UUID organizationId);              // BR23 count; which vehicles count is open (RQ-05)
}
```

This is the recommended F12 option (A in [research.md](../research.md)), pending review. If the team picks option C (a stored counter), `HubOccupancy` disappears and `currentCount` becomes a column, with the same `Hubs`/`HubView` shape for consumers.

## Errors

None for reads: absence is `Optional.empty()` or an empty list.

## Compatibility

Additive. Adding fields to `HubView` later is allowed; removing or renaming one needs every consumer story's agreement.
