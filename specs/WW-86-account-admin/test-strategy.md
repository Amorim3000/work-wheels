> Status: Draft for review, not approved. Prepared 2026-12-07.

# Test strategy: WW-86 — Account administration

These are test designs. Nothing here has been executed.

## Levels per AC

| AC | Unit | Integration (Testcontainers) | Cucumber (API) | Playwright + axe | Other |
| --- | --- | --- | --- | --- | --- |
| AC1 pending | status derivation (pending / expired boundary) | list query, admin only | invite → list shows pending | admin list page | — |
| AC2 deactivation | `DeactivationPolicy` | membership gate after deactivation; transaction with fake and real booking port; two-tenant; concurrency vs trip start; IdP failure after commit | deactivate; active trip refused | deactivate → sign-in refused; IdP pending shown | — |
| AC3 role change | role-change validity | next request on cookie (`BrowserSessionTest`) and bearer (`SecurityApiTest`), add and remove | change role → next call reflects it | role form | — |
| AC4 403 | — | route × role matrix | 403 for each non-admin | non-admin cannot open admin page | ArchUnit unchanged |
| AC5 duplicate | — | refusal creates no Authentik invitation and no mail | duplicate refused with code | message shown | — |
| AC6 health (pending) | — | — | — | admin sees status and WW-117 panel; "unavailable" not healthy | WW-117 owns panel tests |

No k6: no SLO covers these routes.

## Selective TDD (QA Manual)

RED/GREEN evidence kept for: quota released exactly once on deactivation (quota rule), deactivation refused with active trip, the concurrency test. Do not reconstruct history.

## Boundary values

- Invitation expiry: `expires_at = now` (expired, since binding uses `expires_at > now`, `JdbcMembershipService.java:85`), `now − 1 s`, `now + 1 s`.
- Bookings: 0, 1, several future bookings; a booking starting exactly now; a booking inside the 15-min start window (D-15) — expected result depends on Q4; a booking that ended 1 minute ago (not future); a cancelled booking (not cancelled again).
- Trips: none; one active; one ended 1 s before deactivation.
- Retries: deactivation called twice, concurrently twice.

## Two-tenant test

Two client organizations A and B, each with an employee and future bookings. Deactivate A's employee: only that person's bookings cancelled; B's bookings and quotas unchanged; the response contains counts only. A Client Manager of B gets 403 on the admin routes.

## Concurrency (ADR 0003)

- Trip start vs deactivation, same person, many iterations with a start barrier: assert per run "active trip and active account" xor "deactivated and no active trip".
- Booking creation vs deactivation: no confirmed booking created after the deactivation commit.
- Two admins deactivating the same person: one cancellation set, quota released once.

## Test data

Synthetic only: organizations, departments, `@example.test` e-mails, Authentik users created by the E2E helper (2026.11 helper if PR #96 merges). No production data.

## Checks that prove it

`make test`, `make integration`, `make frontend-build`, `make e2e` (CONTRIBUTING.md). Tags `@REQ_WW-86` and `@TEST_WW-<n>` once QA creates the per-criterion Tests.

## Not tested here, and why

- Booking cancellation rules themselves (free, quota once): WW-31 tests them; here only the call and its effect on the deactivated person.
- Trip start rules: WW-87.
- Generic 401/CSRF/tenant matrix and sign-in flows: WW-85.
- Metrics values and "unavailable" logic: WW-117.
- Authentik internals (session termination inside Authentik after disable): only the observable result (sign-in refused).
- Reactivation and notifications: not in scope (Q5, Q11).
