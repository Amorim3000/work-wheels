# EXP-I3-WW25-01 — Independent defect reproduction (PR #79, cec487f)

Reproducer: independent agent (did not take part in the exploration). Fresh fixtures per test (`beforeEach` cleanup + insert, `afterAll` cleanup; only `QA79R-*` rows touched, all deleted at the end). Stack `ww-qa79`, http://localhost:3040, Playwright Test 1.65.1, Chromium headless.
Run: `npx playwright test --repeat-each=2` from this directory. To re-run elsewhere, set `WW_DEMO_PASSWORD` (or `WW_DEMO_PASSWORD_FILE`), `WW_CHECKOUT` (the checkout that ran `make up`) and optionally `WW_COMPOSE_PROJECT`. These variables replaced machine-specific paths after the recorded run; the test logic is unchanged (log `run.log`, machine results `results.json`). Traces start after sign-in, so no trace contains the password (checked: 0 matches in all 14 `trace.zip`, 0 files under `repro/`). Traces do contain the session cookie of the demo users.

| Finding | Verdict | Probe result (runs) |
|---|---|---|
| F1 Overview shows "Client Organizations 0" when the organizations source fails | **CONFIRMED** | abort 0/2, 503 0/2 (fails as expected); controls 2/2 |
| F2 Active MAINTENANCE/RESERVED vehicle shown "Offered to clients: Yes" | **CONFIRMED** (oracle Inferred; wording is a PO question) | Fleet Manager 0/2, Client Manager 0/2 |
| F3 Interrupted save of A, then B's editor closes and its draft is lost | **CONFIRMED** (behaviour); persistence oracle H13/AC8 **holds** | 2/2 passing — no RED probe on purpose: spec guards only the specified H13/AC8 oracle; draft retention is open (O-53/O-54); draft loss observed in both runs |

---

## F1 — Overview counts when the organizations source fails

**Steps.** Sign in as ines.duarte. `page.route(/\/api\/v1\/organizations(\/|\?|$)/)` either `abort('failed')` or fulfil 503. `page.goto('/app/fleet')`, wait for Summary, read the Summary block. Controls: same with `/\/api\/v1\/vehicles(\?|$)/`. Route hit counter asserted > 0 (it was 1 in every run; requests made: `GET /api/v1/me`, `GET /api/v1/vehicles`, `GET /api/v1/organizations`).

**Expected (Inferred, ADR 0013).** A source that cannot be read is shown as unavailable, never as 0; vehicle counts stay correct.

**Actual.**
- Organizations abort and 503 (both runs): Summary shows Vehicles 4, Available 1, Not Offered To Clients 2, In Maintenance 1 (all equal to DB) and **Client Organizations 0**. DB has 3 organizations, 2 of them clients (Hospital da Ria, Universidade de Aveiro); a normal load without injected failure shows "Client Organizations 2". No `role=alert`, no notice. A genuine zero and a failed read are indistinguishable.
- Control, vehicles abort / 503 (both runs): the **whole** Summary is replaced by `Unavailable (NETWORK_ERROR)` / `Unavailable (ERROR)` — including Client Organizations, which had loaded fine.
- So the two sources are handled asymmetrically: vehicles failure follows the rule (and over-hides), organizations failure silently becomes 0.

**Verdict: CONFIRMED** (4/4 runs).

**Evidence.**
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-8ebc4-view-when-organizations-503/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-8ebc4-view-when-organizations-503/test-failed-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-8ebc4-view-when-organizations-503/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-8ebc4-view-when-organizations-503-repeat1/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-8ebc4-view-when-organizations-503-repeat1/test-failed-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-8ebc4-view-when-organizations-503-repeat1/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-a9047--when-vehicles-503-control-/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-a9047--when-vehicles-503-control-/test-finished-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-a9047--when-vehicles-503-control-/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-a9047--when-vehicles-503-control--repeat1/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-a9047--when-vehicles-503-control--repeat1/test-finished-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-a9047--when-vehicles-503-control--repeat1/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-c497f-hen-vehicles-abort-control-/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-c497f-hen-vehicles-abort-control-/test-finished-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-c497f-hen-vehicles-abort-control-/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-c497f-hen-vehicles-abort-control--repeat1/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-c497f-hen-vehicles-abort-control--repeat1/test-finished-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-c497f-hen-vehicles-abort-control--repeat1/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-ce9c4-ew-when-organizations-abort/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-ce9c4-ew-when-organizations-abort/test-failed-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-ce9c4-ew-when-organizations-abort/trace.zip
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-ce9c4-ew-when-organizations-abort-repeat1/overview.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-ce9c4-ew-when-organizations-abort-repeat1/test-failed-1.png
  - evidence/repro (local only: test-results/)/f1-overview-source-failure-ce9c4-ew-when-organizations-abort-repeat1/trace.zip
  - Attachments (`ui-summary`, `db-counts`, `api-calls`, `route-hits`): evidence/repro/results.json

**Proposed regression test.** Vitest component test of the Fleet Overview (cheapest, deterministic): mock the vehicles client to resolve and the organizations client to reject (network error and 503 problem). Assert the "Client Organizations" value is not `0` and is an unavailable indication (e.g. `getByText(/unavailable/i)` within that summary item), while the vehicle counts render. Optional: a second case asserting that a vehicles failure does not hide the organizations count (PO to confirm). Keep `f1-overview-source-failure.spec.ts` as the E2E probe.

## F2 — Active flag vs operational state

**Steps.** SQL fixtures: `QA79R-M` (ELECTRIC_BIKE, MAINTENANCE, active=true, org Hospital da Ria, model Repro-Maint) and `QA79R-R` (RESERVED, active=true, same org). Sign in as ines.duarte → `/app/fleet/vehicles`; separately as rui.tavares → `/app/client`. Read table headers and rows.

