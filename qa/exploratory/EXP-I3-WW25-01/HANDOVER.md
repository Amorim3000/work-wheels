# Handover — EXP-I3-WW25-01 (paused for a Claude Code restart, 2026-12-07)

Temporary working note for resuming the session after the restart. It will be replaced by the session sheet before the PR.

## Where things are
- **PR under test:** #79, head `cec487f1a7b31c3e484d3bd9c738b1f7a3085f87` (re-check that it is still the head before the recommendation).
- **Worktree under test (detached, read-only use):** `/home/souofrancisco/Development/University/work-wheels/ww-qa-pr79` at `cec487f`, clean apart from the git-ignored `app/.env`.
- **Evidence worktree:** `/home/souofrancisco/Development/University/work-wheels/ww-qa-evidence`, branch `WW-151-exp-i3-ww25-01` from `origin/main` `db4ade0`. Evidence goes under `qa/exploratory/EXP-I3-WW25-01/`. Push and a draft PR were authorised by QA; nothing has been pushed yet.
- **Stack:** Compose project `ww-qa79` (`make setup BASE_PROJECT=ww-qa79 PORT_OFFSET=40`, then `make up` from the PR worktree). App http://localhost:3040, API http://localhost:8120, Authentik http://localhost:9040, Mailpit http://localhost:8065, PostgreSQL 5472. Build ran 13:39:47–13:42:07 UTC (setup, not session time). All services were healthy. The served bundle contains the PR strings ("Offered to clients", "Register vehicle"). The backend image was reused from the Docker build cache, which is expected: PR #79 changes no backend code.
- **DB fixture access:** `docker compose -p ww-qa79 -f app/compose.yml --env-file app/.env exec -T db psql -U workwheels -d workwheels` (run from the PR worktree).
- **Demo password:** `WW_DEMO_PASSWORD` in the PR worktree's `app/.env`. Never copy it into evidence.

## Decisions by QA (Francisco Correia, 2026-12-07)
- Charter approved as written: 30 min, 100 browser actions, stop at the first limit.
- Token budget: QA delegated the choice. The agent set 1.5 M tokens for the whole session, including subagents.
- Evidence: branch `WW-151-exp-i3-ww25-01` plus a draft PR; no merge.
- Jira: plain-language comments allowed, and the issue checklists may be updated; statuses stay unchanged.
- Playwright MCP: reconfigure locally to Chromium (option 3). No Chrome install, no global changes.

## Progress so far
1. QA Manual read (Google Doc "Work Wheels — Quality Manual | I3 (27 Nov 2026)", §3.2, §5.3, §5.6, §6.4, D07, D16, D18).
2. Independent oracles: `oracles.md` (75 rows: 46 Specified, 18 Inferred, 11 Ambiguous). A general-purpose subagent produced them from `vehicle-contract.md`, `us05.md`, ADR 0013/0016 and the charter only, without reading `app/` or the PR. It used 85,183 tokens and 7 tool calls in 129 s.
3. Playwright Test Agents: `npx playwright init-agents --loop=claude` (Playwright 1.65.1) generated planner, generator and healer definitions plus a `playwright-test` MCP server in a scratch folder. They need the `playwright-test` MCP server, which is not loaded in this session. After the restart, decide whether to run them via headless `claude -p` with that MCP config, or to record the limitation.
4. **Environment failure (not an application defect):** at 13:42 UTC the first Playwright MCP call failed before any browser action: `Chromium distribution 'chrome' is not found at /opt/google/chrome/chrome`. The session clock is paused with **0 browser actions and about 0 minutes used**.
   - Fix: the local-scope MCP config is now `npx -y @playwright/mcp@0.0.86 --browser chromium --headless --isolated --executable-path ~/.cache/ms-playwright/chromium-1255/chrome-linux64/chrome`.
   - Compatibility check: @playwright/mcp 0.0.86 depends on playwright-core 1.66.0-alpha-2026-11-18. That version's `browsers.json` expects Chromium revision 1255 (Chrome for Testing 159.0.8154.6), the same build that is installed.
5. Read-only checks:
   - Dependabot #91 is rebased onto main `db4ade0`. All checks are green; the merge is blocked only by the required review.
   - Main CI on `db4ade0` passed (run 47829204297). The E2E run 47831821295 was still in progress at 13:45.
6. Xray:
   - No Xray operation is available through the Atlassian MCP, and the `XRAY_*` credentials exist only as GitHub secrets. Native test type and plan membership are therefore BLOCKED here.
   - Jira read-back: WW-100 (Test Plan) lists WW-60–66 and WW-101 as "intended" and does not link WW-132.
   - WW-25 references WW-102, not WW-132. WW-132 (Test Execution, created 2026-12-01 by Afonso) has no Jira issue links.

## Next steps after the restart
1. Validate the MCP with one simple action (navigate to http://localhost:3040). Restart the session clock and count the browser actions.
2. Explore according to the charter and the oracles; the four PR questions are Q1–Q4 in the PR comment.
3. Reproduce suspected defects independently: a separate subagent with a fresh context and fresh fixtures, given only the finding statement and the oracle.
4. Write the session sheet, commit, push, and open a draft PR. Add Jira comments and checklist updates to WW-151, WW-152 and WW-25.
5. Final report: recheck the PR head, #91 and the main CI.
