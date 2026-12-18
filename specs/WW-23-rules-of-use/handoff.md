# Handoff: WW-23 — Configure quotas and rules of use

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent review and QA verification stay **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec, plan and tasks are still **not approved** (QA Manual §2.3). On 2026-12-12 the person responsible for the implementation authorized the agent to implement WW-23 on this branch before that approval, in the same draft PR as spec, plan, tests and evidence, as was done for WW-105 and WW-22. That authorization is **not** an independent approval and does **not** waive the QA Manual. Still pending:

- independent approval of the spec and plan (§2.3), by someone other than the author;
- PO decisions XD-07 (General starts at quota 0; effective quota = min(configured, F)), XD-09 (type eligibility kept after acceptance), XD-21 / RQ-01..RQ-04 (product limits of the four rules) and RQ-08 (deny-list; Jira AC3 wording). None had a new answer on 2026-12-12. The implementation follows the provisional behaviour the spec documents for each, and the `@pending_po` scenarios prove that behaviour, not the decision;
- the developer contracts of T002 (WW-30/31/87 owner for `lockQuota` and the snapshot, the fleet owner for the vehicle-type catalogue, WW-13/WW-91 for the lock on F, WW-24 for `DepartmentQuotaQuery`);
- QA's per-criterion Xray Tests; the scenarios keep `@TEST_pending`.

The QA Manual was not edited.

## 1. Input and scope

