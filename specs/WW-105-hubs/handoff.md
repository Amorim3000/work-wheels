# Handoff: WW-105 — Register hubs and their capacity

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent review and QA verification stay **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec, plan and tasks are still **not approved** (QA Manual §2.3); the I4 spec-approval PRs were returned to draft. On 2026-12-11 the person responsible for the implementation authorized the agent to implement WW-105 on this branch before that approval, with the PR carrying spec, plan, code, tests and evidence together. That authorization is **not** an independent approval and does **not** waive the QA Manual. Pending:

- independent approval of the spec (§2.3), by someone other than the author;
- QA split of the umbrella Test WW-119 into one Test per criterion (T001); the scenarios keep `@TEST_pending`;
- the decisions listed under "Open decisions" below.

The QA Manual was not edited.

## 1. Input and scope

- **Jira key / branch / PR:** WW-105 / `WW-105-hubs` / [#109](https://github.com/Amorim3000/work-wheels/pull/109) (draft). Head SHA: see the PR. Code verified in section 2: `4114ac4`, then the seed and migration fixes of 2026-12-11 (section 2, last rows).
- **Input:** `specs/WW-105-hubs/` (spec, plan, research, data-model, contracts, tasks), test design `specs/WW-105-hubs/test-design/` (written before the implementation by a separate agent, reused unchanged), product baseline on `main` at the merge of 2026-12-11.
- **Author:** Claude Code (Opus 5.5), directed by the implementation owner.
- **Changed scope:**
  - `organization`: hub domain (`Hub`, `CapacityRule`), V12 migration (hub table with RLS, `vehicle.current_hub_id`, `organization.hub_margin`), `HubCapacity` / `Hubs` / `HubOccupancy` contracts, REST `/api/v1/hubs`.
  - `fleet`: current hub on the vehicle, placement `PUT /api/v1/vehicles/{id}/current-hub`, `VehicleHubs` (placement, current-hub read).
  - `seed`: loader moved out of `organization` (XD-16); new profile `synthetic-inventory-100-hubs`.
  - Frontend hub panel in the fleet area; Playwright journey; OpenAPI.
- **Deliberately left out:** consumer calls of the capacity contract (allocation WW-13, rule capacity WW-23, relocation WW-33, trip start WW-87, return WW-88). `admitAllocation` and `changeRuleCapacity` exist and are tested at contract level but have no product caller yet.

## 2. Verification (run locally on 2026-12-11)

| Command | Result |
| --- | --- |
| `make verify` at `4114ac4` (Maven with a local repository copy, see note) | PASS. Unit 258/0 failures; integration + Cucumber 264/0; frontend 21/0; Ruff, Spotless, Prettier + tsc clean; simulator 6, scripts 10; strict docs build |
| Cucumber `AcceptanceIT` | 105 scenarios, 0 failures (92 from `features/organization/hubs.feature`, the test-design feature with only a header added) |
| `HubConcurrencyIT` | 14 cases (C-1…C-10 of the test design), 0 failures, about 58 s; forced orders by waiting on a blocked backend in `pg_stat_activity` |
| `make e2e` (own stack `ww105-e2e`) | PASS at `4114ac4`: 54/54, including the two hub tests |
| CI on the PR | PASS. CI at head `80f08ff` (code identical to `14e6440`; later commits are docs only): all checks passed, including backend unit + integration + Cucumber, Playwright on the real stack, SonarCloud and the quality gate. Runs [48803501689](https://github.com/Amorim3000/work-wheels/actions/runs/48803501689) (pull_request) and [48803491134](https://github.com/Amorim3000/work-wheels/actions/runs/48803491134) (push). |
| Negative control T027 | The hubs migration (then V9, now V12) with `ENABLE/FORCE ROW LEVEL SECURITY` on `hub` commented out → `HubCapacityIT` 2 failures (`rowLevelSecurityFiltersHubsForEveryScope`, `underAnotherOrganizationsScopeAHubIsIndistinguishableFromARandomId`); migration restored, 0 failures |
| Seed fixes (2026-12-11, `a9551d0`, `ac0a5e6`) | Four regression tests in `SyntheticDataLoaderIT`, RED first on the old loader (3 failed: capacity change, vehicle off its hub, partial writes; the older-profile refusal already held), then GREEN: 13/13. `DevSeederAfterSyntheticSeedIT` 1/1 |
| Migration renumbered to V12 (`f84aec1`) | V9-V11 are taken by the open PRs #84, #106, #119. `FlywayUpgradeIT` 4/4, `HubCapacityIT` 29/29 after a clean build |
| Coverage (JaCoCo report, no threshold changed) | `organization.domain` 100% lines / 98% branches; `organization.application` 94% / 82%; `fleet.application` 94% / 82%; `seed` 98% / 100% |

Note: `~/.m2` on the author's machine has root-owned folders, so Maven ran with `-Dmaven.repo.local=<copy>`; nothing else differs from the Makefile commands. CI on the PR is the reference.

## 3. Evidence, risks and decisions

### Engineering decisions taken during implementation (for the reviewer to confirm or reject)

- `CapacityDecision.sumEffectiveCapacity` is `long`, not `int` as in `contracts/capacity-check.md`: a sum of many 32-bit capacities can overflow `int`.
- `admitVehicle` returns 0/0 for the BR23 numbers (it does not compute them).
- A capacity call under a client scope for another organization answers `HUB_NOT_FOUND`; any capacity call without a scope throws (fail closed).
- Registration order of refusals: 422 → 404 → `HUB_NAME_TAKEN` → BR23. Literal BR23 on registration (XD-04) is applied as written; the `@pending_po` scenario documents it.
- The organization filter on the hub list only narrows (F-03); a malformed filter gives an empty list. Coordinates with more than 6 decimals and a missing version are 422 (F-06, F-07). Writes by client roles are 403, not 404 (F-01, authorization matrix).
- A blank or missing `hubId` on placement is 422; a malformed one is 404 `HUB_NOT_FOUND`. Malformed JSON is 400 `MALFORMED_REQUEST` (not in the contract).
- Hub registration under a client scope treats another organization like an unknown id (the `organization` table has no RLS).
- The seed writes hubs with SQL in the system scope and allocates vehicles directly; BR11 is checked per placement and BR23 (C ≥ F, over all the organization's vehicles) once after loading; the no-warning margin is a property of the dataset, checked by the tests, not a startup rule. The whole load is one transaction: a refused database (for example one loaded with the older profile) is left exactly as found, and nothing is deleted. Hub capacities and a vehicle's current hub or active flag are operational state and are not compared at restart.

### Independent reviews (AI, 2026-12-11; human review pending)

| Reviewer | Result | Disposition |
| --- | --- | --- |
| Subagent, correctness and concurrency | Nothing important. Minor: seed relied on data for BR23; blank `hubId` gave 404 | Both fixed (`4114ac4`); the seed check was narrowed to BR23 in `14e6440` after CI |
| Subagent, security and isolation | Nothing exploitable. Low: organization-existence oracle on registration under a client scope (latent); seed entry point is public; TECHNICIAN reads all hubs (by design) | Oracle fixed (`e8c5652`); the other two noted below |
| Subagent, architecture and test quality | Vacuous or weak checks (effective-capacity step, empty-list step, telemetry step, Playwright client test, seed BR23, FR-018); axe missing; ArchUnit gaps; forced-order tests prove blocking but not which row | Vacuous checks fixed (`4114ac4`); the rest noted below |
| Codex CLI (`codex review --base origin/main`) | No actionable correctness defect; its own `make test` could not run (Maven lock file) | none needed |

### Known limits and open items

- **Flyway numbers (XD-20):** V12 here, then the stacked branches V13 (WW-23 department quota), V14 (WW-86 account), V15 (WW-22 organization-table RLS). Check again against `main` before integration; whichever PR merges later takes the next free number.

- **Accessibility (axe):** the Playwright journey runs, but there is no axe check: `@axe-core/playwright` is not a dependency of `app/e2e`, and adding it is the team's decision (T031).
- **Forced-order concurrency tests** prove the second transaction blocks on a lock, not on which row; the test DB runs nothing else in parallel.
- **ArchUnit** does not cover: `organization.api` → internals, the `seed` package specifically, cycles; SQL from `seed` into `hub` is invisible to it.
- `SystemFleetApi.registerIfAbsent` (system scope, places and activates) is public and used only by the seed loader.
- The Cucumber AC6 race is a smoke test; the proof of AC6 is `HubConcurrencyIT` C-1.
- `RULE_CAPACITY_ABOVE_PHYSICAL` is mapped but unreachable until WW-23 calls `changeRuleCapacity`.
- WW-34 still has to be told that `VehicleHubs.placement` (FR-021) exists (T036).

### Open decisions (owner)

- Spec approval §2.3 and WW-119 split (team / QA).
- F12 outcome, ADR 0011 addendum (team, T035).
- `@pending_po` behaviours XD-04 (literal BR23 on registration) and XD-05 (no exceptional capacity) (PO).
- ~~Confirm with WW-23 that `hub.rule_capacity` is added here (T003).~~ Confirmed 2026-12-11: the WW-23 data model says WW-105's migration adds the column and WW-23 only writes it through `changeRuleCapacity`; WW-23 does not create it again.

### AI assistance

Claude Code (Opus 5.5) wrote the code, tests and this handoff, under the implementation owner's direction. Independent checks so far are AI-only (three review subagents with no write access, and Codex CLI); a human review is still required before merge.

## 4. Sign-off

- **Author handoff:** completed on 2026-12-11. Local `make verify` and `make e2e` ran at `4114ac4`. `14e6440` then fixed a seed check that CI exposed (the loader refused to start on a margin warning caused by vehicles from other tests): `SyntheticDataLoaderIT` (10/10, with a new regression test that fails on the old loader) and `DevSeederAfterSyntheticSeedIT` were rerun locally, and CI on the PR is the reference for the whole suite at the head.
- **Independent review / QA verification:** pending.
