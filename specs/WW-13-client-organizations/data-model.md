> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-13 — Data model

No new table is proposed. Hubs are WW-105's.

## organization (existing, V3; owner: organization)

| Column | Use in WW-13 |
| --- | --- |
| id, name (unique, case-sensitive, V3:8), kind = 'CLIENT' | Created as today by `Organizations.createClient`. |
| created_at | unchanged |

A default department "General" (`is_default = true`, V8) is created with it (Organizations.java:33-36); the first client administrator's invitation lands there.

Possible lock target for BR23 serialization (F12, WW-105 decides).

## vehicle (existing, V1/V5; owner: fleet)

| Column | Use in WW-13 |
| --- | --- |
| organization_id (nullable, no FK) | NULL = unallocated. Allocation sets it to the new organization; never from one organization to another (that is relocation, WW-33). |
| state, active | Read for eligibility (RQ-3); never changed by allocation. |
| version | Incremented by allocation (plan, R2). |
| current hub (WW-105, not on main) | Never set by allocation; a newly allocated vehicle stays unplaced at the operator's location (D-05). |

**State transition owned here:** `organization_id: NULL → <client organization>`. Allowed only when the vehicle is eligible (RQ-3), only in operator scope (V7 policy), only all-or-nothing per request.

**Invariants:**
- A vehicle has at most one organization (single column; the conditional update guarantees no overwrite).
- Per organization, allocated vehicles ≤ sum of effective hub capacities (BR23; check owned by WW-105).

## invitation (existing, V3; owner: organization provisioning, WW-85/WW-86)

Consumed unchanged for the first client administrator (RQ-4).
