# Revalidation of PR #79 after the author's update (EXP-I3-WW25-01, follow-up)

Use this procedure when Afonso pushes a new head to PR #79. It re-checks F1–F3 with the same oracles, plus the scenarios the first session did not cover. Record the results as a new segment (for example EXP-I3-WW25-02) in a new session sheet in this folder. Do not overwrite SESSION.md.

## What must hold

| Item | Pass condition | Source |
|---|---|---|
| F1 | When the organizations request fails (network abort, or HTTP 503), the Overview shows the client-organizations count as **unavailable**, never `0`. The vehicle counts still render. A genuine empty list still shows `0`. | QA decision (bug); ADR 0013 "a source that cannot be read is shown as unavailable, never as 0" |
| F2 | Whatever the PO decided. If the "Activation status: Active/Inactive" proposal is accepted: an active vehicle in MAINTENANCE or RESERVED is no longer presented as "offered to clients", in the Fleet list, the Client list and the Overview tile. If the PO keeps the current label, record that decision and keep the probe as a documented exception. | PO decision; AC1 wording; ADR 0013 |
| F3 | While a save of vehicle A is in flight, either the user cannot switch to another editor, or B's editor and its unsaved input survive A's completion. If neither holds, the user must at least be warned before losing it. The saved data stays correct: A has only A's values, B is unchanged. | QA decision (UX); H13/AC8 for persistence |
| Regression | The PR's own E2E specs (`vehicles`, `authorization`) pass, and the PR's CI is green on the new head. Each fix comes with a component test that would fail without it. | QA Manual §5.6 "Regression and backlog" |

## Steps

1. **Pin the new head.** Run `gh pr view 79 --json headRefOid`. All results refer to that SHA.
2. **Update the review worktree.** It is locked under `worktrees/review-pr79`. Run `git -C worktrees/review-pr79 fetch origin && git -C worktrees/review-pr79 checkout --detach <new-sha>`.
3. **Start the isolated stack.** From `worktrees/review-pr79`, run `make up`. The `app/.env` already names Compose project `ww-qa79` with ports offset by 40 (app on :3040). The volumes still hold the first session's QA79-* rows.
   - To start from clean data, run `make reset FORCE=1`. It destroys only `ww-qa79` volumes, so ask QA first.
4. **Prove what is being served.** Grep the served bundle for a string the fix introduced, and record the image IDs (`docker compose -p ww-qa79 images`).
5. **Re-run the probes.** They are in `evidence/repro/` and use Playwright Test 1.65.1.
   ```
   WW_DEMO_PASSWORD_FILE=<file with WW_DEMO_PASSWORD from app/.env> \
   WW_CHECKOUT=<absolute path of worktrees/review-pr79> \
   npx playwright test --repeat-each=2
   ```
   Against another stack, also set `WW_COMPOSE_PROJECT` (its Compose project), `WW_ENV_FILE` (its env file, relative to `WW_CHECKOUT`, for example `app/.env.e2e`) and `WW_BASE_URL` (its frontend). The defaults are the first session's `ww-qa79` stack.
   Expected results after the fixes:
   - F1 probes pass, and the vehicles controls still pass.
   - The F2 probe passes, or is recorded as a PO exception.
   - The F3 spec still passes. If the fix blocks the editor switch, the "click Edit on B" step must be adapted, because the button should then be disabled. Change the step, never the assertion on persisted data. The healer rule (§5.3) applies: repair locators or synchronisation only, and keep the oracle.
6. **Run the PR's own E2E specs.** From `app/e2e`, run `COMPOSE_PROJECT_NAME=ww-qa79 npx playwright test tests/vehicles.spec.ts tests/authorization.spec.ts`.
7. **Bounded exploration of the gaps.** Use Playwright MCP, inside the same session limits: 30 min, 100 actions, token budget agreed with QA. Not covered last time:
   - **Accessibility (O-73/O-74):** keyboard-only registration and edit; error announcement and focus after a 409 or 422 (L4); labels on the attribute name and value fields.
   - **Reload or back navigation during an edit (O-54):** nothing persisted unless Save completed. Note what happens to the draft.
   - **Parallel registration (O-51):** two sessions register `QA79-031` and `qa79-031` at the same time. Exactly one 201, the other a 409.
   - **Double submit (L3):** check whether the fix for F3 also stops the second POST.
   - **Other personas in the browser:** `sofia.lima`, and an employee or technician on `/app/fleet/vehicles` ("Access denied").
   - **Regression around the fixes:** Organizations and People sections still load; the Overview quick actions still work.
8. **Record.** Write a new sheet with the same structure as SESSION.md:
   - SHA, times, actions, tokens;
   - expected and observed results;
   - PASS, FAIL or NOT_RUN per item;
   - screenshots;
   - the disposition requested from QA.
9. **Close the loop.**
   - Comment on PR #79 with the result. That comment is not an approval: a human reviewer decides.
   - Update the WW-151 checklist item "revalidate the final PR revision".
   - WW-25 stays In Review until D07 is met after merge.
10. **Stop the stack.** From `worktrees/review-pr79`, run `make down` (volumes kept).

## After merge (WW-25, D07): separate from PR approval

1. Take the CI run on the integrated `main` revision that contains PR #79. Its Cucumber artefact feeds the Xray import (`xray-import.yml`, dispatched by a person with Xray access).
2. In Xray, read back the result of each Test: WW-60–66 and WW-101. Do not infer PASS from the import.
3. Associate that Test Execution with Test Plan WW-100. Add WW-152's execution there as well, if QA wants the exploratory evidence in the plan.
4. The PO and QA record the acceptance decision on WW-25.
