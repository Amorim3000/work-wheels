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

- A telemetry reading that reports a blocking fault while an operator changes the same vehicle is rolled back and redelivered: the ingestion transaction keeps the old vehicle in memory, so the retries cannot succeed. The structure predates WW-91, which adds writers.
- The history foreign key and the append-only trigger mean a vehicle with history cannot be deleted. The e2e cleanup lifts the trigger for its own fixtures.

## For the next stories

- **WW-13:** write `ALLOCATED` history in the allocation; lock the organization first (`FleetSizeLock`), then `VehicleTicketGuard`, then vehicle rows.
- **WW-24 / WW-90:** read `VehicleLifecycleHistory`; time before a vehicle's first entry is unknown, not zero; drop `actorSubject` and `ticketId` for client organizations.
- **WW-30:** consume `VehicleWithdrawn` (see contract C2) and add the recovery sweep.
- **WW-33:** a retired vehicle stays in its organization and hub until removal is confirmed.
