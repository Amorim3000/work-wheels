> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract: `organization.api` hub query

**Producer:** WW-105. Interface and read implementation merged first (day 1) so WW-23, WW-29 and WW-30 can build against it.
**Consumers:** WW-13, WW-23, WW-29, WW-30, WW-33, WW-88. They cite this file and do not redefine it.
**Sources:** Jira WW-105 design ("Publish the `organization.api` hub query (id, organization, effective capacity, current count) on day 1") — Official requirement; Spec Table 4.4; ADR 0001; ADR 0016; D-05 (PO decision recorded in WW-107, PR #80 not merged yet); XD-03, XD-13, XD-16.

## Shape (package `pt.ua.workwheels.organization.api`)

```java
public interface Hubs {
    /** Hubs visible in the caller's scope, ordered by name then id. Operator scope: all, or one organization. */
    List<HubView> list(UUID organizationIdOrNull);

    /** Empty when the hub does not exist or is outside the caller's scope (indistinguishable). */
    Optional<HubView> find(UUID hubId);
}

public record HubView(
        UUID id,
        UUID organizationId,
        String name,
        BigDecimal latitude,
        BigDecimal longitude,
        int effectiveCapacity,
        int currentCount) {
    public int freePlaces() { return Math.max(0, effectiveCapacity - currentCount); }
}
```

| Field | Provenance |
| --- | --- |
| `id`, `organizationId`, `effectiveCapacity`, `currentCount` | Official requirement (Jira design) |
| `name` | Engineering recommendation (label for WW-29 search and WW-88 messages) |
| `latitude`, `longitude` | Developer contract with WW-88 (nearest hub with space, BR24) |
| `freePlaces()` | Engineering recommendation |

Physical capacity, rule capacity and location text are not in the cross-module view; the hub REST API shows them to operators, and WW-23 reads the rule through its own organization-internal code.

## Semantics

- `currentCount`: vehicles whose `currentHub` is this hub, in any lifecycle state (D-05, XD-13). Vehicles in a trip or in relocation transit are not counted.
- `effectiveCapacity`: `rule_capacity` when set (WW-23), otherwise `physical_capacity` (XD-03).
- **Consistency:** a plain read; the values may be stale as soon as they are returned. Consumers MUST NOT decide a placement, a return or a capacity change from this view; they call [capacity-check.md](capacity-check.md), which takes the locks.
- **Scope:** row-level security on `hub` applies the caller's scope. Client scope sees only its organization; operator or system scope sees all.
- **Transactions:** `Propagation.REQUIRED`, read-only.
- **Ordering:** by name, then id. "Nearest hub" ordering belongs to WW-88; proposal for WW-88 (not decided here): straight-line distance from the coordinates, ties broken by name then id.

## Counts without reversing module dependencies

`currentCount` comes from the `HubOccupancy` port declared in `organization.api` and implemented by fleet ([capacity-check.md §4](capacity-check.md)). The compile-time arrow stays fleet → organization.api (F12 option A, Engineering recommendation).

## Errors

None for reads: absence is `Optional.empty()` or an empty list.

## Compatibility

Additive. Adding fields later is allowed; removing or renaming one needs every consumer story's agreement.
