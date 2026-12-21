# WW-131 implementation plan

**One vertical change** from the existing delivery caller to reproducible release evidence. English in Git. Preserve existing build and release contracts. Keep unrelated work out of the diff.

## 1. Diagnose on GitHub-hosted CI

Compare the two runs in [the spec](spec.md) with the workflow at their SHAs. Inspect event, ref, caller, aggregate result, risk output, dependencies, attempt and artifact ID. Reproduce the conditional with a harmless job graph or a disposable workflow test, with no secrets, publishing or VM. A local expression evaluator can check combinations, but cannot prove actual GitHub scheduler behaviour.

Investigate the [implicit success check](https://docs.github.com/en/actions/reference/workflows-and-actions/expressions#status-check-functions). If confirmed, keep `needs: quality-gate`, explicitly handle cancellation and require trusted event, repository, main ref and successful gate. Preserve the requirement that a missing or invalid passport fails verification before any publication. Do not use blanket `always()` to enable deployment. If the hosted cause cannot be proved on a PR, label the fix provisional and give a post-merge check. No change to E2E applicability.

Reuse `.github/workflows/delivery.yml` and `app/deploy/verify-passport.sh`. Keep verification, image build, scans and manifest on hosted jobs. Select the artifact for the exact run and attempt, handle retries without stale evidence, and compare the manifest's source SHA, repository, migrations, digests and evidence with the actual candidate. Preserve the failure of every mandatory check. Use minimal job permissions and pinned actions. Reuse the existing scan/SBOM jobs and check the last scheduled image-scan failure before claiming Q6.

## 2. Prepare the runner and VM, disabled by default

Implement a read-only readiness check that can run with synthetic inputs locally and a clearly separated operator checklist in `doc/content/development/delivery-rollback.md`. Provide copyable commands, expected observations and remediation for each step. No live host, runner token or actual environment file in Git.

| Workload | Location | Selector or control |
| --- | --- | --- |
| PR validation, untrusted inputs, release verification, build, scan and manifest | GitHub-hosted | No runner access or deployment credentials |
| Trusted deployment of a main release | Restricted DETI VM runner | `[self-hosted, linux, deti-vm, staging]` with environment `staging` |
| Promotion from a verified main release | Restricted DETI VM runner | `[self-hosted, linux, deti-vm, demo]` with protected environment `demo` |
| Load, probes and external checks | Separate authorised client | No benchmark on the target VM and no implicit production target |

- TP07's `deti-vm` is the chosen host label. Retain the existing environment labels, update `.github/actionlint.yaml` and verify all requested labels on each eligible runner. Prefer distinct identities and work directories. Reconcile checkout, manifest and qualification access across users. A demo identity may read the necessary stage evidence, never stage secrets. Avoid an all-purpose runner.
- Document runner registration and service management using the current GitHub-generated instructions, outbound HTTPS, system prerequisites, CPU, disk, Docker/Compose features, pinned tooling, clock sync, TLS, firewall and runner removal. No inbound SSH from Actions. Explain why Docker access is privileged. No tokens on the command line in examples or in logs.
- Before enabling, verify that untrusted workflow revisions cannot schedule any job on that host, even if they request the labels directly. Use an enforced allowlist of protected workflow refs where available or equivalent isolated trusted delivery infrastructure. Never assume a feature is available on the current personal repository. If enforcement is unavailable, leave the runner disabled, document the safe alternative and mark activation blocked. No automatic changes to repo visibility or permissions.
- Keep `STAGING_ENABLED` false/unset initially. Guard the demo runner before scheduling as well. A disabled state must produce an explicit hosted summary, not a queued job or a successful deployment claim. Add a hosted precheck for required public configuration before dispatch. Support the first deployment when demo is unavailable without silently disabling cross-environment checks for two configured environments.
- Use `app/deploy.env.example` with names and placeholders only. Cover `STAGING_URL`, `DEMO_URL`, opt-in flags, host-only files, protected environments, package access, Authentik, synthetic accounts, test-mode Stripe or the existing controlled HTTP stand-in, broker identities, monitoring and alert recipient. Require HTTPS origins with no credentials. Check rendered names and paths without emitting resolved secrets.
- Keep independent Compose projects `work-wheels-stage` and `work-wheels-demo`, state roots, data volumes, networks, database and broker credentials, ports and ingress. Public traffic goes through the HTTPS reverse proxy. Keep management endpoints, broker, DB and Grafana protected. Reconcile ADR 0015 with current topology before exposing either stack. No database consolidation or destructive seed reset.

## 3. Exercise the release path without a VM

Reuse `app/deploy/{preflight,deploy,smoke,validate-manifest,qualify,broker-auth,render-alertmanager}.sh`, `app/deploy/test/run.sh` and the deployment/monitoring Compose overlays. Add fixture-driven tests before fixes. Use a private temporary directory, fake Docker, fake HTTP and disposable test data. Never default an offline command to the live host or a shared database.

Audit these specific seams:

- `deploy.sh` calls Compose to inspect the DB before loading image variables from the manifest. Required image interpolation can fail and resemble a first deployment. Ensure actual inspection errors block mutation. Test a real first install separately from an existing database, a failed dump and a stopped database with persistent data.
- Explicitly include the monitoring overlay when enabled. Ensure private scrape connectivity, alert configuration, OIDC callback URLs, proxy routes, frontend health, database readiness, broker ACLs and image digests match the rendered release. Existing smoke probes include OpenAPI. Reconcile this with the configured exposure, and reject misleading login redirects or HTML fallbacks.
- A release manifest identifies exactly the trusted backend/frontend/simulator image set. Validate before use and avoid interpreting manifest content as shell code. Preserve the last qualified state on failure, refuse concurrent and obsolete releases, isolate registry credentials and clean up on all exit paths.
- `promote.yml` and `qualify.sh` must agree. Review the current demo invocation that supplies smoke alone while the qualifier requires security and E2E. Carry verified stage evidence bound to the exact manifest plus fresh demo smoke. Do not fabricate PASS or remove mandatory checks. Verify that stage qualification is still current and references the deployed release.
- The current service update is in place. Do not promise zero downtime. Keep a recoverable prior release and verified DB backup. If the schema is newer or unknown, refuse an automated downgrade. Document human restore to a fresh DB and validate that procedure on disposable data only.

## 4. Prepare real qualification

Use the existing synthetic seed, Authentik personas, battery and fault cases, browser journeys and load scripts. Distinguish the three organisations (one operator and two clients) from three eligible booking tenants. Verify the token-to-client and hub mapping before generating load. Resolve the three-token assumption with a valid synthetic fixture or record an explicit blocker. Never reuse one token under multiple identities to satisfy coverage.

Provide a non-destructive remote smoke command and an explicit staging-only synthetic browser journey. The isolated Playwright build in `e2e.yml` remains PR evidence. The deployed journey must target the authorised HTTPS origin, check release identity and use real APIs and test-mode billing. Reuse accessible selectors. No direct SQL cleanup, broad data deletion, mocked business responses or real payments. Protect traces and credentials. If WW-89 or WW-118 is absent, mark dependent assertions NOT_RUN and preserve the rest.

Use the [SLO matrix](acceptance.md) for executable measurements. Reuse `app/load/`, `app/monitoring/`, the WW-117 Prometheus adapter and the existing dashboard. Keep WW-84/WW-104 ownership intact. Prefer a deployment-side orchestration command over a second load engine. Validate the workload and summaries with local fixtures. Never send bearer credentials to an arbitrary dispatch URL. Restrict live inputs to approved origins. Keep live execution disabled until human activation.

## 5. Evidence and handoff

Create `docs/evidence/final/README.md` with a small machine-generated index or equivalent report for QA. Keep generated execution artifacts outside Git. Suggested groups are CI, delivery, security, Sonar, testing, performance, observability and recovery. Each row gives the practice, objective, actual observation, status, reason, revision, run/attempt, timestamp, environment and sanitised link. Provide the exact command to generate it again for the final main SHA. Expired artifacts need an archival route for the report owner.

Distinguish PASS, FAIL, NOT_RUN and justified N/A. A missing mandatory artifact is a failure of evidence validation, never N/A. Preserve summary and original exit status on failed tests. Never include raw secrets, account data, private logs, traces with tokens or host configuration. Public links must be safe and verified. Do not convert an Xray import into a PO acceptance claim.

Include a 3-minute demonstration outline and one operator checklist in execution order. Show automatic release, smoke, Grafana, one SLO, an isolated staging broker outage and recovery, then promotion by identical digest. If VM access is still absent, show the offline tests and real hosted CI separately. Link [handoff requirements](../../qa/handoff-contract.md) in the single PR. No second PR for live proof.
