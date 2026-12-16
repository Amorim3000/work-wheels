> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07 (General quota, PO); XD-01/XD-02/XD-17 (WW-105 developer contract).

# WW-13 — Data model

No new table, column or migration (Engineering recommendation, XD-20). Hubs and capacity are WW-105's; quotas are WW-23's.

## organization (existing, V3; owner: organization)

| Column | Use in WW-13 |
| --- | --- |
| id, name (unique, case-sensitive), kind = 'CLIENT' | Created as today by `Organizations.createClient` (Reviewer decision, XD-06, RQ-7). |
| created_at | unchanged |

Created together with the "General" department (`is_default = true`, V8). Its quota (WW-23 column) starts at F = 0 and is not changed by allocation: known consequence, XD-07, Pending PO approval.

The organization row is the lock that serializes BR23 per organization. It is taken by WW-105's `HubCapacity.admitAllocation`, not by WW-13 directly (XD-01, XD-17).

## vehicle (existing, V1/V5; owner: fleet)

| Column | Use in WW-13 |
| --- | --- |
| organization_id (nullable, no FK) | NULL = unallocated. Allocation sets it from NULL to the client organization; never from one organization to another (inter-organization moves are a later increment, ADR 0017; WW-33 relocates only within one organization). |
| state | Read for eligibility: only `AVAILABLE` is eligible (Reviewer decision, RQ-3). Never changed. |
| active | Not part of eligibility; never changed (ADR 0013; activation is WW-91). |
| version | Incremented by allocation (risk R2). |
| current hub (WW-105, not on main) | Never set by allocation; unallocated vehicles have no hub and newly allocated vehicles stay at the operator's location until placed (D-05, XD-13). |

**Transition owned here:** `organization_id: NULL → <client organization>`, only for eligible vehicles, only in operator scope (V7 policy), all or nothing per request.

**Invariants:**
- A vehicle has at most one organization (single column; conditional update never overwrites).
- Per organization, F ≤ C, where F counts every vehicle with that `organization_id` whatever its state or `active` flag (XD-02) and C is the sum of effective hub capacities (BR23, enforced by WW-105's check, XD-01).

## invitation (existing, V3; owner: WW-85/WW-86)

Consumed unchanged for the first `CLIENT_MANAGER` (Reviewer decision, RQ-4).
