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

## 7. Architectural alignment (2026-11-26, PR #43)

Three implementation agents (Claude Code, Sonnet 5.5, one worktree each: fleet and telemetry, API conventions and tenant isolation, identity and BFF) worked from the PR #43 head `2ddb8e7`; the author merged their branches and ran the checks. Independent review: `codex review --base 2ddb8e7` (`gpt-6-luna`, high), read-only. Dispositions stay **pending** until a person decides.

| ID | Source | Finding | Verification | Class | Human decision |
|---|---|---|---|---|---|
| F-17 | Codex, alignment review, P1, `TenantContextFilter.java:33` | The tenant filter runs after Spring Security clears the context, so no scope is bound and RLS returns no rows | Spring's `FilterChainProxy` runs later servlet filters inside its own call, the context is cleared after the whole chain. `VehicleApiIT` (non-superuser role, RLS forced, real HTTP) lists the client manager's own vehicles and the fleet manager's all; Playwright 52/52 on the merged stack shows the same | **false positive** | pending |
| F-18 | Author, at merge | `TenantContextFilter` accepted only a `Jwt` principal. The browser session (BFF) principal is an `OidcUser`, so browser users would have had no scope and seen no vehicles. The two branches were each green alone | Compile error after the merge led to the code; fixed with `Identity.subject` and a fail-closed rule (one organization across the granted organization roles); `TenantContextFilterTest` (3 cases) | true, fixed | pending |
| F-19 | Author, at merge | `concurrentRegistrationsDifferingOnlyByCaseCreateExactlyOneVehicle` counted rows with a case-sensitive match, so it failed whenever the lower-case request won the race (observed once in two runs) | Failure output `expected 1 but was 0`; helper now counts case-insensitively; second full run green | true (test defect, not a product defect), fixed | pending |
| F-20 | SonarCloud PR #43, `java:S8786`, `InvitationMailer.java:19` | `replaceAll("/+$", "")` backtracks on long slash runs | Sonar issue still OPEN; replaced by a loop | true, low risk (input is configuration), fixed | pending |
| F-21 | Identity agent, real-stack run | The JDK HTTP client's h2c upgrade made Authentik answer the code exchange with 400; invitation and recovery flows end at `/` and left the user signed out | Found only by the real Authentik stack; token client pinned to HTTP/1.1, flow page routes `/` into the silent sign-in; Playwright 52/52 twice | true, fixed | pending |
| F-22 | Fleet agent | Existing `vehicle` rows would migrate to `active=false`; case-variants of one identifier in existing data would fail V5 on purpose | Read of `V5__vehicle_active_and_identifier_key.sql` | open decision, not a defect | pending (PO) |
| F-23 | SonarCloud PR #43 gate (new security rating 2, `java:S3330`, `BrowserSecurityConfiguration.java:65`) | The CSRF cookie `XSRF-TOKEN` was readable by scripts (no HttpOnly) by design | Quality gate status read through the Sonar API (coverage 87.7 %, duplication 0 %, only the security rating failed). The issue was not marked safe in Sonar: the cookie was removed instead (token kept in the server session, served by `GET /api/v1/csrf`, `BrowserSessionTest`, vitest 8, Playwright). Whether S3330 clears is confirmed only by the next Sonar run | true, fixed in code | pending |
| F-24 (see section 9) | Identity agent, Playwright under 3 workers | `invitations.spec.ts:85` failed once in 4 consecutive full runs on a `toHaveText` assertion; 3/3 alone. Artifacts were overwritten by the next run, so no cause was found | Agent report; not reproduced | **possible flake, open**, not hidden | pending |
| F-25 | Author, stacked merge into #50 | After #49's workflow lint reached #50's branch, zizmor reports `dangerous-triggers` for the `workflow_run` trigger in `delivery.yml` (high, 1 of 20 findings). A line-level suppression was refused by the harness as undermining oversight and was not applied | CI run on the #50 head; log read | **resolved by the PR #50 owner** in `5da91b8` (delivery jobs moved into `ci.yml` after the quality gate, no `workflow_run`); Workflow lint passes on the #50 head `8cf8d71`. My suppression was never applied | pending |