**Expected (Inferred, ADR 0013).** Active is a flag separate from state; a vehicle in maintenance is unavailable, so the UI must not present it as offered to clients; activation and state shown as separate facts. Exact wording: PO question.

**Actual (both personas, both runs).**
- Fleet Manager headers: Identifier | Type | Model | State | Offered to clients | Organization | Actions. `QA79R-M … Maintenance | Yes | Hospital da Ria`; `QA79R-R … Reserved | Yes`.
- Client Manager headers: Identifier | Type | Model | State | Offered to clients. `QA79R-M … Maintenance | Yes`; `QA79R-R … Reserved | Yes`.
- The column labelled "Offered to clients" mirrors the `active` flag only. Both facts are displayed (State column + flag column), but the label claims availability to clients for a vehicle in maintenance.
- RESERVED: also "Yes"; the oracle for RESERVED is weaker (reserved is not a blocking fault), recorded as observation only.

**Verdict: CONFIRMED** as stated (4/4 runs). The defect claim rests on an Inferred oracle; whether the fix is relabelling (e.g. "Activated") or deriving "offered" from state is a PO decision.

**Evidence.**
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Clie-6fcd7-INTENANCE-RESERVED-vehicles/list.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Clie-6fcd7-INTENANCE-RESERVED-vehicles/test-failed-1.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Clie-6fcd7-INTENANCE-RESERVED-vehicles/trace.zip
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Clie-6fcd7-INTENANCE-RESERVED-vehicles-repeat1/list.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Clie-6fcd7-INTENANCE-RESERVED-vehicles-repeat1/test-failed-1.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Clie-6fcd7-INTENANCE-RESERVED-vehicles-repeat1/trace.zip
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Flee-02c1e-INTENANCE-RESERVED-vehicles/list.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Flee-02c1e-INTENANCE-RESERVED-vehicles/test-failed-1.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Flee-02c1e-INTENANCE-RESERVED-vehicles/trace.zip
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Flee-02c1e-INTENANCE-RESERVED-vehicles-repeat1/list.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Flee-02c1e-INTENANCE-RESERVED-vehicles-repeat1/test-failed-1.png
  - evidence/repro (local only: test-results/)/f2-active-vs-state-F2-Flee-02c1e-INTENANCE-RESERVED-vehicles-repeat1/trace.zip

**Proposed regression test.** Vitest component test of the vehicle table (shared by both views if it is the same component, otherwise one per view): render a vehicle `{state: 'MAINTENANCE', active: true}` and assert the row does not present it as offered to clients (e.g. the cell under the offered/activation column is not "Yes" with label "Offered to clients"), after the PO fixes the wording. Keep `f2-active-vs-state.spec.ts` as the E2E probe for both personas.

## F3 — Interrupted save, then switching editor

**Steps.** SQL fixtures `QA79R-A` (model A-orig) and `QA79R-B` (model B-orig), AVAILABLE, unallocated, inactive, version 0. Sign in as ines.duarte, `/app/fleet/vehicles`. `page.route('**/api/v1/vehicles/*')` holds only the PUT whose URL contains A's id until released. Edit A → Model `A-new` → "Save changes"; wait until the PUT handler is entered. Click Edit on B, fill Model `B-draft`. Release the PUT, wait for its response, settle 1.5 s.

**Expected.** Specified (H13/AC8): DB A = A's values only, B unchanged. Draft retention of B: Ambiguous (O-53/O-54), observation only.

**Actual (identical in both runs).**
- While A's PUT was held: B's Edit button enabled = true. Clicking it closed A's form (A form count 0) and opened "Edit QA79R-B".
- Before release: B editor open (1 form), Model input = `B-draft`.
- After release: PUT 200; **B editor closed** (0 forms), typed `B-draft` discarded; no warning, no alert; only status notice `Vehicle QA79R-A updated.`. Rows: A shows `A-new`, B shows `B-orig`.
- A's PUT body: `{"type":"ELECTRIC_BIKE","attributes":{"model":"A-new"},"version":0}` (no B data).
- DB (version|model): A = `1|A-new`, B = `0|B-orig` — specified oracle satisfied.

**Verdict: CONFIRMED** as observed in exploration (2/2). Persistence is correct (no data corruption). Discarding B's unsaved draft without warning is a UX/PO question (O-53/O-54), not a contract failure.

**Evidence.**
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release/1-before-release.png
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release/2-after-release.png
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release/test-finished-1.png
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release/trace.zip
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release-repeat1/1-before-release.png
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release-repeat1/2-after-release.png
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release-repeat1/test-finished-1.png
  - evidence/repro (local only: test-results/)/f3-interrupted-save-switch-9b746-ditor-and-type-then-release-repeat1/trace.zip
  - Attachments (`before release`, `after release`, `PUT bodies for A`, `db version|model`): evidence/repro/results.json

**Proposed regression test.** Playwright E2E is the right level for the persistence part (real PUT, real DB) — `f3-interrupted-save-switch-editor.spec.ts` already asserts DB A=`1|A-new`, B=`0|B-orig`, and no B data in A's PUT (currently green). If the PO decides drafts must be kept (O-53/O-54), add a Vitest component test of the vehicles page: resolve A's update promise after opening B's editor with a typed value and assert B's form is still open with `B-draft` (or that a discard warning is shown). That assertion would be RED today.

## Files
- `playwright.config.ts`, `helpers.ts` (sign-in, SQL fixtures, trace after sign-in)
- `f1-overview-source-failure.spec.ts`, `f2-active-vs-state.spec.ts`, `f3-interrupted-save-switch-editor.spec.ts` (RED probes; F3 asserts only the specified oracle)
- `run.log`, `results.json`, `test-results/`
