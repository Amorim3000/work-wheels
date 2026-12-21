# WW-131 ordered implementation checklist

Work in one session and one PR. Keep this checklist honest. Check a box only when there is a reproducible result. Record the command, SHA, observed outcome and limitations in a short handoff. Do not spend the deployment window rewriting historical reports.

## A · Reconcile scope

- [x] T01 Fetch origin, locate the existing branch and worktree, preserve all local changes, read the live issue and core documents. Set `SPECIFY_FEATURE_DIRECTORY=specs/WW-131-final-delivery` only in this worktree. *(Note: Jira issue text unavailable — no Jira MCP/CLI in session; recorded explicitly.)*
- [x] T02 Compare origin/main, open PR paths and ownership. Record a minimum edit list. Reuse an existing WW-131 PR if found. Keep shared files read-only except the permitted delivery hunk and isolated, conflict-free links.
- [x] T03 Establish the failing baseline from both Actions runs, inspect job conditions and reproduce the skip without remote writes. Identify external blockers separately from code defects.

## B · P0 delivery and safe boot

- [x] T04 Add the AC01–03 regression cases, then make the smallest caller fix. Verify a legitimate E2E skip and all negative cases. No forced success, disabled required checks or second build.
- [x] T05 Verify passport, attempt, three GHCR names, immutable digests, SBOM, Trivy and manifest. Check job summaries and disabled paths. Confirm no privileged job on untrusted events. *(Verified green in Image scan run `50714838439`.)*
- [x] T06 Prepare restricted runner routing and the VM readiness check. Include disabled staging/demo paths, label linting, host prerequisites, teardown and first-install configuration. AC04–05. *(Fixed two-runner `.meta.json` isolation, unreadable peer fail-closed, placeholder Stripe key & demo stub refusal.)*
- [x] T07 Cover safe backup, detection of existing DB state, locking, latest valid release selection, smoke failure and rollback. Use a disposable harness. AC06. *(Fixed atomic writes, rollback `deployed.json` consistency, safe isolated `work-wheels-restore-verify` recovery procedure.)*
- [x] T08 Validate Compose with synthetic variables and placeholders. Check private services, Authentik, MQTT, Stripe test mode, synthetic seed and deployment of the monitoring overlay. No remote writes. AC07. *(Forwarded `STRIPE_SECRET_KEY`, `STRIPE_BASE_URL`, `WW_BILLING_STUB` in `compose.deploy.yml` and asserted in `compose-render.sh`.)*
- [x] T09 Prepare non-destructive smoke and an opt-in remote Playwright journey with origin and candidate checks. Separate real results from missing stories. AC08. *(Completed full booking→trip→deposit→return→cross-tenant→WW-89 `/api/v1/me/*` journey, absolute JUnit path, origin allowlist.)*
- [x] T10 Reuse the load assets and write the SLO execution/collection entry point. Test valid summaries, no traffic, wrong dataset, absent endpoint, business refusal only, errors and exact threshold boundaries. Run feasible checks on an isolated local stack. AC09. *(Blocked all 5 review false positives, added `k6-slo1-booking.js`, `k6-adapter.py`, `prepare-load-fixture.py`, `--mode qualify`.)*

## C · P1 qualification and evidence

- [x] T11 Wire and test metrics, dashboard JSON, alert evaluation, notification prerequisites and recovery. Confirm WW-84 boundaries first. AC10. *(Added boundary-equality, brief-spike and empty-series `promtool` tests.)*
- [x] T12 Reconcile the demo promotion and qualification inputs. Add negative controls for mixed digests, stale candidate, missing mandatory evidence and concurrent runs. Preserve approvals. AC11. *(Strict `evidence`+`executed_at`, `final` vs `baseline`, two-phase `--verify-only`/`--record`, `handoff.sha256`, freshness check.)*
- [x] T13 Generate a sanitised evidence index and sample using labelled fixtures. Link the actual CI, Sonar, Xray import and prior test evidence separately from current results. Add commands to archive the final run. AC12. *(Mandatory PASS requires SHA & link; Q6 run `50714838439` and AI5 defect log added.)*
- [x] T14 Verify the bundled label catalogue and helper. Do not apply remotely. Add final bookmarks outside the QA Manual hunk when safe, otherwise provide a ready-to-copy snippet. Prepare operator instructions and the defence demo. AC13–14. *(Resolved `#176 × #182` `README.md` conflict; full `H01–H06` + troubleshooting runbook.)*

## D · Before handing the single PR to a person

- [x] T15 Run `git diff --check`, `bash app/deploy/test/run.sh`, `bash .github/scripts/test-quality-gate.sh`, `python3 .github/scripts/test_passport_verifier_contract.py`, `python3 -m unittest discover -s .github/labels` and all added tests. Follow project versions and prerequisites.
- [x] T16 Run actionlint, zizmor, ShellCheck for changed shell scripts, Compose config with disposable files, promtool rules/config/tests and Grafana provisioning checks. Run `make verify` as the combined project check. Follow the repository's risk rules for `make e2e`. Avoid repeated heavy runs on an unchanged SHA.
- [ ] T17 Fetch the current main and review the complete diff against the common base. Preserve others' work. Push this branch only. Use the PR template and one PR targeting main. Check the latest CI, fix owned regressions in the same PR and preserve unrelated failures. No auto-merge.
- [ ] T18 Hand off the PR URL, SHA, tests, deviations, real evidence, owner decisions, human review status and exact remaining steps. State which outcomes depend on a trusted main push, VM, DNS, access or integrated features.

## E · Operator checklist after review and access, outside the agent run

- [ ] H01 Human review and merge. Confirm the trusted main run produced the passport, three scanned images, SBOMs and manifest. Confirm explicit staging status when disabled.
- [ ] H02 Verify the public-repository trust boundary, VM capacity, approved topology, isolated identities, environment reviewers, domain, TLS, firewall, private settings and outbound runner connectivity. Register the runner only after isolation is established.
- [ ] H03 Provision environment-specific files, secrets, registry access, synthetic data and notification destination. Run read-only preflight. Enable staging only when ready.
- [ ] H04 Use the next trusted main push or the documented compliant rerun of an existing trusted push with consistent attempt evidence. Do not use a PR dispatch to simulate production. Confirm deployed digests and public smoke.
- [ ] H05 Run the remote candidate journey, eight SLO checks and isolated observability/recovery drills in separate windows. Preserve run evidence, reasons for gaps and the last qualified state.
- [ ] H06 Qualify only on valid evidence. Obtain human promotion approval, deploy identical digests to demo and retest. Check the lecturer can reach the public application. Give the QA and Product owners links to the final run and outstanding limitations.
