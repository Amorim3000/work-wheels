# WW-33 — handoff (2026-12-13)

## For a person

The fleet manager can now ask for a vehicle to be moved between two hubs of the same organization and assign it to a
technician. Starting the move frees the place at the origin; the vehicle is then in transit, and arriving takes a place
at the destination. If the destination is full the move stays open and can be completed later.

**This was implemented before the spec and plan were approved** (QA Manual §2.3). The person responsible for the
implementation authorised going ahead and asked for the deviation to stay recorded. It is still open.

**Not demonstrated:** that a vehicle with a booking cannot leave (FR-008), and that a vehicle in transit cannot be
booked or start a trip (FR-009). Bookings and trips do not exist yet.

Waiting for someone else:

| What | Who |
| --- | --- |
| Approval of spec and plan (§2.3) | independent reviewer |
| New wording of AC2/AC3: the origin is freed at the start, not at completion (XD-13) | PO |
| Bookings block the start (Q2); a full destination keeps the move open (Q4); only available vehicles move (Q5) | PO |
| A vehicle retired before departure is stuck: assigned for good and not removable (Q12) | PO |
| Vehicle retired in transit and removal with unresolved tickets (Q11, WW-91 Q16) | PO |
| A technician deactivated with a ticket in progress leaves it, and the vehicle, stuck (Q13) | PO, WW-35 and WW-86 owners |
| `VehicleBookingsQuery`: implement it, locking the vehicle row when booking | WW-30 developer |
| A trip start must refuse a vehicle with `relocating_to_hub_id` set | WW-87 developer |
| The `onStart`/`onResolve` hook (`TicketKindEffects`) was added by this story to the ticket workflow | WW-35 owner |
| Repair indicators must exclude `RELOCATION` tickets | WW-90 developer |
| Per-criterion Test keys, WW-48 refinement, Xray executions | QA |

## Integration and merge order

Developed on `WW-13-client-organizations` (#116), which carries WW-91 and the foundations. Merges after #116.
Migration `V20__relocation_route.sql`. #121 is only a junction and is never merged.

## Verification

Commands, counts and the exact commit are in the pull request description.

## AI assistance

Implementation, tests and these documents were produced with an AI coding agent (Claude Code), with read-only reviews
by separate AI agents (architecture, concurrency, security, test quality) and by Codex. No human has reviewed or
approved them. Test results were run by the agent.

## Sign-off

- **Author handoff:** pending the responsible person's review.
- **Independent review / QA verification:** pending.