- **Jira key / branch / PR:** WW-23 / `WW-23-rules-of-use` / [#111](https://github.com/Amorim3000/work-wheels/pull/111) (draft, base `WW-105-hubs`). Head: see the PR.
- **Input:** `specs/WW-23-rules-of-use/` (spec, plan, data-model, contracts, tasks), the test design `test-design/` (written before the implementation by a separate agent; its scenarios are reused unchanged), the foundation of 2026-12-11 ([foundation.md](foundation.md)).
- **Author:** Claude Code (Opus 5.5), directed by the implementation owner.
- **Changed scope:**
  - Migration `V14__rules_of_use.sql`: `use_rules` (Table 3.1 backfill for client organizations), `department_vehicle_type_restriction` with a composite FK to `department(id, organization_id)`, both under RLS. Numbering decision in [foundation.md](foundation.md).
  - `organization.api`: `UseRulesApi` (`rulesFor`, `eligibleTypes`, `lockQuota`), `DepartmentQuotaQuery` (`quotaOf`), `RuleDefaults`, `UseRules`, `DepartmentQuota`, `UseRulesProvisioning`, `VehicleTypeCatalogue` (port implemented by the fleet). Domain: `QuotaPolicy`, `RuleChange`, `Eligibility`.
  - Hub rule capacity through WW-105's `HubCapacity.changeRuleCapacity` (no second BR11/BR23 check).
  - REST under `/api/v1` for `CLIENT_MANAGER`, Problem Details, OpenAPI. Client manager page in the client area.
  - `Organizations.createClient`, `DevSeeder` and the synthetic loader create the default rules if absent and never overwrite them.
- **Left out:** enforcement in bookings (WW-30), search filtering (WW-29), the deposit (not editable, RQ-05), axe checks (no axe dependency exists yet; ADR 0017 work), department creation (WW-22).

## 2. Verification (local, 2026-12-12)

| Command | Result |
| --- | --- |
| `make verify` (Maven with a local repository copy, see note) | PASS after the review fixes: unit 311/0; integration + Cucumber 388/0; frontend 28/0; Ruff, Spotless, Prettier + tsc clean; strict docs build. The first run failed: 21 `ProvisioningIT` errors, because the test created organizations with no tenant scope and the new `use_rules` RLS refused the row (production creates them under the operator scope; the test now uses `TenantContext.system`, as WW-22 already does) |
| Unit (new) | `QuotaPolicyTest`, `RuleChangeTest`, `EligibilityTest`, `RuleDefaultsTest` (reads Table 3.1 from `product-baseline.md`), `ArchitectureTest`: all pass |
| `UseRulesIT` | 22/22 (defaults, versions, BR2 boundaries, F over every state, effective quota, restrictions, rule capacity §3.2.4, rollback of a refusal, isolation I-1/I-3/I-5/I-6, the V12 `hub_margin` default equals `RuleDefaults`) |
| `UseRulesConcurrencyIT` | 16/16: C-1…C-9 (forced orders both ways, waiting on a backend blocked by the first transaction's pid), the lockQuota-vs-allocation pair, C-10 (30 s mixed load, no 40P01) |
| `RulesApiIT` | 3/3: `1e400`/`-1e400` on every numeric field are 422 (were 500), an overlong unknown type is not echoed. RED first, then GREEN |
| Cucumber `@REQ_WW-23` | 71 scenarios, 0 failures (the test-design feature without the four `@needs_*` scenarios) |
| `FlywayUpgradeIT`, seeder ITs, `OpenApiIT` | pass (clean install 11 migrations; upgrade V4 → V14; restart after legitimate changes keeps them) |
| Frontend | 28 vitest tests (7 new), Prettier + `tsc`, build: pass |
| `make e2e` (own stack `ww23-e2e`) | 56/56, twice (before and after the review fixes), including the two new `rules-of-use.spec.ts` tests; stack removed afterwards. `session.spec.ts` passed both times, so it was not touched |

Negative controls (code restored afterwards, checked with `git diff`):
- Without the organization `FOR SHARE` in the quota lock: 4 concurrency tests fail (C-2 ×3, the lockQuota-vs-allocation case).
- Without the explicit organization filter in the repository query: `underAnotherOrganizationsScopeEverythingOfAIsUnknown` fails.
- BR2 mutated to accept F + 1: 2 Cucumber scenarios fail.

Note: `~/.m2` has root-owned folders on the author's machine, so Maven ran with `-Dmaven.repo.local=<copy>`. CI on the PR is the reference.

## 3. Decisions taken during implementation (for the reviewer)

- **Catalogue:** the vehicle-type enum stays in the fleet. `organization.api.VehicleTypeCatalogue` is a port the fleet implements, so there is one catalogue and no move (T005 not done). `eligibleTypes` returns `Set<String>`. Fleet owner to confirm.
- **Lock contract changed:** `lockQuota` takes organization `FOR SHARE` before the department `FOR UPDATE`, so an allocation (organization `FOR UPDATE`) cannot change F under a booking. Same global order (XD-17). Callers must not upgrade to organization `FOR UPDATE` afterwards (deadlock). To be communicated to the WW-30 owner.
- **F stability depends on the writers:** `admitAllocation` takes the organization lock; WW-13 allocation and WW-91 deallocation have no product caller yet and must do the same. Recorded as an obligation in the contract.
- **Isolation without RLS on `organization`/`department`:** every query on them filters explicitly by the caller's organization. On the integrated stack (with WW-22's RLS) both apply.
- **HTTP:** `GET /api/v1/rules-of-use` added for the page; 404 codes per resource; a malformed path id is the same 404; `version` required on rules; `ruleCapacity` field required (null clears); a `depositAmountCents` in the body is ignored (F-06).
- **Rule capacity has no optimistic version** (last write wins between two managers); WW-105's contract passes none. Reviewer to confirm.

## 4. Independent reviews (AI, 2026-12-12; human review pending)

| Reviewer | Result | Disposition |
| --- | --- | --- |
| Subagent, security | No high/medium. Low: `1e400` gave 500; unknown types echoed unbounded | Both fixed with a RED regression test (`RulesApiIT`) |
| Subagent, concurrency | No inversion, lost update or unlocked F. Gaps: C-10 missing; blocking check not tied to the first transaction; contract caveats (rollback-only, read-only, lock upgrade) | C-10 added; check tied to the pid; caveats in the contract and Javadoc |
| Subagent, architecture | Medium: Javadoc claimed deallocation takes the lock; `handoff.md` missing. Low: OpenAPI 409 mixed; `hub_margin` default in two places; HUB_MARGIN_LOW builder duplicated from `HubController`; `DevSeeder` creates the organization and its rules in two transactions | Javadoc and contract reworded; this file; 409 per route; equality test for the margin default. Not changed: the duplicated warning builder (refactor of WW-105 code, left for a follow-up) and `DevSeeder` (self-heals on the next start, as its other rows do) |
| Subagent, test quality | Medium: effective capacity recomputed by the test; e2e left state changed; AC2/AC3 overstated; the "configured quota" step is Given or Then depending on whether a request was sent | Effective capacity read from the product; e2e restores in `finally` and uses a one-place hub; traceability marks AC2/AC3 partial. The step stays: its text comes from the test design and is used both ways; a Given after a request fails loudly, and no scenario has a Then before a When |
| Codex CLI (`codex review --base origin/WW-105-hubs`) | No actionable defects (it could not run Maven itself) | — |

## 5. Open items and next steps

- §2.3 approval; PO decisions above; T002 agreements.
- Stack propagation: merge into `WW-86-account-foundation` (#120, `V14__account` → `V15`) and then `WW-22-departments` (#110, `V15` → `V16`); the integrated stack runs WW-22's RLS on `organization`/`department` with these queries.
- WW-30: snapshot (XD-09), quota enforcement and AC5 are its tests.

## 6. Follow-up fixes from the WW-86 session (2026-12-12)

- **Development seed not atomic (fixed).** `DevSeeder` created a client organization in one statement and its default rules in a second transaction; a failure in between left an organization without rules until the next run. Both now run in one system-scope transaction (the same shape WW-22 already had, so the stack merges cleanly). Regression test `DevSeederIT.aClientOrganizationIsNeverLeftWithoutItsRules`, failing before the fix (`expected: 0L`, the organization had been committed) and passing after.
- **`HUB_MARGIN_LOW` built twice (refactor).** The hub and rule-capacity responses now share one package-level `Warning` record with one factory. The OpenAPI schema keeps the name `Warning` and the same fields; `OpenApiIT`, `HubCapacityIT`, `RulesApiIT` and the Cucumber suite pass unchanged.
- **Rule capacity without optimistic version (proposal, not implemented).** `PUT /api/v1/hubs/{hubId}/rule-capacity` takes `{ruleCapacity}` without a `version`, unlike the physical capacity. Every write is still checked under the organization and hub locks, so BR11/BR23 and "rule ≤ physical" can never be broken; what can happen is a lost update of intent: two client managers editing the same hub from stale screens, and the second silently replaces the first. Proposal for the reviewer: an optional `version` field (409 `HUB_VERSION_CONFLICT` on mismatch, the code the physical capacity already uses), and the page sends the version it read. It changes the HTTP contract (`contracts/rules-http-api.md`), so it waits for the reviewer's decision; nothing was changed.
- Initialization of rules, quotas and restrictions still never overwrites a value a client manager changed (`DevSeederIT.clientOrganizationsGetTheDefaultRulesAndARerunKeepsAChangedValue`, unchanged and passing).

### AI assistance

Claude Code (Opus 5.5) wrote the code, tests, documents and this handoff under the implementation owner's direction. The independent checks so far are AI only (four review subagents without write access, and Codex CLI). A human review is required before merge.
