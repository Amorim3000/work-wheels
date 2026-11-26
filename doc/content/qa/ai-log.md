# AI review log (I2, WW-55 / WW-56 / WW-57)

Dates 2026-11-19. This log is evidence for AI3 (AI-assisted review), AI4 and AI5. Rule: a *human decision* is written only when a person actually made it. Until then the column says **pending**; nothing here is a retroactive approval.

## 1. Instructions given to agents

| Agent | Instruction (summary) | Constraints stated |
|---|---|---|
| Claude Code, Sonnet 5.5 (session `work-wheels-32`) | One long prompt from the user (in Portuguese): act as QA engineer for WW-20, WW-55, WW-56, WW-57; build the 34-practice matrix; write QA Manual v1 with AI policy and declaration; review 15 stories and 16 Xray records; Cucumber for WW-25 without mocks; real Xray import or documented blocker; SLOs and k6; review WW-20; use Codex for independent review; record human decisions; no automatic merge; separate branches and PRs | No invented evidence, no artificial results, no concurrent edits of the functional agent's files |
| Same, follow-ups | Report language: English. Jira writes: comments and new Xray Tests allowed. For Xray credentials: investigate with the available MCPs before concluding they are unavailable | Do not confuse a Jira API token with an Xray API key; never expose secrets |
| Advisor (stronger reviewer model, no tools) | Consulted twice by the session: before the first edit, and at completion | Read-only advice; the author decides |
| Codex CLI, model `gpt-6-luna` as configured locally | `codex review --base origin/main` on branches WW-56 and WW-57 (and WW-55 after commit) | Review only; no write access used |
| Peer session `work-wheels-4e` | Asked whether it owned WW-25 and could confirm an API contract | It does not own WW-25; it edits documentation only |

## 2. Changes produced

