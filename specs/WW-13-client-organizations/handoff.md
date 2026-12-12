# WW-13 — handoff (2026-12-12)

## For a person

The fleet manager can now create a client organization and give it a number of vehicles from the pool. The system picks them, all or none, never beyond what the organization's hubs can hold, and records each one in the vehicle's history. The Fleet area shows the figures behind the decision and leads on to registering hubs and inviting the first Client Manager.

**This was implemented before the spec and plan were approved** (QA Manual §2.3). The person responsible for the implementation authorised going ahead and asked for the deviation to stay recorded. It is still open: a reviewer has to approve the spec, the plan and the changes below.

Waiting for someone else:

| What | Who |
| --- | --- |
| Approval of spec and plan (§2.3) | independent reviewer |
| Staged flow and new AC wording (XD-06) | PO |
| Allocation does not raise the General quota (XD-07, provisional) | PO |
| Vehicles with unresolved tickets are not allocated (FR-014, E5) | PO (engineering recommendation) |
| BR23 for inventory seeded without hubs (XD-04) | PO |
| Capacity, counting and lock-order decisions (XD-01, XD-02, XD-17) | developers |
| Pick order changed from vehicle id to lock-key order (FR-006) | reviewer |
| New method `VehicleTicketGuard.inLockOrder`, implemented in maintenance | maintenance owner |
| Per-criterion Test keys and WW-15 / WW-36 corrections | QA |

## Integration and merge order

Developed on `WW-91-vehicle-activation` (#114), which contains WW-105, WW-23, WW-86, WW-22, WW-117 and the maintenance stack. The merge commit keeps that history; nothing was cherry-picked. Expected order: the colleagues' maintenance stack and the foundations → #109 → #111 → #120 → #110 → #112, #113 → #114 → **this (#116)** → #117. #115 (WW-24) does not depend on #114. #121 is only a junction and is never merged; whoever merges second re-applies its fixes.

## Limits known

- A vehicle that returns to the pool while an allocation is waiting is not counted in `available`; a retry picks it up.
- Very large requests are bounded by PostgreSQL's shared lock table (contract).
- Hub places shown in the UI are the sum of effective capacities at the time of reading; the server decides.

## AI assistance

Implementation, tests and these documents were produced with an AI coding agent (Claude Code), with read-only reviews by separate AI agents and by Codex. No human has reviewed or approved them. Test results reported here were run by the agent.

## Verification

See the pull request description for the commands and results of the final run.
