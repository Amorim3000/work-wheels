# WW-91 — Handoff (2026-12-12)

Status: implemented within what exists today, in review (PR #114, draft). **Not approved.**

## Process deviation

Implementation started while the specification still lacked the independent approval of §2.3 of the Quality Manual. The implementer authorized it on 2026-12-12. No approval is claimed; PR #114 stays draft.

## What works

- Activate, deactivate, retire and confirm physical removal, for the fleet manager, following the state matrix of the data model.
- An append-only history of every change of state, activation flag or organization, written in the same transaction, including the maintenance moves and the WW-35 release.
- `VehicleWithdrawn` after commit for deactivation and retirement.
- Vehicle inventory screen with an "Activation status" column and the actions the state allows.

## What does not exist yet

- No booking is moved and no one is notified (WW-30 and contract C4). There is no consumer and no recovery sweep.
- No trip start exists: the race with it is shown only against a concurrent row change.
- No `ALLOCATED` history entry (WW-13).

## Provisional, waiting for a decision

- Removal is refused while the vehicle has an unresolved ticket of any kind (Q16, PO).
- A retired vehicle that still belongs to an organization can still be placed at a hub. WW-105 allows it on purpose; FR-008 reads as if it should not. Needs the WW-105 and WW-91 owners.

## Evidence

| Check, on `16fd2de` | Result |
| --- | --- |
| `make verify` (lint, backend `verify`, frontend, simulator, scripts, promtool, strict docs) | passed: 756 unit, 832 integration and Cucumber, 210 frontend tests |
| `make e2e` | 111 of 111 passed |

Two earlier e2e runs, before the review fixes, each had one failure. The vehicle edit test matched two status messages (fixed in the integration base). One sign-in failed with "Something went wrong reaching the sign-in service"; it did not recur, and its cause was not identified.

## Known limits

- The history foreign key and the append-only trigger mean a vehicle with history cannot be deleted. The e2e cleanup lifts the trigger for its own fixtures.

## Fixed on 2026-12-12, after the first review of this branch

- **Restart after a removal.** The synthetic loader identified its vehicles by their current organization, so a confirmed removal stopped the next start. It now uses the organization in the first history entry; current allocation, hub, state and flag are left as they are. Vehicles of another dataset are still refused.
- **Maintenance move against a stale vehicle.** A change committed during a telemetry ingestion left the cached entity stale; the retry then "succeeded" on the mutated cache and the commit failed with `UnexpectedRollbackException`. The move now locks the row and reads it again, with no retry inside a transaction (`TelemetryVehicleRaceIT`).
- **Faults during a trip (WW-28 code, in the integration).** Ingestion moved a vehicle `IN_USE` to maintenance, against WW-107 D-04 and the WW-28 specification. It now uses the guarded move; the fault still waits in the outbox. Nothing on the WW-28 branch changed. WW-88 must move the vehicle after the return, and the ticket may not exist yet if the outbox has not been processed.
- **History contract.** A DEALLOCATED entry keeps the organization the vehicle left, so consumers ask `allocatedOrganizationId()`; `actorSubject` and `ticketId` are null outside the operator's scope.
- **Withdrawal event.** A test consumer shows delivery after commit, once, nothing on rollback (also of a surrounding transaction), and that a failing consumer does not fail the request. No production consumer exists: reassignment and the recovery sweep are booking's.

## For the next stories

- **WW-13:** a move from one organization to another needs two versions (DEALLOCATED for the old one, then ALLOCATED): the history holds one entry per version, and without the first the old organization never sees the end. Write `ALLOCATED` history in the allocation; lock the organization first (`FleetSizeLock`), then `VehicleTicketGuard`, then vehicle rows.
- **WW-24 / WW-90:** read `VehicleLifecycleHistory`; time before a vehicle's first entry is unknown, not zero.
- **WW-30:** consume `VehicleWithdrawn` (see contract C2) and add the recovery sweep.
- **WW-33:** a retired vehicle stays in its organization and hub until removal is confirmed.