| Branch (own worktree) | Files |
|---|---|
| `WW-55-qa-manual-v1` | `doc/content/qa/quality-manual.md`, `gap-register.md`, `story-review.md`, `ai-log.md`, `index.md`, nav in `doc/mkdocs.yml`, `docs/TQS26-Quality-Manual-v1.pdf` |
| `WW-56-bdd-xray-ww25` (PR [#39](https://github.com/Amorim3000/work-wheels/pull/39)) | `app/backend/pom.xml` (Cucumber test dependencies), `src/test/**/acceptance/*`, `src/test/resources/features/fleet/vehicle-registration.feature`, `junit-platform.properties`, `.github/workflows/ci.yml` (artifact), `xray-import.yml`, `doc/content/qa/ww-25-acceptance.md`; Jira Tests WW-60…WW-66 |
| `WW-57-slo-k6` (PR [#40](https://github.com/Amorim3000/work-wheels/pull/40)) | `app/load/k6-booking-flow.js`, header of `k6-smoke.js`, `.github/workflows/load-test.yml`, `doc/content/qa/slo-and-load.md` |

Files of the functional agent were not touched (verified with `git diff --stat origin/main` per branch). `pom.xml` and `mkdocs.yml` are shared surfaces: expect trivial merge conflicts.

## 3. Findings, verification and disposition

| ID | Source | Finding | Verification | Class | Human decision |
|---|---|---|---|---|---|
| F-01 | Advisor | The current checkout holds unpushed OIDC commits and a dirty tree; branching from it would mix work | `git status`, `git log origin/main..HEAD` confirmed 4 local commits and edits | true | pending |
| F-02 | Advisor | Empty secret list and 404s may mean "not admin", not "absent" | `gh api repos/...` → `admin:false`; classified as *not verifiable* | true, applied | pending |
| F-03 | Advisor | JUnit import endpoint creates Tests for unmapped cases | Xray docs; workflow rewritten to Cucumber import with a tag guard | true, applied | pending |
| F-04 | Advisor | Jira WW-25 criteria 5–7 differ from `us05.md`; WW-40 misses AC3, AC4, tenancy | Jira JQL and file read | true, reported in [story review](story-review.md) | pending |
| F-05 | Advisor | A test run counts only with a real execution; do not create a Test Execution through the MCP | Followed: none created | true, applied | pending |
| F-06 | Author self-review | The first draft of the manual (AI-written) claimed earlier documentation said "checklist complete" for unexecuted items. The previous documents say the opposite | Re-read `qa/index.md` and `ci.md` | **AI error**, removed before commit | n/a (caught by author) |
| F-07 | Author self-review | Feature tags `@WW-25 @WW-40` would map seven scenarios to one Xray Test | Xray docs sample uses `@TEST_<key>` per scenario | real defect in own output, fixed with atomic Tests | n/a |
| F-08 | Run | k6 prints `✓` for thresholds with no samples after an abort | `k6 run` output, exit code 108 | tool quirk, documented | n/a |
| F-09 | Peer `4e` | No type enum exists; roles exist only in unpushed commits; main has no JPA or security dependency | `pom.xml`, git history | true | pending |
| F-10 | Codex, WW-56 | No actionable defect found. Codex could not run Maven (not installed in its environment), so this is a read-only review, not build evidence; the author ran `mvn verify` in Docker | Author's own runs, recorded in the WW-25 acceptance page of PR WW-56 | no finding | pending |
| F-13 | Author, after the advisor's review | **Codex false negative:** the WW-56 branch still told readers to run `-Dcucumber.filter.tags="@WW-25"`, a tag removed in the retagging, so the command selects no scenario. Codex reported "no actionable defects" | Grep of the branch | real defect, fixed in the next WW-56 commit | pending |
| F-14 | Advisor, on the manual | Definition of done was promoted to a section of its own, shifting the numbering away from the template; the strategy table said Cucumber ran in a "separate profile", but it runs in the normal Failsafe run with `@wip` excluded | Template read again; `junit-platform.properties` | true, fixed | pending |
| F-11 | Codex, WW-57, [P2] `k6-booking-flow.js:53-54` | A run with no vehicles found skips every booking, so the booking latency threshold passes with zero samples | Reproduced the principle with a k6 script: a threshold on an empty metric passes; `count>0` fails with exit code 99 | true, fixed in commit `279e91b` | pending |
| F-12 | Codex, WW-57, [P2] `k6-booking-flow.js:12` | One bearer token cannot exercise the mixed-organization load that SLO1 states | Script used one `TOKEN` | true, fixed in `279e91b` (`TOKENS`, at least 3, rotated per VU) | pending |
| F-15 | Codex (gpt-6-luna, high), WW-25 branch, High, `VehicleController.java:61` | Membership with null `organizationId` gets global vehicle scope | Read the code: `Optional.map` of a null yields empty, so `orElseThrow(AccessDeniedException)` runs; the comment on the method states the intent | **false positive** (no test pins it; open as a recommendation) | pending |
| F-16 | Codex (same run), Medium, `MqttTelemetryConsumer.java:144` | A rejected SUBSCRIBE is only logged and health stays UP | Read the code: no retry, health used connection state only | true, fixed: `subscribed` flag, retry every 30 s, health UP only when subscribed; `TelemetryMqttIT` and `TelemetryMqttOutageIT` pass. No new test forces a broker-side SUBSCRIBE rejection | pending |

Reviewer false positives so far: none. Codex false negatives: 1 (F-13), plus a clean report on the manual (WW-55) that did not catch F-14; F-06 and F-07 are defects of the AI author's own output.

## 4. Independent review by Codex

Command (from each worktree): `codex review --base origin/main` on the committed branch diff, model `gpt-6-luna` as configured locally. A custom prompt cannot be combined with `--base` in this CLI version (the first attempt with a prompt exited with a usage error), so the review used its default instructions. Final messages, unedited:

**WW-56 (`WW-56-bdd-xray-ww25`):**

> No actionable defects were identified in the changes. The backend Maven verification could not be run because Maven is not installed in the environment.

**WW-57 (`WW-57-slo-k6`):**

> The booking-flow test can pass without making any booking requests, and its workload does not match the documented mixed-organization SLO. These gaps make its results unreliable as evidence for the proposed objectives.
>
> - [P2] Fail the run when no booking requests are made: `app/load/k6-booking-flow.js:53-54`. If searches return no vehicles, the loop skips every `POST /api/v1/bookings`; the setup guard only checks that search returns 200. With no booking samples, the booking latency threshold can pass without measuring SLO1, so the run may report success despite having tested no booking flow. Require at least one booking attempt (or abort when the seeded data cannot produce one).
> - [P2] Exercise the documented mixed-organization workload: `app/load/k6-booking-flow.js:12`. The SLO defines the load as spanning mixed organizations, but every request uses the same bearer token, so this script exercises only that token's organization and cannot validate the documented workload. Use credentials representing the seeded organizations or revise the SLO and test setup to match.

**WW-55 (this manual):**

> No actionable defects were identified in the changes. The documentation build could not be verified because MkDocs is not installed in the environment.

Codex had no access to the template or to Jira, so it could not check the matrix against them.

Limits of this evidence: one model, default review instructions, a read-only look at the diff. The review of WW-56 is not a substitute for the build and test runs recorded in the PR.

## 5. Human work not done by AI

Decisions by the user in this session: report language (English), permission to write to Jira (comments and new Tests), instruction to investigate Xray credentials autonomously. Still human-only: creating the Xray API key and repository secrets, enabling branch protection, approving SLOs, completing student numbers and the declaration rows of other members, approving and merging the PRs.

## 6. Measures (method in the manual, §6.6)

| Measure | Value on 2026-11-19 |
|---|---|
| M1 AI share of merged PRs | not measured (no PR merged since the policy) |
| M2 AI trailers on `origin/main` | 0 of 37 commits |
| M2 AI trailers on the three QA branches | every commit carries the `Co-Authored-By` trailer |
| M3 findings accepted / rejected / false positive | 0 / 0 / 0 recorded; all dispositions pending |
| M4 rework | not measured |
| M5 first-attempt gate failures on AI PRs | not measured (PR CI results not yet available) |
