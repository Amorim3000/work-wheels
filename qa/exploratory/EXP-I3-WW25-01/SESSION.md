# EXP-I3-WW25-01: independent exploratory session for WW-25 (PR #79)

| | |
|---|---|
| Session | EXP-I3-WW25-01, run on 2026-12-07 as I3 closeout work after the planned end of I3 (not backdated) |
| Jira | [WW-151](https://work-wheels-tqs.atlassian.net/browse/WW-151) (task), [WW-152](https://work-wheels-tqs.atlassian.net/browse/WW-152) (exploratory Test), story [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25), plan [WW-100](https://work-wheels-tqs.atlassian.net/browse/WW-100) |
| Target | [PR #79](https://github.com/Amorim3000/work-wheels/pull/79), head `cec487f1a7b31c3e484d3bd9c738b1f7a3085f87`, still the head when this sheet was written |
| QA owner | Francisco Correia. Approved the charter, limits, evidence location and Jira permissions on 2026-12-07 |
| Tester | Claude Code, model Claude Opus 5.5 (`claude-opus-5-5`), directed by QA. Independent subagents did the test design and the reproduction |
| Provenance | Evidence was first committed on branch `WW-151-exp-i3-ww25-01` (`613f406`…`d02cc15`, PR #97). On QA's decision it was cherry-picked with `-x` into PR #79, so the validation lives with the change it validates; PR #97 was closed as superseded. The tested commit is still `cec487f` |
| Status | Executed. QA dispositions recorded on 2026-12-07 (below); F2 awaits the PO. No approval, merge or acceptance follows from this sheet |

## Summary

We explored the new vehicle screens of PR #79 on an isolated real stack (PostgreSQL, Authentik, backend, frontend) for 98 browser actions, two short segments within the 30-minute and 100-action limits. The expected results came from the approved requirements, not from the code.

The core story behaves as required:
- registration survives a reload;
- duplicates are refused, including case variants, and a double-clicked Save creates one vehicle (201, then 409);
- a stale edit from a second tab is refused, and the winner's data is kept;
- editing a vehicle in maintenance keeps its state, activation and organization;
- a Client Manager sees only their own organization and gets identical 404s for everything else.

The PR's own E2E specs also passed on this stack (16/16).

Three of the four questions left on the PR turned out to be real and **reproduced independently** from fresh fixtures:

| # | PR question | What we found | Proposed classification (QA Manual §5.6 terms; human decision pending) |
|---|---|---|---|
| F1 | Q3: organizations fail to load | The Fleet Overview shows **"Client Organizations 0"** when the organizations request fails (network abort or HTTP 503). A failed read looks exactly like a genuine zero. When the vehicles request fails, the page correctly says "Unavailable", but it then hides the organizations count too. | **Suspected defect** (oracle inferred from ADR 0013). Small fix in the Overview. |
| F2 | Q1: "Offered to clients" vs "Active" | A vehicle that is **active but in MAINTENANCE** (or RESERVED) is shown as "Offered to clients: **Yes**", both to the Fleet Manager and to the Client Manager of its organization. The column mirrors the `active` flag only. The Overview count "Not Offered To Clients" follows the flag in the same way. The PR copies the approved AC1 wording ("inactive (not offered to clients) until it is activated"); ADR 0013 separates the flag from the operational state. | **Requirement ambiguity.** The conflict is between AC1's wording and ADR 0013, not an implementation mistake. The PO should decide the label ("Active"/"Activated") or whether "offered" depends on state, for the lists and the dashboard. |
| F3 | Q2: saving A while editing B | With A's save still in flight, the user can open B and type in it. When A's save returns, **B's editor closes and the typed draft is lost without warning**. The saved data is correct: A has only A's values and B is unchanged. | **Requirement ambiguity** (UX). Not a contract failure. PO decides whether drafts must survive (O-53/O-54). |
| Q4 | WW-132 in the I3 Test Plan WW-100? | **Unknown: not verifiable with the available tools.** Native Xray plan membership is not stored as Jira links, and no Xray field or API was visible to this session. The Jira text is consistent with "not yet": WW-100 still lists WW-60–66/WW-101 as "intended". WW-25 names WW-102, not WW-132, and has four open "Remaining before Done" items. WW-132's own description (updated 2026-12-07) says the per-Test results and the plan membership have not been read back. Its source CI run (`c4bff41`) predates PR #79. | Blocked on tooling. Manual Xray steps listed below. |

There are also low-severity observations, not reproduced separately:
- **L1:** after a duplicate-identifier refusal, the message "A vehicle with this identifier already exists." stays on screen while the browser blocks a *different* invalid identifier.
- **L2:** the Model field stops at 80 characters (`maxlength`) without saying so. The backend limit (H4) is still respected.
- **L3:** the Save buttons stay enabled while a request is in flight. A double click sends two POSTs. The backend refuses the second (409), so there is no duplicate, but the UI does not prevent it. This is also what makes F3 possible.
- **L4:** after a refused registration, the error is a `role="alert"` (announced), but focus falls back to the page body and the fields have no `aria-invalid`/`aria-describedby`. This was a quick read, not an accessibility audit.

**Not covered.**
- No accessibility audit (O-73/O-74): only the quick read in L4.
- No parallel registration from two sessions (O-51).
- No reload or back navigation during an edit (O-54).
- No other personas in the browser (employee, technician, admin, `sofia.lima`), except through the PR's own `authorization.spec.ts`.
- API boundary rules not re-run: the backend suites own them.
- The native Playwright planner and generator were not run.
- The main-thread token use was not measured.

## QA dispositions (Francisco Correia, QA, 2026-12-07)

Recorded as given by QA after reading this sheet. The terms follow QA Manual §3.2: human decision, then resolution status.

| Finding | QA decision | Resolution status | What happens next |
|---|---|---|---|
| F1 | **Accepted as a bug.** A failed read must not be presented as zero organizations. It must be fixed before PR #79 is approved. | Open (author) | Fix in PR #79; revalidate with [REVALIDATION.md](REVALIDATION.md). A Jira Bug has been drafted and is waiting for QA coordination before it is published. |
| F2 | **Proposal to the PO, through the author.** Keep the operational state and the `active` flag clearly separate. For example, rename "Offered to clients" to "Activation status" with Active/Inactive. Do not anticipate WW-91 (activation). | Pending (PO decision) | Raised on PR #79 for Afonso and the PO. Not a bug unless the PO decides otherwise. |
| F3 | **Accepted as a UX problem.** Proposal: block switching editors while a save is in flight, or another simple fix that prevents losing unsaved input without warning. | Open (author) | The author decides the fix in PR #79 and may justify an alternative. Revalidate with REVALIDATION.md. |
| Q4 | **Pending verification in Xray** (WW-132 membership in WW-100, native WW-152 setup). | Open (QA, manual Xray) | Manual steps in the Xray section below. |
| L1–L4 | Not separately decided; low-severity observations for the author. | — | Listed in the PR #79 review summary. |

**Recommendation for PR #79.** Nothing we saw corrupts data or leaks across tenants. The specified acceptance criteria held wherever we exercised them. F1 is a small, visible fault in a screen this PR introduced: a failed read shown as a valid zero. We recommend that the author fix it, or justify it, before approval. F2 and F3 need a PO decision; they need no code change unless the PO asks for one. A human reviewer decides. **WW-25 acceptance is a separate step (D07):** it still needs the integrated `main` revision's Xray results read back per Test and associated with WW-100, then the PO/QA decision.

## Charter, limits and environment

- Charter: [charter.md](charter.md). Mission: registration, editing and listing against WW-25 AC1–AC8 and H1–H15, looking for interrupted journeys, inconsistent feedback, stale state, multi-session conflicts and tenant leaks. Nine risk areas.
- Limits (QA Manual §5.6): 30 minutes, 100 browser actions, and a token budget of **1.5 M** tokens. QA delegated the number to the agent. Stop at the first limit, environment failure or policy violation.
- Environment: local Docker Compose project `ww-qa79` built from the PR worktree at `cec487f` (`make setup BASE_PROJECT=ww-qa79 PORT_OFFSET=40 && make up`). App on :3040, fresh volumes, synthetic demo seed.
  - The served bundle contained the PR's strings.
  - The backend image came from the Docker cache; that is expected, because PR #79 changes no backend code.
  - Build: 13:39:47–13:42:07 UTC. This was setup and is not counted as session time.
- Personas: `ines.duarte` (Fleet Manager) and `rui.tavares` (Client Manager, Hospital da Ria). Other roles were covered only through the PR's `authorization.spec.ts` run.
- Fixtures: vehicles registered through the UI. States, `active` and organization were set by **test-only SQL** on the isolated database, because no API exists for them: [fixtures-sql.txt](evidence/exploration/fixtures-sql.txt).

### Environment failure (not an application defect)

The first Playwright MCP call (13:42 UTC) failed before any browser action: `Chromium distribution 'chrome' is not found at /opt/google/chrome/chrome`.

QA chose to reconfigure the MCP locally rather than install Chrome. The new configuration is `@playwright/mcp@0.0.86 --browser chromium --headless --isolated --executable-path ~/.cache/ms-playwright/chromium-1255/...`. Its bundled playwright-core 1.66.0-alpha expects Chromium revision 1255, which is the installed one.

Claude Code was restarted. The MCP was validated with one navigation, and the session clock restarted. Nothing was counted before that.

## Measurements

| Measure | Value |
|---|---|
| Exploration time | Segment 1: 13:53:50–13:56:53 UTC. Segment 2 (double submit and accessibility read): about 14:10:40–14:10:56 UTC. Times are from `date -u` on the host and cover only the browser session. The independent reproduction ran in between (about 7.4 min, measured by the harness). Total elapsed time stayed inside the 30 minutes from 13:53:50 |
| Browser actions | **98**: segment 1 ≈ 86, segment 2 = 12, recounted from the scripts (appendix). Clicks (a double click counts as two), fills, selects, navigations, reloads, screenshots, tab and context opens, route injections and direct API requests each count as one; page reads do not. At the end of segment 1 the live estimate was about 95, and segment 1 stopped there to keep a margin. The recount gave 86, which left room for segment 2. Under the cap of 100 |
| Tokens and cost | Oracle designer subagent 85,183 tokens. Reproducer subagent 87,954 tokens. Native healer run (headless `claude -p`) USD 0.094, 849 output tokens. **The main-thread tokens cannot be measured from inside the session.** QA can read them with `/cost`, so whether the whole session stayed within 1.5 M is not verified |
| Findings | 3 reproduced (F1 suspected defect; F2 and F3 requirement ambiguities), 4 low observations (L1–L4), 0 false positives. 1 environment failure before the session (Chrome missing, see above). 1 **agent error, correctly self-attributed**: script 4 timed out reading the form after a successful save had closed it. The agent checked the page and the database before drawing any conclusion, and did not report it as an application failure |

## How each methodology was applied

| QA Manual element | Done | Notes |
|---|---|---|
| Independent test design (D16, §5.3) | Yes | A subagent wrote [oracles.md](oracles.md) (75 rows: 46 Specified, 18 Inferred, 11 Ambiguous). It read only the vehicle contract, us05.md, ADR 0013/0016 and the charter; never `app/` or the PR. |
| Autonomous browser exploration with Playwright MCP (§5.6) | Yes | The next action was chosen from what the page showed. Example: after the duplicate refusal we probed the browser-side format checks, which revealed L1. |
| Independent reproduction (§5.6, GUITester) | Yes | A separate subagent, given only the finding statements and oracles, reproduced F1–F3 twice each from fresh `QA79R-*` fixtures with standalone Playwright Test 1.65.1. Report: [evidence/repro/REPORT.md](evidence/repro/REPORT.md). |
| Playwright Test Agents: healer (§5.3) | Yes, once | The native `playwright-test-healer` (generated by `npx playwright init-agents --loop=claude`, 1.65.1) ran headless on the F1 RED probe. Its session log shows one `mcp__playwright-test__test_run` call that ran the 4 tests. It classified both failures as **product defects**, changed no file (the spec's SHA-256 is unchanged), and did not weaken assertions. See [evidence/healer](evidence/healer/). |
| Playwright Test Agents: planner and generator | **Not run** | The definitions need the `playwright-test` MCP server, which was not loaded in this session. The healer worked only through a separate headless run. The planner's role was covered by the oracle subagent and the charter. The generator's role (findings to regression tests) was done by the reproducer writing the specs. That substitutes for the native agents and is not native adoption. |
| Defect pattern catalogue (§5.6) | Not done | There is no catalogue yet. F1–F3 are candidate patterns: "failed source shown as zero", "flag label implies availability", "async completion closes another editor". |
| Human disposition and Jira Bugs (§3.2, §5.6) | **Pending** | No Bug issues were created; that waits for the human classification. |

<details>
<summary>Technical detail: expected vs observed, by oracle</summary>

Oracle IDs refer to [oracles.md](oracles.md). "API" rows not listed here were not re-executed: the business rules are covered by `VehicleApiIT` and Cucumber WW-60…WW-101, and repeating them here would duplicate acceptance tests.

| Oracle | Scenario | Expected | Observed | Result |
|---|---|---|---|---|
| O-01/O-02 | Register `QA79-001` and reload | Listed once, Available, inactive, unallocated | "Vehicle QA79-001 registered (inactive)." Row `Available / No / Unallocated`, the same after reload. DB `AVAILABLE, active=f, org null` | As expected |
| O-58 | New vehicle shown inactive and Available separately | Separate facts | State "Available", "Offered to clients: No", plus a hint text | As expected |
| O-31/O-32 | Register `qa79-001` (case variant) | 409, original unchanged, no success shown | POST 409, form says "A vehicle with this identifier already exists.", original unchanged | As expected |
| O-18, O-25 | `AB`, `QA/79` in the form | Refused, nothing created | Blocked by browser validation ("Please lengthen…", "Please match the requested format."), no POST sent | As expected (L1 seen) |
| O-35 (UI) | 81-character model | Refused (API 422) | Field accepts only 80 characters, so an 80-character model was saved | Consistent with H4 (L2) |
| O-10, O-11 (UI) | Edit form of a MAINTENANCE vehicle | Identifier and type not changeable | Identifier locked, type disabled, hint "The type can only change while the vehicle is available." | As expected |
| O-13, O-17, O-61 | Edit model of active MAINTENANCE `QA79-002` | State, active and organization kept | DB after edit: `MAINTENANCE, active=t, Hospital da Ria, version 1` | As expected |
| O-16 | Retired vehicle in the list | Ambiguous | No Edit button for `QA79-011` (RETIRED) | Answers the ambiguity: the UI hides the action |
| O-47/O-48 | Two tabs edit `QA79-001`, A then B | A 200, B 409, A's data kept, B informed | B: PUT 409 `VEHICLE_VERSION_CONFLICT`, alert "Someone else changed this vehicle in the meantime. The list was reloaded; open it again.", row shows `Tab-A` | As expected |
| O-52/O-53/O-54 | Save A in flight, then edit B | A only A's values, B unchanged. Draft handling ambiguous | Persistence correct. B's editor closed and draft lost when A returned | **F3** |
| O-50 | Double-click Save on Register `QA79-030` | At most one vehicle; second request 409. UI blocking ambiguous | POSTs 201 then 409; one row; success notice shown | As expected for the specified part (L3 for the UI) |
| O-55 | Vehicles request fails | Unavailable, not 0 | "Unavailable (NETWORK_ERROR)" for the whole summary | As expected (it also hides the organizations count) |
| O-56 | Organizations request fails (abort or 503) | Unavailable, not 0 | "Client Organizations 0", no alert | **F1** |
| O-59 | Active vehicle in MAINTENANCE | Not presented as offered | "Offered to clients: Yes" (Fleet and Client lists) | **F2** |
| O-60 | Active vehicle in RESERVED | Ambiguous | "Offered to clients: Yes" | Observation, part of F2 |
| O-62 | Client Manager list | Only own organization | Only `QA79-002` (Hospital da Ria), no Register or Edit, no organization column | As expected |
| O-63 | Client Manager GET by id: other org, unallocated, random, malformed | 404 `VEHICLE_NOT_FOUND`, identical bodies | All four: `404 {"detail":"Vehicle not found",…,"code":"VEHICLE_NOT_FOUND"}` | As expected |
| O-64 | Client Manager opens `/app/fleet/vehicles` | No fleet data | "Access denied. Your role does not give access to this area." | As expected |
| O-65 | Client Manager POST with CSRF token | 403 `ACCESS_DENIED` | 403 `ACCESS_DENIED` | As expected (PUT not tried) |

Not executed in this session: O-03–O-09 and O-14/O-15 (API rules; existing backend tests); O-19–O-24 and O-26–O-30 (identifier boundaries at the API); O-33/O-34/O-36–O-46 (API validation); O-49 and O-51 (parallel PUT, parallel register); O-66–O-70 (other personas, unauthenticated, CSRF; partly covered by the PR's `authorization.spec.ts`); O-71/O-72; **O-73/O-74 accessibility** (only the quick read in L4); O-75 (Xray, read-back only).

</details>

<details>
<summary>Technical detail: findings with reproduction steps and proposed regression tests</summary>

**F1. A failed organizations read is shown as 0** (oracle O-56, Inferred from ADR 0013)
1. Sign in as `ines.duarte`.
2. `page.route(/\/api\/v1\/organizations(\/|\?|$)/, r => r.abort('failed'))`, or fulfil it with 503.
3. Open `/app/fleet`.
4. Observed: Summary shows "Client Organizations 0"; vehicle counts are correct; no alert. A normal load shows 2.
5. Control: failing `/api/v1/vehicles` gives "Unavailable (NETWORK_ERROR)/(ERROR)" for the whole summary.

Reproduced 4/4 (abort and 503, twice each); controls 4/4. Probe: [f1-overview-source-failure.spec.ts](evidence/repro/f1-overview-source-failure.spec.ts) (RED today). Native healer: product defect, no change.

*Proposed regression:* a Vitest component test of the Fleet Overview. The organizations client rejects (network error, and a 503 problem) while the vehicles client resolves. Assert that the Client Organizations item shows an unavailable indication and not `0`, and that the vehicle counts render. Keep the E2E probe as the acceptance-level check.

**F2. An active vehicle in MAINTENANCE or RESERVED is shown as "Offered to clients: Yes"** (oracle O-59 Inferred, O-60 Ambiguous)
1. SQL fixture: vehicle `MAINTENANCE`, `active=true`, organization Hospital da Ria.
2. Fleet Manager: `/app/fleet/vehicles`. Client Manager `rui.tavares`: `/app/client`.
3. Observed: the "Offered to clients" column says Yes in both views. The column mirrors `active` only.

Reproduced 4/4. Probe: [f2-active-vs-state.spec.ts](evidence/repro/f2-active-vs-state.spec.ts). It fails today and asserts the MAINTENANCE case only. It is **pending a PO decision**, not a confirmed regression: the PR follows the approved AC1 wording.

*Proposed regression (after the PO decides the wording):* a Vitest test of the vehicle table rendering `{state:'MAINTENANCE', active:true}`. Assert that the row does not claim the vehicle is offered to clients.

**F3. An in-flight save of A closes B's editor and discards B's draft** (O-52 Specified for persistence; O-53/O-54 Ambiguous for the draft)
1. Two AVAILABLE vehicles, A and B.
2. Hold A's PUT with `page.route`. Edit A, change the model, Save.
3. While the PUT is held, click Edit on B (enabled) and type a model.
4. Release the PUT.
5. Observed: PUT 200; B's editor closes and its draft is gone; only the notice "Vehicle A updated."; DB A = `1|A-new`, B = `0|B-orig`; A's PUT body has no B data.

Reproduced 2/2 (and once in exploration). The probe [f3-interrupted-save-switch-editor.spec.ts](evidence/repro/f3-interrupted-save-switch-editor.spec.ts) asserts only the specified persistence oracle, and is green.

*Proposed regression if the PO wants drafts kept:* a Vitest test that resolves A's update after B's editor is open with a typed value, and asserts that B's form and value survive or that a discard warning appears.

**L1.** After a 409 duplicate message, entering `AB` or `QA/79` triggers browser validation, but the old 409 text stays visible. Seen once. Low severity. Not reproduced separately.

**L2.** The Model input has `maxlength=80`: an 81-character entry is cut to 80 without feedback. It is consistent with H4. Low severity, UX only.

</details>

<details>
<summary>Technical detail: PR checks run in this session</summary>

- PR #79's E2E specs `tests/vehicles.spec.ts` and `tests/authorization.spec.ts` ran against the `ww-qa79` stack at `cec487f`. Command: `COMPOSE_PROJECT_NAME=ww-qa79 npx playwright test tests/vehicles.spec.ts tests/authorization.spec.ts`. Result: **16 passed, 0 failed, 0 skipped**, twice (14:06 UTC). JUnit: [evidence/pr79-e2e-vehicles-authorization-junit.xml](evidence/pr79-e2e-vehicles-authorization-junit.xml).
- Not run here: `make verify`, the unit and integration suites, and the other E2E specs. CI on the PR head is the evidence for those, and this session does not re-assert it.

</details>

<details>
<summary>Technical detail: Xray read-back (Q4) and what remains for WW-25</summary>

- **Available here:** the Atlassian Jira MCP, which reads and writes issues. `discover` returned no Xray operation. The `XRAY_CLIENT_ID`/`XRAY_CLIENT_SECRET` credentials exist only as GitHub Actions secrets. Native Test type, plan membership and per-Test run statuses therefore could not be read or set: **BLOCKED**, not attempted by other means. `xray-import.yml` was not dispatched; it imports results and would not configure WW-152.
- **Jira read-back (2026-12-07):**
  - WW-100 (Test Plan): links only WW-76 and WW-104. It lists WW-60–66 and WW-101 as "intended", and its evidence note still refers to WW-102.
  - WW-132 (Test Execution, 2026-12-01): no Jira issue links. Its plan membership is not visible through Jira.
  - WW-25: links WW-102, not WW-132. All four "Remaining before Done" items are unchecked.
  - WW-152 (issue type Test): links to WW-151 and "tests" WW-25. Native Xray test type not verifiable.
- **Manual Xray steps for QA (WW-76 runbook):**
  1. In Xray, set WW-152's test type to Generic (exploratory charter), or Manual, as the QA owner prefers.
  2. Add WW-152 to Test Plan WW-100.
  3. Create a Test Execution for WW-152 at `cec487f` and record the actual result. Our proposal: FAIL or "EXECUTING with defects", given F1 and F2, but QA decides.
  4. Do not reuse WW-132 for it. WW-132 holds the backend acceptance Tests.
  5. For WW-25 acceptance (D07): after merge, take the CI run of the integrated `main` revision, import it, read back WW-60–66 and WW-101 one by one, associate the execution with WW-100, and only then record the PO/QA decision.

</details>

<details>
<summary>Technical detail: action ledger and tools</summary>

Browser actions per step (Playwright MCP, `browser_run_code_unsafe` scripts unless noted):
1. Validation navigate: 1
2. Sign-in and Fleet: 5
3. Register and reload with screenshot: 8
4. Four register attempts (duplicate, 2 characters, slash, 81-character model): 13
5. Three attempts with validity read-out and screenshot: 11
6. Q3 route injections, reloads and screenshots: 8
7. Q2 held PUT and editor switch: 8
8. Q1 SQL fixtures, then list, edit in MAINTENANCE and Overview: 6
9. Two-tab stale version: 11
10. Client Manager context, sign-in, list, Fleet URL, 5 API GETs, CSRF and POST: 15

Segment 1 total ≈ 86. Segment 2: navigation, two clicks on Register, four fills, a double click (2) and a click, plus a screenshot = 12. **Total 98.**

Tools and versions:
- Claude Code with Claude Opus 5.5.
- Playwright MCP `@playwright/mcp@0.0.86` (playwright-core 1.66.0-alpha-2026-11-18), Chromium 159.0.8154.6 (revision 1255), headless and isolated.
- `@playwright/test` 1.65.1, the pinned project version, for the reproduction and the PR specs.
- Native Playwright Test Agent definitions generated by `npx playwright init-agents --loop=claude` (1.65.1): [evidence/playwright-test-agents](evidence/playwright-test-agents/).
- Docker 29.8.2.

Not committed:
- Playwright traces: about 4 MB, and they contain demo session cookies. Kept locally only.
- The `.playwright-mcp` snapshots.
- The demo password: never written to evidence (grep-checked).

</details>
