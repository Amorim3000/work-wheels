> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-91 — How a reviewer verifies it (after implementation)

Nothing here modifies the repository. The stack commands are the standard ones from CONTRIBUTING.md, run in a worktree with its own `BASE_PROJECT`.

## 1. Read before testing

- [spec.md](spec.md): which ACs are decided and which are still `[NEEDS CLARIFICATION]`. Pending scenarios must show as pending, not passing.
- [review-questions.md](review-questions.md): answers recorded since 2026-12-07.

## 2. Automated checks (read the reports; do not edit tests)

| Check | Proves |
| --- | --- |
| `make test` | Decision-table unit tests for `Vehicle` (AC1, AC2, AC4); ArchUnit, including the new "fleet does not depend on booking" rule |
| `make integration` | Lifecycle API, history in the same transaction, RLS two-tenant test, concurrency tests, Cucumber `@REQ_WW-91` scenarios |
| `make frontend-build` | Only if UI is in scope (Q12) |
| `make e2e` | Only if UI is in scope: Playwright operator journey plus axe |

Check the Cucumber report: every `@REQ_WW-91` scenario must carry an `@TEST_` key. The Xray import refuses untagged scenarios (comment in `features/fleet/vehicle-registration.feature`).

## 3. Manual walk-through (local stack, synthetic data)

1. Sign in as a fleet manager.
2. Register a vehicle (WW-25). It is Available and inactive.
3. Activate it. Read it back: active, still Available, version increased.
4. Put a vehicle in Maintenance with a blocking fault (existing telemetry path), then activate it. It stays Maintenance (AC2).
5. Retire an available vehicle. Then try to activate, deactivate, edit and retire it. Each is refused with 409 and `currentState: RETIRED` (AC4).
6. Sign in as a client manager, an employee, a technician and an admin. Each lifecycle POST is refused with 403 (AC6).
7. Inspect history through the test report, or with a read-only SQL query as the operator role:
   ```sql
   SELECT vehicle_id, changed_at, actor_kind, cause, from_state, to_state, from_active, to_active
   FROM vehicle_lifecycle_change ORDER BY changed_at;
   ```
   One row per change, including the system-driven Maintenance change (AC5).
8. **AC3**, only once WW-30 and the C4 agreement exist: deactivate a vehicle with future bookings, with and without a free equivalent vehicle, and check the moved bookings and the single notice.

## 4. What the reviewer should question

- Does any path change `state` or `active` without a history row (grep for `vehicles.update(` outside `apply`)?
- Is the fleet → booking direction respected (ArchUnit)?
- Are the open questions still marked as open, not silently decided in the code?
