> Status: Draft — review consolidated 2026-12-07; not approved.

# WW-91 — How a reviewer verifies it (after implementation)

Nothing here modifies the repository. The stack commands are the standard ones from CONTRIBUTING.md, run in a worktree with its own `BASE_PROJECT`.

## 1. Read before testing

- [spec.md](spec.md): decisions with provenance; items pending PO approval (P3/A, P4/A, XD-12) and the C4 developer contract. Pending scenarios must show as pending, not passing.
- [review-questions.md](review-questions.md): answers recorded since 2026-12-07.

## 2. Automated checks (read the reports; do not edit tests)

| Check | Proves |
| --- | --- |
| `make test` | Decision-table unit tests for `Vehicle` (AC1, AC2, AC4); ArchUnit, including the new "fleet does not depend on booking" rule |
| `make integration` | Lifecycle API, history in the same transaction, RLS two-tenant test, concurrency tests, Cucumber `@REQ_WW-91` scenarios |
| `make frontend-build` | Vitest for the Vehicles page actions |
| `make e2e` | Playwright operator journey plus axe |

Check the Cucumber report: every `@REQ_WW-91` scenario must carry an `@TEST_` key. The Xray import refuses untagged scenarios (comment in `features/fleet/vehicle-registration.feature`).

## 3. Manual walk-through (local stack, synthetic data)

1. Sign in as a fleet manager.
2. Register a vehicle (WW-25). It is Available and inactive.
3. Activate it on the Vehicles page. "Activation status" shows active, state still Available, version increased. Activate again: no change, no new history row.
4. Put a vehicle in Maintenance with a blocking fault (existing telemetry path), then activate it. It stays Maintenance (AC2).
5. Retire an available vehicle (confirmation shown). It is Retired and inactive, still allocated and still at its hub. Then try to activate, deactivate, edit and retire it. Each is refused with 409 and `currentState: RETIRED` (AC4).
5a. Try to deactivate a vehicle In use (refused, P1/B) and to retire a Reserved vehicle (refused).
6. Sign in as a client manager, an employee, a technician and an admin. Each lifecycle POST is refused with 403 (AC6).
7. Inspect history through the test report, or with a read-only SQL query as the operator role:
   ```sql
   SELECT vehicle_id, changed_at, actor_kind, cause, from_state, to_state, from_active, to_active
   FROM vehicle_lifecycle_change ORDER BY changed_at;
   ```
   One row per change, including the system-driven Maintenance change, plus REGISTER/BASELINE initial rows (AC5).
8. **AC3**, only once WW-30 code and the C4 agreement exist: deactivate (and retire) a vehicle with bookings not yet started, with and without an equivalent vehicle at the hub, and check the moved bookings (same id) and the warning in My Bookings.

## 4. What the reviewer should question

- Does any path change `state` or `active` without a history row (grep for `vehicles.update(` outside `apply`)?
- Is the fleet → booking direction respected (ArchUnit)?
- Are items pending PO approval (P3/A, P4/A, XD-12) implemented only as the spec states them, not extended silently (for example retirement must not deallocate)?
- Does the fleet transaction lock only the vehicle and read no bookings (XD-17)?
