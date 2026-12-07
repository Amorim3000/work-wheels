> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Test strategy: WW-86 — Account administration

**Planned only. Nothing here has been executed; no test result or evidence exists.** Follows the QA Manual: selective TDD, oracles independent of the implementation, Gherkin per AC, Xray traceability.

## Levels per AC

| AC | Unit | Integration (Testcontainers, real PostgreSQL, app user without BYPASSRLS) | Cucumber (API) | Playwright + axe |
| --- | --- | --- | --- | --- |
| AC1 status | status derivation incl. expiry boundary | list query, one query per page | invite → Pending; Expired; sync pending | admin list, search, keyboard |
| AC2 deactivation | deactivation guard, target rules | role gate after deactivation (old session, old bearer token, stale claims); transaction with fake and real port; last CM; rollback; reconciliation; two-tenant; concurrency | deactivate; active trip refused; open window cancelled | deactivate → sign-in refused; sync pending shown; dialog |
| AC3 role change | matrix policy | next request on cookie and bearer, add and remove; WW86-D04 effects; concurrency with deactivation | change role → next call reflects it | role form |
| AC4 403 | — | route × role matrix; admin-only identity on fleet routes | 403 for each non-admin | non-admin cannot open admin pages |
| AC5 duplicate | — | refusal creates no Authentik invitation, no e-mail | duplicate refused with code | message shown |
| AC6 health | — | — | — | admin sees status and WW-117 panel |

No k6: no SLO covers these routes.

## Scenarios required by the review (all planned)

| Scenario | Level | Oracle |
| --- | --- | --- |
| Deactivation with an existing BFF session | IT (`BrowserSessionTest`) | next request has no roles; `/me` refused |
| Deactivation with a bearer token issued before | IT (`SecurityApiTest`) | next request 403 |
| New sign-in blocked | E2E | Authentik refuses; no session |
| No re-provisioning | IT | old `ww_invite` / admin claim create no membership or authority for a deactivated account |
| Role change effective on next request | IT, both paths | role-gated route allowed/denied before and after |
| Revoking permissions | IT | removed role denied on next request |
| Authorization matrix positive and negative | unit (policy table) + IT (routes) | expected allow/deny table written from WW86-D02, not from code |
| Self-assignment and ADMIN assignment refused | IT | 403; memberships unchanged |
| Isolation between organizations | IT two-tenant | Client Manager of B gets 404 on A's accounts; deactivating A's employee leaves B untouched |
| Cancellation of several future bookings | IT | N cancelled, no charge rows |
| Cancellation in the start window (14:00 booking, 14:07 deactivation, 14:15 no-show) | IT with fixed clock | booking cancelled at 14:07; vehicle and quota freed |
| Refusal during active trip | IT | 409 `ACTIVE_TRIP`; nothing changed |
| Role removal during active trip | IT | 409; memberships unchanged |
| Role change not affecting eligibility | IT | no booking cancelled |
| BR19 original department | IT | cancelled bookings keep `department_id` |
| Deactivation vs booking creation | concurrency IT, independent transactions, start barrier, many iterations | never a confirmed booking created after deactivation commit |
| Deactivation vs trip start | concurrency IT | never deactivated account with active trip |
| Concurrency with membership changes | concurrency IT | serialized on account; last CM never lost |
| Cancellation with pending deposit | IT (with WW-87) | P-4 reconciliation requested once |
| Rollback on local failure | IT with injected failure at each step | no partial effect |
| Authentik failure and recovery | IT with WireMock/stub | status pending; job retries; then done; restart keeps state |
| Idempotency | IT | second call 200, `cancelledBookings = 0`, nothing cancelled twice |
| RLS with real PostgreSQL | IT | scope opened before tx sees rows; scope changed inside tx does not |
| WW-117 panel integration | E2E | panel rendered from WW-117 endpoint; unavailable shown as such |
| Accessibility | E2E axe | WCAG 2.2 AA on list, dialog, role form, health page |

## Selective TDD

RED/GREEN evidence to keep for: role gate (WW86-D01), deactivation guard (active trip, last CM), cancellation exactly once, the concurrency tests, reconciliation. Do not reconstruct history.

## Boundary values

- Invitation expiry: `expires_at = now` (expired; binding uses `expires_at > now`), `now − 1 s`, `now + 1 s`.
- Bookings: 0, 1, several future; starting exactly now; inside the 15-min window; window just closed (no-show already handled); ended 1 min ago (not touched); already cancelled (not cancelled again).
- Trips: none; one active; one with deposit `PENDING`; one ended 1 s before.
- Retries: deactivation twice in sequence and concurrently.

## Ownership of tests

- **Owned by WW-86:** everything above that exercises WW-86 operations, with fakes where booking/trip are missing.
- **Owned by consumer stories (integration from their side):** WW-30 booking creation refuses an inactive account; WW-87 trip start refuses an inactive account and handles P-4; WW-31 cancellation rules themselves; WW-88 trip end; WW-117 metric values and "unavailable" logic; WW-85 generic sign-in matrix.

## Test data

Synthetic only: organizations, departments, `@example.test` e-mails, Authentik users created by the E2E helper (2026.11 helper if PR #96 merges).

## Checks

`make test`, `make integration`, `make frontend-build`, `make e2e` (CONTRIBUTING.md). Tags `@REQ_WW-86` and `@TEST_WW-<n>` once QA creates the per-criterion Tests.
