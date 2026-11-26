# CI/CD and documentation deployment

## Continuous integration

`.github/workflows/ci.yml` runs for pull requests to `main` and `WW-*` (stacked PRs), pushes to `main`, and pushes to `WW-*` / `chore/**` branches. These are the job names exactly as GitHub shows them. Only `SonarQube quality gate` is a **required status check** of the [main ruleset](branch-ruleset.md); it aggregates the others (see below), so do not rename it without updating the ruleset.

| Job (name as shown) | What it runs | Needs Docker |
| --- | --- | --- |
| `Backend unit` | `mvn test`: Surefire, `*Test` classes only, preceded by a static guard that fails if any `*Test` class references Testcontainers (hiding the daemon was tried and does not work: Testcontainers falls back to `/var/run/docker.sock`) | no |
| `Backend integration` | `mvn clean verify`: Surefire plus Failsafe `*IT` classes (Testcontainers, Cucumber `AcceptanceIT`) and JaCoCo; uploads JUnit, Cucumber and JaCoCo artifacts | yes (`ubuntu-latest`) |
| `Frontend build` | `npm install` and `npm run build` (type-check and Vite) | no |
| `MkDocs strict` | `mkdocs build -f doc/mkdocs.yml --strict` | no |
| `Security scan` | **Q3** dependency scan, see below | no |
| `SonarQube quality gate` | **Q1/Q2** real analysis with blocking gate, see [Quality gate](quality-gate.md). Fails closed until the SonarQube secrets and variable exist | yes (it runs `verify`) |

Not required checks: `Image scan (Q6) <service>` ([image-scan.yml](#q6-image-scan-voluntary)), `Docs` (Pages deployment, see [GitHub Pages](#github-pages)), `E2E`, `Load test`, `Xray import` (all manual).

Every backend job writes a **test summary** to the GitHub job summary: JUnit totals, Cucumber scenario statuses and JaCoCo line/branch/instruction coverage. Skipped or pending tests raise a warning annotation so they cannot hide behind a green check, and a run with zero test reports fails.

Naming convention that keeps the split intact: `*Test` is a unit test (no containers, no Spring context needing a database); `*IT` is run by Failsafe in `verify`.

Every action in `.github/workflows/*.yml` is pinned to a commit SHA with a `# vX.Y.Z` comment, checkouts set `persist-credentials: false`, and workflow `permissions` default to `contents: read` (jobs widen only where needed, e.g. Pages deploy). Dependabot (`github-actions` ecosystem) keeps SHA pins updated and rewrites the version comment.

### Fail-closed gate and workflow lint (WW-74)

- `SonarQube quality gate` (the single job to require in the ruleset) runs `.github/scripts/quality-gate.sh`: every job listed in `needs` (read from `toJSON(needs)`, so a job added to `needs` is checked automatically) must be exactly `success`; `failure`, `cancelled`, `skipped`, an empty result or no results fail it, and so do malformed (`name=result` expected) or duplicated arguments (exit 2). The only tolerated skip is `sonar` on non-main pushes (it runs on the PR instead). The `sonar` job serializes per PR branch when `SONAR_PR_ANALYSIS=true` (measured queue behind another branch's analysis: 2 min 55 s in run 45901932049) and globally otherwise. `.github/scripts/test-quality-gate.sh` proves this and runs as the `Quality gate self-test` job.
- `Workflow lint (actionlint + zizmor)` fails on any finding (zizmor also rejects unpinned actions). Locally: `docker run --rm -v "$PWD:/repo" -w /repo rhysd/actionlint:1.7.12` and `GH_TOKEN=$(gh auth token) uvx --from zizmor==1.33.1 zizmor .github/workflows`. The actionlint image is pinned by digest in the job; Dependabot does not track it, bump by hand.

## Q3 dependency scanning and Q6 image scanning

**Q3 (mandatory)** is the `Security scan` job. Trivy fails the build on every HIGH or CRITICAL vulnerability, **including those without a fixed version** (no `ignore-unfixed`): the QA Manual (§3.4) requires a finding to be fixed or formally accepted, never silently ignored. A finding with no fix is accepted only by an entry in `.trivyignore.yaml` (`id`, `statement` with the reason and owner, `expired_at` so the acceptance is reviewed), added in a reviewed PR; the entry stays visible in the repository and expires. What it really covers:

| Ecosystem | How it is scanned | Honest limit |
| --- | --- | --- |
| Maven (`app/backend`) | CycloneDX SBOM of the resolved dependency tree (about 106 packages including Spring Boot managed and transitive ones), scanned with `trivy sbom` | Test-scope dependencies excluded |
| npm (`app/frontend`) | **No lockfile is committed**, so Trivy would silently scan nothing. The job runs `npm install --package-lock-only` and scans the generated lockfile (runtime `react` and `react-dom`) | Reflects what `npm install` resolves on that day, not a reviewed lock. **Decision:** dev dependencies are excluded (Trivy default) because only the built `dist` ships. At the time of writing `vite` 7.3.1 has three HIGH dev-server advisories (fixed in 7.3.2+); they are dev-machine risks, tracked by the Dependabot rollup PR #42 (vite 8.3.8) |
| npm (`app/e2e`) | **Not scanned.** It has devDependencies only (Playwright) and is run manually | Gap by decision |
| pip (`app/simulator`, `doc`) | `requirements.txt` direct pins | Transitive Python dependencies are not resolved |
| Dockerfile base images | not part of Q3 | see Q6 |

`.github/scripts/trivy-summary.py` prints a per-target table (packages scanned, findings) and fails if an expected manifest (`app/backend` SBOM, `app/frontend/package-lock.json`, both `requirements.txt` files) produced no target, so a scan that found no manifests is not a green. A failed vulnerability DB download makes the Trivy step fail (fail closed). Past CI runs (for example 44626359938) downloaded the DB from `mirror.gcr.io/aquasec/trivy-db:2` without errors, and show the old job saw only 3 language files (pom and two pip files, no npm). Local proof: `docs/reports/2026-11-19/ww-58/trivy-negative-control.log` shows the same command failing on a known-vulnerable SBOM.

Known cost, not changed here (tracked in Jira): the backend unit tests run three times per PR (`Backend unit`, `Backend integration`, `SonarQube analysis`) and the integration tests twice; in run 45901932049 the jobs ran in parallel, so the wall-clock cost is the Sonar tail (about 2 min), not the sum.

Recommended follow-up (not done here): commit `package-lock.json` files and switch the frontend to `npm ci`; this also makes builds reproducible.

### Delivery jobs (WW-77)

On a push to `main`, `delivery-build` → `delivery-scan` → `delivery-staging` run inside this workflow after `SonarQube quality gate` (`needs`), so the image SHA is the one the gate validated; there is no `workflow_run` workflow. Image scans there use the same policy as Q3. Details: [delivery and rollback](delivery-rollback.md).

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