CI history checked: earlier failures on the stacked branches (OIDC callback unit test, Sonar gate, Playwright dependency install) were each fixed by later commits; the `WW-74-gate-failure-proof` failure is deliberate and proves the aggregate gate blocks. No pending review comments on #43, #49 or #50.

Checks on the merged head `81da0bb`: `./mvnw verify` 164 unit and 89 integration/Cucumber tests, 0 failures (Maven used a writable copy of the local repository because `~/.m2/com/nimbusds` is root-owned on the author's machine); `make docs-build` OK; frontend typecheck, build (to a scratch directory, because `app/frontend/dist` is root-owned there) and 8 tests OK; `make e2e` 52 passed. Not run: SonarCloud and Trivy on this head (they run in CI after the push), Xray import (no Xray key, G-01), a production-like HTTPS deployment, the Vite dev server sign-in path.

Flyway note: V5 (fleet) and V6 (identity) were written on parallel branches. A development database that already applied V6 before this merge fails validation on the pending V5; recreate it (`make reset`). No shared database existed.

**Resolved 2026-11-27 (PR #67): the PO confirmed H1 to H15, table T1, inactive migration of existing vehicles (F-22) and public OpenAPI routes; the rest is still open.** Needs a person (original list): PO and QA confirmation of the proposed contract changes (`vehicle-contract.md` H3, H6, H13, the fault-code table); whether new rows migrate as inactive (F-22); keep or drop ADR 0018 as an interim; provisioning and rotation of `WW_OIDC_CLIENT_SECRET` outside development; the database role split on the VM (G-22); whether the OpenAPI routes stay public; approval and merge of PRs #43, #49, #50; moving any story to Done.

## 8. WW-74 human review resolutions (2026-11-26, PR #49)

> ID note (2026-11-27): this section originally reused the IDs F-23 to F-29, which also exist in section 7 (PR #43). The findings of this section are renamed `W74-F-23` to `W74-F-29` so every ID is unique; their content, evidence and dispositions are unchanged. Plain `F-23` to `F-25` always refers to section 7.

Claude Code (Sonnet 5.5) implemented the author's review decisions on `WW-74-ci-hardening`. Independent review: `codex exec` read-only (`gpt-6-luna`, high) on `1889b2c..6a05da0`. Dispositions stay **pending** until a person decides. No merge, no approval; branch protection stays in WW-73.

| ID | Source | Finding | Resolution and evidence | Class | Human decision |
|---|---|---|---|---|---|
| W74-F-23 | Human review | `quality-gate.sh` ignored malformed or duplicated `name=result` arguments | Exit 2 for both; 7 new cases in `test-quality-gate.sh`; ShellCheck clean | true, fixed | pending |
| W74-F-24 | Human review | Gate job listed each `needs` result by hand (16 lines); a job added to `needs` could be left out | `toJSON(needs)` plus `jq`; CI log of run 45904591929 shows all 8 jobs checked. Complexity down (-14 lines), omission impossible | true, fixed | pending |
| W74-F-25 | Human review, QA Manual §3.4 | `ignore-unfixed: true` silently ignored unfixed HIGH/CRITICAL | Removed from both Trivy steps; acceptance only through `.trivyignore.yaml` (reason, owner, expiry), wired with `trivyignores`; summary column renamed. Run 45904591929: 0 findings in 6 targets, so nothing was hiding. The accept path itself is not exercised (no finding to accept) | true, fixed | pending |
| W74-F-26 | Codex, P1 | Docs said `.trivyignore.yaml` is honoured, but the action needs `trivyignores` | Wired in the next commit; confirmed against `trivy-action` v0.36.0 `action.yaml` | true, fixed | pending |
| W74-F-27 | Codex, P2 | `ci.md` called every job a required check, the ruleset requires only the aggregate | Wording fixed | true, fixed | pending |
| W74-F-28 | Human review | Sonar concurrency group is repository-wide | Measured: Sonar job of run 45901932049 waited 2 min 55 s behind another branch. Group now per PR branch when `SONAR_PR_ANALYSIS=true` (set), shared otherwise; next run started with no queue | true, fixed | pending |
| W74-F-29 | Human review | Backend tests run up to three times per PR | Not changed: jobs run in parallel, wall-clock cost is about 2 min, a fix changes how coverage reaches Sonar. Follow-up WW-99 | deferred | pending |

Also aligned: spec (criteria 1, 6, tasks), `ci.md`, and one phrase of `quality-manual.md` §3.4 ("unfixed ignored") that no longer described the scan. The manual's rule (fixed or formally accepted) is unchanged.

## 9. PR #43 closeout (2026-11-27)

Claude Code (Sonnet 5.5) implemented the closeout specification `specs/WW-PR43-closeout-spec.md` on branch `WW-25-i2-core-integration` from baseline `255f485`. The human reviewer exercised the application and reported it working; the exact tested commit and scenarios were not recorded (see [exploratory session](exploratory-session-i2.md)). Nothing here is approved: dispositions stay **pending** until a person decides. No merge, no approval, no story moved to Done.

| ID | Source | Finding | Evidence | Class | Disposition |
|---|---|---|---|---|---|
| F-15 | Earlier review | A client manager with no organization might get global scope | `VehicleApiIT.clientManagerWithoutOrganizationIsForbiddenNotUnscoped` (403, never global); earlier classification false positive | **false positive**, regression test confirmed present | no change |
| F-16 | Closeout spec | The consumer marked itself subscribed when the SUBACK completed even if the broker refused the filter (reason code 0x87); it then reported UP and consumed nothing | Reproduced against a real Mosquitto with a refusing policy (SUBACK `[135]`, health UP, no message delivered). Fixed: reason codes >= 0x80 are a refusal, health stays `connected, not subscribed`. `TelemetryMqttDeliveryIT` | **true, fixed** | pending |
| F-26 | Closeout spec, manual ACK | After a transient persistence failure the message stayed unacknowledged, but MQTT 5 redelivers only when the session resumes, so it waited until an unrelated disconnect (not redelivered within 90 s in the test) | Reproduced (timeout), then fixed by recycling the connection after a failed message; the redelivered message is applied once. At-least-once, no exactly-once claim. Not covered: offline client with broker persistence; a poison message loops (documented) | **true, fixed** | pending |
| F-24 follow-up | Identity agent (section 7) | Intermittent `invitations.spec.ts` assertion failure under 3 workers (the original artifacts were overwritten, so the failing assertion cannot be identified) | Bounded attempt, no sleeps or retries added: `make e2e REPEAT=3` locally with 3 workers, 3 runs of 52 tests, 0 failures, 0 flaky; the CI Playwright job (2 workers) passed on `5aea3be` and `c812670`, and all 6 earlier E2E runs on this branch since 2026-11-26 that completed passed (others were cancelled by newer pushes). No race was found by reading the spec either | **not reproduced**; residual risk: a rare race in the invitation flow under parallel load may remain. If it recurs, keep the Playwright trace (`retain-on-failure`) before re-running | pending |
| F-27 | Closeout spec, Flyway | No test proved clean boot, upgrade from the pre-alignment schema or the V5 collision failure | `FlywayUpgradeIT` (3 tests, real PostgreSQL 18): clean boot, V4 to V7 upgrade keeps rows and sets `active=false`, V5 collision fails explicitly with nothing changed | verified | pending |
| F-28 | Closeout spec, V1 | OpenAPI public by decision; internal helper routes `/api/v1/demo/*` and `/api/v1/csrf` were documented | `@Hidden` added; `OpenApiIT` checks anonymous documentation access, denied anonymous and wrong-role calls, no secret-like or e-mail strings, helper routes absent | true (minor), fixed | pending; PO awareness of the security-policy amendment (ADR 0016 addendum) |
| F-29 | Closeout spec, Xray | The Cucumber file held 4 scenarios without `@TEST_` tags, which the Xray workflow guard rejects (the whole import would fail) | Merged into the mapped tests (inactive and unallocated into WW-60; case and whitespace variants into WW-61) and a new Test WW-101 for missing and stale version, linked to WW-25. All 13 scenarios are tagged | true, fixed | pending (QA owner to confirm the mapping) |

IDs F-17 to F-23 and F-25 keep their section 7 dispositions; none was reimplemented. F-25 (delivery trigger) belongs to PR #50.

Independent review: `codex exec -s read-only` (`gpt-6-luna`, high) on `255f485..5aea3be`. Four findings, none a P1:

| Finding | Disposition |
|---|---|
| P2 persistent ingestion failure reconnects every second with no backoff | **fixed**: delay 2 s doubling to 30 s while failures continue, reset on success (`MqttTelemetryConsumer`); still no dead-letter handling, documented in the telemetry contract |
| P2 `xray-import.yml` accepts any well-formed `@TEST_<key>`, not only keys that exist in Xray | **deferred**: the workflow is secret-bearing and not part of this PR's diff; changing it is a separate reviewed change (WW-76). Mitigation now: all 8 keys (WW-60 to WW-66, WW-101) were checked as existing Test issues in Jira |
| P2 the workflow imports any `run_id` without checking branch, SHA or success | **deferred** to WW-76 for the same reason; mitigation: the run, branch, SHA and artifact are verified by hand before dispatch (below) |
| P3 `TelemetryMqttDeliveryIT` stops the broker while the cached context still holds a consumer | **accepted residual**: same pattern as the existing `TelemetryMqttIT`; the consumer only retries in a daemon thread and the JVM ends after the suite |


Xray import (2026-11-27): workflow run [46000836882](https://github.com/Amorim3000/work-wheels/actions/runs/46000836882) imported the `cucumber-reports` artifact of CI run [45999025621](https://github.com/Amorim3000/work-wheels/actions/runs/45999025621) (code commit `c8126709`, 13 scenarios, all mapped) and created Test Execution [WW-102](https://work-wheels-tqs.atlassian.net/browse/WW-102), linked to WW-25. The secrets worked, so their validity and permissions are now confirmed for import. Not independently verified: the per-test statuses inside Xray (the agent has no Xray API access); a person should open WW-102. The workflow was dispatched with `--ref WW-25-i2-core-integration` because the version on `main` is the older JUnit importer (it needs `project_key` and creates Tests for unmapped cases); the branch version is unchanged by this closeout.

## 10. WW-116 independent review (2026-12-06)

Claude Code (Sonnet 5.5) wrote WW-116 (open and assign maintenance tickets) on branch `WW-116-Open-and-assign-maintenance-tickets`. A second Claude Code review agent (`/code-review high`, a separate forked context that did not write the code) reviewed the 10 commits `931ef28..HEAD`. Each finding below was checked against the code by the author session before acting. Nothing here is approved: dispositions stay **pending** until a person decides. No merge, no approval, no Jira change, no Xray result.

| ID | Finding | Check and evidence | Class | Disposition |
|---|---|---|---|---|
| W116-F-01 | A blocking ticket could move a vehicle that started a trip after the snapshot was read (D2, WW-107 D-04), and the new optimistic-lock retry re-applied the unguarded move | Confirmed by reading `TicketService.applyBlock` and `FleetApi.markUnderMaintenance` (moves IN_USE too). Fixed with `FleetApi.markUnderMaintenanceUnlessInUse`: the state check and the move are one attempt in `SystemFleetApi`, and a conflict re-reads the state. `FleetApiIT` covers AVAILABLE and RESERVED (moved) and IN_USE, RETIRED, MAINTENANCE (untouched, version unchanged). The race itself is not reproduced by a test (timing); the guarantee is by construction | true, fixed | pending |
| W116-F-02 | Any technician of any organization can be assigned and listed | Not reproducible today: `InvitationService.authorize` invites a `TECHNICIAN` only into the operator organization, and no other path creates one. Spec US2.1 says "technician of the operator organization". No change. Defence in depth added afterwards: `MembershipService.findOperatorMembersByRole` (SQL joins the operator organization) now feeds both the picker and the assignment check, so a technician of a client organization is neither listed nor accepted. `TicketServiceTest` and `ProvisioningIT` cover it | valid hardening, fixed | accepted by the reviewer (Human review, Claude Code Opus 5.5 assisted, PR #84): fix before merge; fixed in the commits after the first push |
| W116-F-03 | A duplicate request returns the existing ticket and ignores a stricter priority or blocking flag, so a blocking request can leave a vehicle available | Confirmed from `TicketService.open`. This is decision D6 (duplicate returns 200 with the existing ticket) and acceptance criterion 4. Decision D8, chosen by the agent when the owner said "pick whatever you see most fit" (not a Product Owner decision): a stricter repeat raises the existing ticket (more urgent priority, or blocking where it was not; nothing is lowered; the deadline never moves later) and still creates no second ticket. `Ticket.escalate`, `TicketServiceTest`, `TicketTest`, `TicketApiIT`, a Cucumber scenario and an e2e test cover it | design question, D8 chosen by the agent and fixed | accepted by the reviewer (Human review, Claude Code Opus 5.5 assisted, PR #84): fix before merge; fixed in the commits after the first push; Product Owner confirmation of D8 pending |
| W116-F-04 | A lost race whose winner was resolved before the re-read gave a 500 | Confirmed: `UnresolvedTicketExistsException` had no handler. Now 409 `TICKET_CONFLICT`; `TicketExceptionHandlerTest` | true (minor), fixed | pending |
| W116-F-05 | A near-deadline fraction outside 0 to 1 only failed when the list was read, as a 500 on every request | Confirmed. `TicketService` now rejects it at construction (application start); `TicketServiceTest` with -0.1, 1.5, 25 and NaN | true (minor), fixed | pending |
| W116-F-06 | The UI decides "already has an open ticket" from the loaded list, not from the 200 or 201 status | Confirmed in `Tickets.tsx`. The open response now carries `outcome` (CREATED, EXISTING or ESCALATED) and the screen words its message from it, not from the list it loaded. `ticketFormat.test.ts`, `TicketApiIT` and the e2e tests cover it | true (minor), fixed | accepted by the reviewer (Human review, Claude Code Opus 5.5 assisted, PR #84): fix before merge; fixed in the commits after the first push |
| W116-F-07 | The vehicle picker lists retired vehicles, which the API refuses | Confirmed. Retired vehicles are filtered out of the options | true (minor), fixed | pending |
| W116-F-08 | `telemetry-contract.md` had no category keys and still said ticket opening is not implemented | Confirmed. Table has the key column; the note is updated. The key list was still copied by hand in `ticketFormat.ts`; after PR review (F-06) the options come from `GET /api/v1/tickets/categories` and `FaultCategoriesTest` ties the list to the catalogue | true (minor), fixed | pending |
| W116-F-09 | `FaultCategories.forCode(null)` threw a NullPointerException | Confirmed. `FaultCatalog.find(null)` is empty, so a missing code is UNKNOWN and blocks (fail-safe); `FaultCategoriesTest`. `isBlockingCategory` has no production caller yet and was left in | true (minor), fixed | pending |
| W116-F-10 | After the vehicle's optimistic-lock retries run out, `SystemFleetApi` rethrew the domain `VehicleVersionConflictException`, which nothing maps for `/api/v1/tickets`: the user got a 500 although the ticket was already saved (the service is deliberately not transactional) | Found by the human review of PR #84 (Claude Code Opus 5.5 assisted); confirmed by reading `SystemFleetApi.retrying` and `TicketExceptionHandler`. Fixed: the exhausted retry throws `fleet.api.VehicleBusyException` (a public type, so `maintenance` does not use `fleet.domain`), mapped to 409 `VEHICLE_BUSY`; a repeat of the request repairs the block. `SystemFleetApiTest`, `TicketServiceTest` and `TicketExceptionHandlerTest` cover it | true (minor), fixed | accepted by the reviewer: fix with a test, done |
| W116-F-11 | Second review of the corrected branch (Claude Code Opus 5.5 subagent, read-only): the picker's operator-only scope had no regression test | Confirmed: the in-memory memberships had no client-organization technician, so reverting the picker to `findByRole` failed nothing. Added `client.technician` to `InMemoryMemberships`; `TicketApiIT` checks the picker omits it and that assigning it gives 422 `NOT_A_TECHNICIAN` | true (minor), fixed | pending |
| W116-F-12 | Same review: if the escalation update lost the version race three times, `TicketService.existing` returned 200 `EXISTING` and the stricter (blocking) request was silently dropped, which is the F-03 outcome; a ticket resolved meanwhile was also answered with the stale ticket | Confirmed by reading the loop. Now a retryable 409 (`TICKET_VERSION_CONFLICT`, or `TICKET_CONFLICT` when the ticket was resolved meanwhile) and the vehicle is not blocked. Two `TicketServiceTest` tests | true (minor), fixed | pending |
| W116-F-13 | Same review: `HEAD /api/v1/tickets/categories` was denied for a fleet manager, unlike the other ticket routes | Confirmed (fails closed). HEAD rule added; `TicketApiIT` checks 200 and 403 | true (minor), fixed | pending |
| W116-F-14 | Same review, UI: no wording for `VEHICLE_BUSY` and `TICKET_CONFLICT`; the list was not refreshed after `VEHICLE_BUSY` although the ticket is saved; a failed category load left an empty select and sent no category; the list showed the assignee as a raw subject (a UUID in production); every row's picker had the same accessible name | Confirmed. Messages added, the list reloads on `VEHICLE_BUSY`, a category load failure shows an error and disables the button, the assignee is shown by name when known, and each row names its vehicle in the picker and button labels. `ticketFormat.test.ts` and two e2e tests | true (minor), fixed | pending |
| W116-F-15 | Same review: the Authentik name lookup asked once per technician on every request even when Authentik failed (up to 5 s to 15 s each), and took the first result without checking its uuid | Confirmed. Failures and unknown users are remembered for 60 s; the client only accepts the user whose uuid was asked for. `AuthentikPersonDirectoryTest`, `AuthentikClientTest` | true (minor), fixed | pending |
| W116-F-16 | Same review: evidence numbers, the F-08 row and the D8 wording were inconsistent between documents, and FR-009 did not list `telemetry.api` or the shared `iam.Identity` and `Problems` | Confirmed. Documents aligned (D8 is the agent's choice under a delegated instruction, Product Owner confirmation pending) | true (minor), fixed | pending |
| W116-F-17 | Third review (second read-only Opus 5.5 pass over the corrected branch): `applyBlock` still skipped the guarded move when the start-of-request snapshot said IN_USE, so a trip that ended meanwhile left an unresolved blocking ticket on a rentable vehicle | Confirmed by reading `TicketService.applyBlock`. The snapshot filter is gone; the guarded fleet move (which re-checks the real state and leaves IN_USE, MAINTENANCE and RETIRED alone) is always called for a blocking ticket. `TicketServiceTest` uses a fake whose first read is stale | true (important, rare), fixed | pending |
| W116-F-18 | Same pass: two identical assignments sent at once could answer 409 for the loser although the same assignment had taken effect (the 8-thread test accepted 200 or 409); the 409 did not carry the stored version the spec promises; the `Location` header pointed to a route that does not exist | Confirmed. The service re-reads after a lost version race and answers 200 when the same technician is now assigned (a different one is still 409); the test now requires 200 for all eight; `currentVersion` is returned; the header is removed | true (minor), fixed | pending |
| W116-F-19 | Same pass, UI: the list did not show the deadline (US3) or the category, so two tickets of one vehicle looked identical and shared accessible names; vehicle and technician load failures were silent; the retired-vehicle filter had no test; the name lookup still waited one timeout per technician when Authentik was down | Confirmed. Deadline column and category in the row, row names include the category, load failures are shown, `selectableVehicles` is unit tested, and the directory stops asking after the first failure of a call | true (minor), fixed | pending |
| W116-F-20 | Same pass, documents: `tasks.md` named a `TicketRlsIT` that does not exist and an old finding count; `plan.md` had an old follow-up note and swapped `isNearDeadline` arguments | Confirmed and corrected | true (minor), fixed | pending |

Also found by a person while exercising the app: the e-mail in the "Your account" panel ran into the next column (an existing layout fault in `.stats`, not new code); fixed with `overflow-wrap: anywhere`.

Human review of PR #84 (repository owner, Claude Code Opus 5.5 assisted) asked for F-02, F-03, F-06 and found F-10; those the findings of two read-only Opus 5.5 reviews of the corrected branch (F-11 to F-16 and F-17 to F-20) are fixed with tests. Results after all fixes: see `specs/WW-116-maintenance-tickets/evidence.md` (numbers are kept there so they are written once). No merge, no approval, no Jira change, no Xray result.
