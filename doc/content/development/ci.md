# CI/CD and documentation deployment

## Continuous integration

`.github/workflows/ci.yml` runs for pull requests to `main` and `WW-*` (stacked PRs), and pushes to `main`. Branch pushes do not trigger it: the pull-request run of the same commit already runs every job (a branch push repeated the full backend lifecycle, unit and integration tests, without Sonar or E2E, and its Passport was `NOT_RUN` evidence), so a branch has CI once it has a pull request. These are the job names exactly as GitHub shows them. Only `SonarQube quality gate` is a **required status check** of the [main ruleset](branch-ruleset.md); it aggregates the others (see below), so do not rename it without updating the ruleset.

| Job (name as shown) | What it runs | Needs Docker |
| --- | --- | --- |
| `Backend (unit, integration, Sonar)` | **One** `mvn clean verify` per run: Surefire `*Test` (preceded by the static Docker-free guard), Failsafe `*IT` incl. Cucumber `AcceptanceIT`, JaCoCo; then the Sonar scanner goal on the same workspace (`sonar-scan.sh`, no second build). Stages `backend-evidence` (unit/it JUnit, `cucumber.json`, `jacoco.xml`, `meta.json` with the checked-out SHA) plus the existing `backend-junit-reports`, `cucumber-reports` (consumed by Xray import) and `jacoco-report` artifacts | yes |
| `Frontend build` | `npm ci`, Vitest, `tsc` and Vite build | no |
| `Simulator tests` | `python -m unittest` in `app/simulator` (an empty suite exits 5, so it is not green) | no |
| `E2E risk selection` / `E2E` | docs-only PR: explicit N/A with reason; anything else, or an uncomputable diff: the reusable `e2e.yml` runs and must succeed. Non-PR events: E2E is the weekly/manual run of `e2e.yml` and WW-77 release qualification | yes (when selected) |
| `MkDocs strict` | `mkdocs build -f doc/mkdocs.yml --strict` | no |
| `Security scan` | **Q3** dependency scan on the committed npm lockfile, pip manifests and the resolved Maven SBOM, see below | no |
| `Workflow lint`, `Quality gate self-test` | actionlint + zizmor; gate, Passport, E2E-risk and Xray-preflight positive/negative controls | no |
| `SonarQube quality gate` | the only required check: writes the **Quality Passport**, then requires every job above to be `success` (see below) | no |

