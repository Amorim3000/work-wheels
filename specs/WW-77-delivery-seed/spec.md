# Feature Specification: WW-77 — Continuous Delivery & Observability

**Feature branch:** `WW-77-delivery-seed` (reuse [PR #50](https://github.com/Amorim3000/work-wheels/pull/50))  
**Created:** 2026-11-27 | **Status:** Draft for approval, proposed replacement of existing WW-77 spec | **Reviewer:** Nuno Costa  
**Input:** [WW-77](https://work-wheels-tqs.atlassian.net/browse/WW-77), [QA Manual](https://docs.google.com/document/d/1HB4ii1TJ6MBImGku_dC5Zhr6fEaaROFM1a77ji38e34/edit) §§4.2–4.4/5.4, [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) §4.2, A04/A16–A20, B13–B17/B19, H04/H05. [Integration contract](../../ENGINEERING-INTEGRATION.md) C1–C5. Retain original history; no new domain feature.

## User scenarios & testing

### US1 — Deliver a qualified, immutable candidate (P1)
As DevOps, I can deploy a validated main revision without rebuilding unverified code or exposing secrets to a PR.

**Independent test:** inspect trusted trigger, same-run CI Passport, images, scan/SBOM and deploy manifest; reject malformed/missing inputs before host mutation; exercise real main run when authorised.

1. Given a trusted main push and passing exact-SHA validation, when delivery runs, then backend/frontend/simulator each build once, publish to GHCR with commit tag, and produce verified immutable digest set and scan/SBOM evidence; a failed/missing scan prevents deployment.
2. Given a PR, non-main dispatch, mismatched SHA/run/attempt, or failed gate, when delivery is invoked, then no privileged runner, deploy credentials or release mutation is accessible.
3. Given staging disabled, when main delivery runs, then stage is explicitly NOT_RUN/disabled and release unqualified. Given enabled staging with missing URL, credentials, environment, digest, host or invalid Compose config, then preflight fails before changing services wherever technically possible.
4. Given healthy staging candidate with smoke and applicable qualification checks, when a human approves promotion, then demo receives exactly the same digest set (no rebuild), isolated state intact; absent, stale or failing evidence or approval blocks promotion. Missing future product capabilities remain NOT_RUN and require scoped baseline approval, never full-MVP qualification.

### US2 — Secure environment, representative seed and recovery (P1)
As DevOps/QA, I can operate independent staging and demonstration environments, repeat the seed safely and recover a failed deployment without corrupting state.

**Independent test:** render overlays, run seed tests including V8 and foreign ownership; inspect TLS/ACL/DB role and isolated state; controlled staging rollback and backup/restore drill, not demo destruction.

1. Given two environment configurations, when both start, then Compose projects, databases, volumes, network, credentials, ports, MQTT identities and resource limits are isolated; external access is HTTPS through intended ingress, internal service ports restricted; app role cannot bypass RLS; unauthorised broker publish/subscription and cross-env access fail.
2. Given a clean synthetic environment and explicit enablement, when seeded twice with the same profile/version/seed, then manifest and dataset are deterministic and idempotent: 3 organisations, 6 departments, 100 vehicles and four hub labels (not actual hubs). Counts/active/owner distribution explicit; no silent adoption/overwrite of pre-existing user data, no production seed default.
3. Given a failed staging deployment, when compatible last qualified digests and verified backup exist, then safe restoration and smoke are evidenced and failed release stays failed. If schema incompatible or no last-good, stop automatic rollback and follow reviewed recovery, never blindly restore images or reset data.
4. Given a benchmark request for SLO2 or SLO3, when dataset validated, then search-60/10k and telemetry-100 are distinct workloads; incomplete booking/hub/history prerequisites prevent invalid SLO claims, not a reason to invent domain data.

### US3 — Diagnose and recover using operational signals (P2)
As DevOps/QA, I can see service health, understand a controlled fault and observe recovery with metrics, logs and a useful alert.

**Independent test:** scrape real backend/telemetry metrics, verify alert rule and routing; induce authorised bounded MQTT disconnect in isolated staging (or real-stack local rehearsal, labelled), observe dashboard/log evidence, recover and confirm alert clears.

1. Given running stage/demo, when accessing monitoring via authorised paths, then Actuator/Micrometer metrics, Prometheus, Grafana and structured log collection identify environment/release and health, with low-cardinality labels and no credentials/PII.
2. Given controlled service/broker outage, when probe/rule crosses its documented threshold, then Alertmanager routes an actionable alert to responsible human, correlated metrics/logs support diagnosis, and recovery clears alert and re-establishes health. No invented uptime/SLO attainment.

## Requirements

- **FR-001:** Reuse #50 semantic changes and history; reconcile against B and owners. Same trusted main run via C4 callable delivery; preserve action SHA pins and least privilege, main deployment not cancelled mid-flight, no `workflow_run` or untrusted privileged checkout.
- **FR-002:** Build once per validated main candidate, immutable manifest of all three exact digests, native SBOM and Trivy release-by-digest scans (HIGH/CRITICAL including unfixed; approved expiring exceptions only). Distinguish PR preventive scans from release scans; attest only where actual platform supports it.
- **FR-003:** Deploy automatically to enabled staging from validated main; preflight C3/C4, host/config/URL/credentials/Compose/schema/backup before mutation, serialize by environment; report disabled/missing states honestly.
- **FR-004:** Same-digest human promotion to separate demo accessible to professor, based on verified candidate manifest and qualification record; require applicable deployed E2E, security, smoke, SLO and risk evidence. Missing future product capability is NOT_RUN with reason and explicitly bounded approval, not SLO PASS. No promotion on failed mandatory evidence.
- **FR-005:** Secure Compose deployment preserving simple dev; distinct projects/state/secrets/ports/MQTT identities; HTTPS ingress, broker authenticated scoped ACL, least-privileged non-owner non-bypass DB role and verified SMTP; no real secrets in Git. Reconcile ADR 0015 actual DB topology with owner rather than silently changing topology.
- **FR-006:** Deterministic opt-in seed and manifest, exact shape/tenant/active/ownership, safe rerun/mismatch outcome; preserve #50 single-instance baseline and enforce constraint or prove atomic concurrency. V8 default-department invariants preserved. Fictitious data only, no production enablement by default, no fake hub/booking functionality.
- **FR-007:** Record prior deployed and prior qualified manifest separately, migration compatibility and backups; controlled recovery/rollback and smoke evidence; no blind rollback across incompatible Flyway migrations, no destructive demo testing.
- **FR-008:** Baseline metrics, structured central logs, dashboards, alert rules/routing and external health probes per QA D14; one actual fault/recovery example. Preserve low cardinality and privacy; no distributed tracing stack without demonstrated need.
- **FR-009:** Maintain operational delivery/recovery/monitoring runbook and exact release evidence links, real readiness and limitations, resource/capacity preconditions; record actual deployment/release results separately from CI/academic snapshots.

**Key entities:** CI Passport reference, release manifest/digest set, deployment target, qualification record, last deployed/qualified manifest, seed profile manifest, alert and recovery record.

## Success criteria

- **SC-001:** Trusted main run links valid Passport, exact 3 digests, SBOM and scan; controlled gate/scan/identity failure blocks delivery. No redundant release build, no PR access to protected runner (FR-001/002).
- **SC-002:** Both overlays render and run independently; enabled missing prerequisites block before mutation; TLS, unauthorized MQTT/DB role, SMTP/health and cross-environment tests demonstrate isolation; real staging smoke link with actual SHA/digest (FR-003/005).
- **SC-003:** Real same-digest promotion after human approval with applicable checks, demo reachable by teaching staff; invalid/old evidence blocks; actual release result and scope, no fabricated full MVP (FR-004/009).
- **SC-004:** Seed repeat and mismatch tests verify exact intended records, ownership/default departments and manifest; no claim of SLO2/3 benchmark from seed; staging single-instance assumption enforced or concurrency proven (FR-006).
- **SC-005:** Controlled failed stage update and compatible restoration verified, backup/restore evidence and incompatible migration refusal; failure remains visible (FR-007).
- **SC-006:** Actual scrape/dashboard/central logs, one actionable alert delivered and recovery clears it; report timestamps, release and environment, no secret/PII; runbook reproducible (FR-008/009).

## Edge cases / scope

First deploy with no rollback target; stale pending main run; rerun creates same/different digest under same tag; failed registry upload or scan; malicious manifest path/URL; expired artifact; missing human approval; deployment fails midway; V8 seed collision, inactive vehicles, no real hubs/bookings; migration incompatibility; runner missing or capacity insufficient; alert channel unavailable. No product activation/allocation beyond #50 seed-only supported path, no telemetry history, payment, booking, ticket or KPI features. Course D3/D4 required and D5/D6 valued; Q6 image scanning. Real VM/runner/TLS/DNS/secrets, promotion and alert routing are human provisioning/approval dependencies, not implemented by planning. Repo-side readiness may be reviewed separately; task not complete until actual evidence or explicit replan by owner.