Not required checks: `Image scan (Q6) <service>` ([image-scan.yml](#q6-image-scan-voluntary)), `Docs` (Pages deployment, see [GitHub Pages](#github-pages)), `Load test` and `Xray import` (manual); `E2E` also runs weekly.

The backend job writes a **test summary** (unit and integration counts separately) to the GitHub job summary: JUnit totals, Cucumber scenario statuses and JaCoCo line/branch/instruction coverage. Skipped or pending tests raise a warning annotation so they cannot hide behind a green check, and a run with zero test reports fails.

Naming convention that keeps the split intact: `*Test` is a unit test (no containers, no Spring context needing a database); `*IT` is run by Failsafe in `verify`.

Every action in `.github/workflows/*.yml` is pinned to a commit SHA with a `# vX.Y.Z` comment, checkouts set `persist-credentials: false`, and workflow `permissions` default to `contents: read` (jobs widen only where needed, e.g. Pages deploy). Dependabot (`github-actions` ecosystem) keeps SHA pins updated and rewrites the version comment.

### Fail-closed gate and workflow lint (WW-74)

- `SonarQube quality gate` (the single job to require in the ruleset) runs `.github/scripts/quality-gate.sh`: every job listed in `needs` (read from `toJSON(needs)`, so a job added to `needs` is checked automatically) must be exactly `success`; `failure`, `cancelled`, `skipped`, an empty result or no results fail it, and so do malformed (`name=result` expected) or duplicated arguments (exit 2). The only tolerated skip is `sonar` on non-main pushes (it runs on the PR instead). The `sonar` job serializes per PR branch when `SONAR_PR_ANALYSIS=true` (measured queue behind another branch's analysis: 2 min 55 s in run 45901932049) and globally otherwise. `.github/scripts/test-quality-gate.sh` proves this and runs as the `Quality gate self-test` job.
- `Workflow lint (actionlint + zizmor)` fails on any finding (zizmor also rejects unpinned actions). Locally: `docker run --rm -v "$PWD:/repo" -w /repo rhysd/actionlint:1.7.12` and `GH_TOKEN=$(gh auth token) uvx --from zizmor==1.33.1 zizmor .github/workflows`. The actionlint image is pinned by digest in the job; Dependabot does not track it, bump by hand.

## Quality Passport and gate (WW-104, contracts C2/C3)

The `SonarQube quality gate` job (stable name, always runs, required by the ruleset) first runs `.github/scripts/quality-passport.py` and uploads `quality-passport.json` (retention 14 days, upload failure fails the job), then `quality-gate.sh` re-checks every `needs` result. The Passport (`schema_version: 1`, example: `.github/scripts/fixtures/quality-passport.example.json`) records `source_sha` (the exact checked-out revision; for a pull request the merge commit, with `pr_head_sha` separate), `run_id`, `run_attempt` and one entry per check: `required_for`, `applicable`, `status` (`PASS|FAIL|N/A|NOT_RUN|MISSING`), `reason`, `evidence` (counts). `eligibility.merge` is the deterministic verdict only: it is not human approval and not story acceptance; `eligibility.release` stays `false` until WW-77 qualification.

What blocks (all covered by `.github/scripts/test_quality_passport.py`, run in `Quality gate self-test`): a job removed from `needs`; a job `failure`, `cancelled`, `skipped` or empty; zero, skipped or corrupt JUnit; missing `jacoco.xml`/JUnit; empty, unknown, partly failed Cucumber; evidence built from another SHA (or no `meta.json`); a failed or skipped scanner on a PR or main; E2E not applicable without a reason; reports of a failed backend job. Explicit exceptions: Sonar `NOT_RUN` on a branch push without a PR (analysed on the PR run; not merge eligible) and E2E `N/A` with the risk-selection reason. Xray is `NOT_RUN` in this Passport by design (separate record, see [Jira and Xray](jira-xray.md)).

Producer/consumer contract: `.github/scripts/test_passport_verifier_contract.py` (also in `Quality gate self-test`) generates a Passport for a green push to `main` and judges it with the real `app/deploy/verify-passport.sh` that `delivery.yml` runs before building: a green one is accepted; a failed, omitted or scanner-failed check, a pull-request Passport and another commit's Passport are rejected. It needs `jq` (present on runners; it skips locally without it and fails under `CI`).

Artifacts and re-runs: "Re-run failed jobs" keeps the artifacts of the earlier attempt, so a run can hold two artifacts with the same name, and a download by name may return the old one. Inside a run, consumers therefore download by the id the producing job outputs (`backend-evidence` for the gate, `quality-passport` and `release-manifest` in delivery); across runs (Xray import, promotion), `.github/scripts/latest-artifact-id.sh` picks the newest unexpired artifact of that name (controls in `test-latest-artifact-id.sh`).

Preflight before an Xray import (latest run attempt only, since the import reads that attempt's artifact; `.github/scripts/xray-preflight.py`, controls in `test_xray_preflight.py`): the source run must be a successful `push` to `main` of this repository at the stated attempt; every scenario needs exactly one `@TEST_<key>` and an `@REQ_<key>`; empty reports are rejected; scenarios sharing a Test aggregate and any failure fails the Test. It never calls the network.

## Pipeline efficiency (WW-104)

| Measure (same revision, `main` 97c5001) | Before | After |
| --- | --- | --- |
| Backend unit-test executions per PR run | 3 (`Backend unit`, `Backend integration`, `SonarQube analysis`) | 1 |
| Backend integration executions per PR run | 2 | 1 |
| Sonar scanner invocations | 1 (plus a full `clean verify`) | 1, scanner goal only |
| Tests executed | 171 unit + 110 integration (13 Cucumber scenarios) | identical: 171 + 110, 13 |
| Local `mvn clean verify` (this machine) | 1 m 24 s | same single run |

The CI wall-clock and runner-minute comparison is taken from the real runs of this PR against run 46058983463 (`main`, 2026-11-27): see the PR description. No test, gate condition or exclusion was removed to obtain these numbers.

## Status of external and human-owned items

| Item | State |
| --- | --- |
| Live ruleset 28248542 | Read back 2026-11-27: required checks **empty**, strict off, last-push approval off. `.github/rulesets/main.json` is the desired state; applying needs a repository admin (`apply-main-ruleset.sh --apply`). **Pending, not applied** |
| Sonar gate policy readback, paired failing/passing PR | Needs Sonar project access: **NOT_RUN** here |
| Xray readback of WW-102 / WW-100, import of an exact-main report | Needs Xray credentials and QA approval: **NOT_RUN**; no Jira writes were made |
| PIT/jqwik pilot, axe pilot | Need the invariant/journey approved by Nuno first (spec: oracle approved before implementation): **not started** |
| AI Review / Failure Triage workflow (AI7) | Needs an approved service and budget: **NOT_RUN**. Local independent review is separate evidence |
| Remote deployed-candidate E2E interface | Depends on WW-103 `make` targets and the WW-77 release flow: handed off, not built |
| Frontend LCOV | Needs a coverage dependency in `package.json` (section-owned, lockfile regeneration with WW-103): not added |

## Q3 dependency scanning and Q6 image scanning

**Q3 (mandatory)** is the `Security scan` job. Trivy fails the build on every HIGH or CRITICAL vulnerability, **including those without a fixed version** (no `ignore-unfixed`): the QA Manual (§3.4) requires a finding to be fixed or formally accepted, never silently ignored. A finding with no fix is accepted only by an entry in `.trivyignore.yaml` (`id`, `statement` with the reason and owner, `expired_at` so the acceptance is reviewed), added in a reviewed PR; the entry stays visible in the repository and expires. What it really covers:

| Ecosystem | How it is scanned | Honest limit |
| --- | --- | --- |
| Maven (`app/backend`) | CycloneDX SBOM of the resolved dependency tree (about 106 packages including Spring Boot managed and transitive ones), scanned with `trivy sbom` | Test-scope dependencies excluded |
| npm (`app/frontend`) | the committed `package-lock.json` | Scans the reviewed lock. **Decision:** dev dependencies are excluded (Trivy default) because only the built `dist` ships. At the time of writing `vite` 7.3.1 has three HIGH dev-server advisories (fixed in 7.3.2+); they are dev-machine risks, tracked by the Dependabot rollup PR #42 (vite 8.3.8) |
| npm (`app/e2e`) | **Not scanned.** It has devDependencies only (Playwright) and is run manually | Gap by decision |
| pip (`app/simulator`, `doc`) | `requirements.txt` direct pins | Transitive Python dependencies are not resolved |
| Dockerfile base images | not part of Q3 | see Q6 |

`.github/scripts/trivy-summary.py` prints a per-target table (packages scanned, findings) and fails if an expected manifest (`app/backend` SBOM, `app/frontend/package-lock.json`, both `requirements.txt` files) produced no target, so a scan that found no manifests is not a green. A failed vulnerability DB download makes the Trivy step fail (fail closed). Past CI runs (for example 44626359938) downloaded the DB from `mirror.gcr.io/aquasec/trivy-db:2` without errors, and show the old job saw only 3 language files (pom and two pip files, no npm). Local proof: `docs/reports/2026-11-19/ww-58/trivy-negative-control.log` shows the same command failing on a known-vulnerable SBOM.

Cost: resolved by WW-104, see [Pipeline efficiency](#pipeline-efficiency-ww-104).

The frontend lockfile is committed and `npm ci` is used; the scan no longer regenerates it.

### Q6 image scan (voluntary)

`.github/workflows/image-scan.yml` builds the backend, frontend and simulator images and scans them with Trivy (weekly, manual, and on Dockerfile changes). Q6 is a voluntary practice, so this is **not** a required check and is **not** evidence for Q3. A local probe on 2026-11-19 found real HIGH/CRITICAL OS-package findings in the simulator (1) and frontend (58) images; the workflow will be red until base images are updated. The backend image was not built locally.

## SonarQube

See [Quality gate](quality-gate.md). Summary: the workflow runs a real analysis and waits for the gate, and **fails closed** when `SONAR_TOKEN`, `SONAR_HOST_URL` (secrets) or `SONAR_PROJECT_KEY` (variable) are missing. As of 2026-11-19 none exist, so this check is red by design and Q1/Q2 are **not** met in CI.

## Architecture and documentation provenance

- The source [WW-21 architecture](https://work-wheels-tqs.atlassian.net/browse/WW-21) is now in `main`, merged via [PR #22](https://github.com/Amorim3000/work-wheels/pull/22).
- The documentation migration preserves the diagram and the seven Accepted ADRs. [ADR register](../architecture/decisions/index.md).
- `doc/content/` is the MkDocs source. `docs/` is reserved for TQS PDF deliverables and evidence reports.
- Run strict docs locally:

```bash
python -m pip install -r doc/requirements.txt
mkdocs build -f doc/mkdocs.yml --strict
```

## GitHub Pages

`.github/workflows/docs-deploy.yml` has two jobs: `Build MkDocs site` (strict build, uploads the Pages artifact) and `Publish to GitHub Pages`.

**Diagnosis (run [44059863899](https://github.com/Amorim3000/work-wheels/actions/runs/44059863899), push of PR #23 to `main`, 2026-11-17):** the strict build and every step up to the Pages step succeeded, then `actions/configure-pages@v5` failed with `Get Pages site failed. Please verify that the repository has Pages enabled and configured to build using GitHub Actions ... Error: Not Found`. Cause: **GitHub Pages is not enabled** for the repository (`GET /repos/Amorim3000/work-wheels/pages` returns 404, `has_pages: false`). It is not a MkDocs problem. The workflow itself is correct; nothing was deployed and no site URL exists.

Whether the repository can use Pages at all is unknown: the repository is private and owned by a user account (`Amorim3000`); GitHub Pages for private repositories needs a paid plan (Pro, Team or Enterprise), and the plan is not readable without admin rights. A repository **admin** must:

1. Check the owner's plan allows Pages for private repositories (or make the repository public, which is a decision for the team and course staff).
2. **Settings, Pages, Build and deployment, Source: GitHub Actions.**
3. Re-run the `Docs` workflow (`gh run rerun 44059863899 --job 133958631471`, or push a change under `doc/`) and confirm the `Publish to GitHub Pages` job prints a URL; open it.

Until then the `Docs` workflow is red on every docs push to `main` and its job summary says *Documentation NOT deployed*. This is intentional: it is not hidden. WW-52 / Pages owner handoff: the repository owner `Amorim3000` (admin). Unresolved: admin permission (the account used for this work has push, not admin).

## Project owner configuration still required

1. Pages (above).
2. Apply the main ruleset, see [Branch ruleset](branch-ruleset.md). Needs admin.
3. Provision SonarQube and the three settings, see [Quality gate](quality-gate.md). Then prove one passing and one failing **GitHub-hosted** run.
4. Supply Xray Cloud client credentials (`XRAY_CLIENT_ID`, `XRAY_CLIENT_SECRET`; none exist today) and verify the Xray import creates a real Test Execution. `Xray import` fails visibly with an explicit error while they are missing; it is a manual workflow and has not been run. See [Jira/Xray guide](jira-xray.md).
5. Provision a test VM and implement deployment and rollback (sprint I3). A Docker Compose file is not a CD pipeline; **nothing is deployed by CI**.

**No merge or deployment is automated: another human approves every change to `main`.**
