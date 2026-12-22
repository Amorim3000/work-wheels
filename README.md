
<div align="center">

# Work Wheels

**Shared electric mobility for organisations.**

A fleet-as-a-service platform for managing shared electric bikes and cargo bikes, built for institutional clients and their employees.

[![CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml?query=branch%3Amain)
[![Docs](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml/badge.svg?branch=main)](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml)
[![SonarCloud](https://img.shields.io/badge/Quality-SonarCloud-4E9BCD)](https://sonarcloud.io/dashboard?id=Amorim3000_work-wheels)

[Product Specification v3](docs/TQS26-Product-Specification-v3.pdf) · [Architecture](doc/content/architecture/index.md) · [QA Manual v3](docs/TQS26-Quality-Manual-v3.pdf) · [Final Evidence](docs/evidence/final/README.md) · [Jira Board](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog)

</div>

## About

Work Wheels brings fleet operations, employee mobility and vehicle telemetry together in a single platform. The goal is to make shared work trips easier to organise, monitor and manage.

| Who | What they can do in the intended product |
| --- | --- |
| Employees | Find and book vehicles for work trips |
| Client managers | Manage their organisation's employees, quotas and booking rules |
| Fleet managers | Manage vehicles, availability and fleet operations |
| Technicians | Handle maintenance and relocation tasks |
| Platform administrators | Manage technical administration and account provisioning |

### Team & responsibilities

| Member | Role | Main focus |
| --- | --- | --- |
| Afonso Santos | Product Owner / Backend | Product specification, booking/trip domain, requirements & acceptance |
| Nuno Costa | QA Engineer | Quality manual, BDD/Xray traceability, PICT/jqwik, AI log, reviews |
| Francisco Correia | DevOps Master | CI/CD, Quality Passport, GHCR delivery, observability, SLO runner, VM readiness |

### Current progress (21 Dec 2026, `main` `60a0139d`)

- **Integrated on `main`:** sign-in (BFF/OIDC via Authentik), invitations, password recovery, RBAC, organizations, departments, rules of use, hubs, vehicle registration/editing/allocation/activation/relocation, tenant isolation (PostgreSQL RLS), availability search (`WW-29`), booking (`WW-30`), modify & cancel booking (`WW-31`, PR #192; `WW-295` fix, PR #195), trip start/end (`WW-87`/`WW-88`), fault reporting & maintenance tickets, MQTT telemetry & operator alerts (`WW-28`, PR #180), personal mobility & charges dashboard (`WW-89`, PR #177), business KPIs (`WW-90`, PR #179), overtime charges & overdue recovery (`WW-118`, PR #181), technical metrics (`WW-117`), admin platform health (`WW-86`), QA Manual & Product Specification v3 (`WW-125`, PR #198), AI log human dispositions (`WW-83`, PR #178), and single-lifecycle CI with Quality Passport (`WW-104`).
- **Live Continuous Delivery & observability (`WW-131`, PRs #182, #196, #199):** **5 consecutive automatic CD deploys** succeeded on `main` to `https://deti-tqs-05.ua.pt` (`50856652251`, `50867827852`, `50874626125`, `50883800966`, and [`50886810905`](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) deploying `60a0139d`). PR #196 fixed HTTPS `X-Forwarded-Proto` behind Caddy (verified `issuer: https://deti-tqs-05.ua.pt/application/o/work-wheels/` and Bearer `/api/v1/me` `200`). PR #199 fixed Stripe `2026-11-18.endive` (`automatic_payment_methods[allow_redirects]=never`). Full observability (`compose.monitoring.yml`: Prometheus, Alertmanager → internal Mailpit, Blackbox, Loki, Alloy, Grafana) is live with a verified staging-only MQTT broker outage/recovery drill.
- **Open work & caveats:** PRs #193 (`WW-294` Xray keys), #200 (`WW-309` simulator recharge), #203 (`WW-310` Tomcat CVE pin) and #197 (`WW-302` UI/UX redesign) were merged on 22 Dec, and staging now runs `9051902e` ([run 51032151374](https://github.com/Amorim3000/work-wheels/actions/runs/51032151374)). The single `3.7 GiB` RAM VM prioritizes one stable `staging` environment (per PO decision, `demo` remains prepared & tested offline, not running concurrently). `SLO1`/`SLO2` were load-tested live on 22 Dec (2 organizations; `SLO2` is not claimed as met without the 10,000-booking dataset). Live Stripe trip-start/return E2E on the deployed release, clean `SLO5` export, PO acceptance, and final release tag remain pending (see [final evidence index](docs/evidence/final/README.md)).

See the [final evidence index](docs/evidence/final/README.md), [historical implementation gap register](doc/content/architecture/implementation-gaps.md) and [Jira backlog](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog) for the detailed status and acceptance criteria. The application uses synthetic demo data; implemented features are not a claim of full MVP acceptance.

## Get started

**Requirements:** Docker + Compose v2, Make, curl, OpenSSL and Node.js 22+. Java 21 is needed when running the backend on your machine; the Maven wrapper is included.

```bash
make setup
make up
make creds
```

Open **[localhost:3000](http://localhost:3000)** and sign in with a demo account printed by `make creds`.

The first startup may take longer while Authentik initialises. Setup generates local secrets and preserves existing configuration. Never commit `app/.env`.

### Developing locally

Prefer hot reload? Stop the full Docker application first if it is running, then use:

```bash
make dev
```

This starts the infrastructure in Docker and runs Spring Boot and Vite on your machine. Alternatively, run `make infra-up` once, then `make backend` and `make frontend` in separate terminals. Both modes share the same ports and cannot run simultaneously.

<details>
<summary>Demo accounts</summary>

All accounts are synthetic and local. Run `make creds` for the password.

| Username | Role | Organisation |
| --- | --- | --- |
| `ines.duarte` | Fleet manager | Work Wheels |
| `carlos.mendes` | Technician | Work Wheels |
| `rui.tavares` | Client manager | Hospital da Ria |
| `marta.oliveira` | Employee | Hospital da Ria |
| `sofia.lima` | Client manager | Universidade de Aveiro |
| `tiago.reis` | Employee | Universidade de Aveiro |
| `platform.admin` | Technical admin | — |
| `ex.employee` | Deactivated account (sign-in denied) | Hospital da Ria |

Invitations and password recovery emails are delivered to Mailpit. See [authentication and authorisation](doc/content/architecture/authentication.md).

</details>

<details>
<summary>Local services and ports</summary>

| Service | Address | Environment override |
| --- | --- | --- |
| Web application | [localhost:3000](http://localhost:3000) | `FRONTEND_HOST_PORT`, `WW_PUBLIC_URL` |
| API status | [localhost:8080/api/v1/status](http://localhost:8080/api/v1/status) | `BACKEND_HOST_PORT` |
| Swagger UI | [localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html) | `OPENAPI_ENABLED=false` disables docs |
| OpenAPI JSON | [localhost:8080/v3/api-docs](http://localhost:8080/v3/api-docs) | — |
| Authentik | [localhost:9000](http://localhost:9000) | `AUTHENTIK_HTTP_PORT` |
| Mailpit | [localhost:8025](http://localhost:8025) | `MAILPIT_UI_PORT` |
| Mailpit SMTP | `1025` | `MAILPIT_SMTP_PORT` |
| PostgreSQL | `5432` | `DB_HOST_PORT` |
| MQTT | `1883` | `MQTT_HOST_PORT` |
| Documentation (`make docs`) | [localhost:8000](http://localhost:8000) | — |

Local application service ports bind to loopback. The frontend is the single browser origin. Swagger and OpenAPI are public documentation; protected API operations still require authentication and authorisation.

When changing the frontend port, update `WW_PUBLIC_URL` and run `make infra-up` to recreate the affected Authentik containers; a restart alone does not reload environment settings.

</details>

## Everyday commands

| Command | Description |
| --- | --- |
| `make up` / `make down` | Start / stop the full Docker stack (keep data) |
| `make dev` | Develop with hot reload |
| `make creds` | Show local demo credentials |
| `make smoke` | Check the running application |
| `make verify` | Lint, backend unit + integration, frontend, simulator and strict docs (`make check` is an alias) |
| `make format` / `make lint` | Apply / check formatting (Java, TypeScript, Python) |
| `make e2e` | Run Playwright in an isolated stack |
| `make docs` | Preview project documentation |
| `make help` | List available commands |

<details>
<summary>More development and troubleshooting commands</summary>

| Command | Description |
| --- | --- |
| `make infra-up` / `make infra-down` | Start / stop persistent infrastructure |
| `make backend` / `make frontend` | Run one application component locally |
| `make ps` | Show container status |
| `make logs S=backend` | Follow a service's logs |
| `make restart S=backend` | Restart a service |
| `make build` | Build container images |
| `make seed` | Reapply demo memberships |
| `make test` | Backend unit tests |
| `make integration` | Backend unit, integration and Cucumber tests |
| `make frontend-build` | Frontend tests and build |
| `make docs-build` | Strict documentation build |
| `make setup BASE_PROJECT=ww-x PORT_OFFSET=10` | Second, isolated stack in another worktree (own project and ports) |
| `make e2e KEEP=1` | Keep the isolated E2E environment for diagnosis |
| `make e2e REPEAT=2` | Repeat the E2E suite twice |
| `make ps ENV=e2e` | Inspect the E2E environment |

Stopping local backend/frontend processes leaves infrastructure running. `make infra-down` stops infrastructure without removing containers or data; `make down` removes containers but retains volumes. The E2E stack uses separate ports, secrets and volumes and is normally removed afterwards.

> **Warning:** `make reset` deletes containers **and volumes** in the selected environment. Use `ENV=e2e` for the test stack. `FORCE=1` bypasses confirmation. The environment file is retained.

For a bare operator install, set `WW_DEMO_DATA=none` and `WW_SEED_ENABLED=false` in `app/.env`. Bootstrap the first administrator in local Authentik using `akadmin` (change the initial demo password), then assign the intended account to `work-wheels-admin`. The application provisions its membership at sign-in.

</details>

## Architecture & technology

Work Wheels uses a **modular monolith** with explicit domain boundaries, a React client and a replaceable telemetry simulator. The browser authenticates through a backend-for-frontend (BFF), keeping OIDC tokens on the server.

| Layer | Technologies |
| --- | --- |
| Frontend | React · TypeScript · Vite |
| Backend | Java 21 · Spring Boot 4 |
| Data | PostgreSQL · Flyway |
| Identity | Authentik · OpenID Connect |
| Telemetry | Mosquitto · MQTT · Python |
| Infrastructure | Docker Compose · Nginx |
| Testing & quality | JUnit · Testcontainers · Cucumber · Playwright · SonarQube · Trivy |
| Documentation | MkDocs · Material for MkDocs |

[Architecture overview and diagram](doc/content/architecture/index.md) · [Architecture decisions](doc/content/architecture/decisions/index.md) · [Authentication](doc/content/architecture/authentication.md)

## Quality & contributing

Each change starts with a Jira issue and clear acceptance criteria. Work in a dedicated branch and [worktree](doc/content/development/workspace.md), keep the scope focused, and open a pull request against `main`.

Automated verification covers unit and integration tests, Cucumber, frontend tests, E2E, Sonar quality gates, dependency and image scans, workflow lint and documentation builds. Xray records acceptance-test executions. Human review and actual evidence remain required; neither a green build nor AI review replaces product acceptance.

[Contributing guide](CONTRIBUTING.md) · [CI guide](doc/content/development/ci.md) · [QA evidence](doc/content/qa/index.md) · [Xray execution WW-102](https://work-wheels-tqs.atlassian.net/browse/WW-102)

## Project resources

| Resource | Link |
| --- | --- |
| Product requirements | [Specification v3 PDF](docs/TQS26-Product-Specification-v3.pdf) · [v2 PDF](docs/TQS26-Product-Specification-v2.pdf) · [v1 PDF](docs/TQS26-Product-Specification-v1.pdf) · [Historical snapshot](doc/content/requirements/product-specification.md) · [Product baseline](doc/content/requirements/product-baseline.md) · [Who owns what](doc/content/development/information-ownership.md) |
| Quality strategy | [QA Manual (Google Doc)](https://docs.google.com/document/d/1pk6avKXwXixY2oFsnq31O88akmcvGH-KMkrFohSYmrk/edit) · [QA Manual v3 PDF](docs/TQS26-Quality-Manual-v3.pdf) (21 Dec checkpoint) · [v2 PDF](docs/TQS26-Quality-Manual-v2.pdf) · [Historical snapshot v2](doc/content/qa/quality-manual-v2.md) (19 Dec) · [v1 PDF](docs/TQS26-Quality-Manual-v1.pdf) · [Snapshot v1](doc/content/qa/quality-manual.md) |
| Sprint planning | [Jira Scrum board](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog) |
| User stories | [Jira stories](https://work-wheels-tqs.atlassian.net/issues/?jql=project%20%3D%20WW%20AND%20issuetype%20%3D%20Story) |
| Acceptance tests | [Jira/Xray tests](https://work-wheels-tqs.atlassian.net/issues/?jql=project%20%3D%20WW%20AND%20issuetype%20%3D%20Test) · [Dashboard](https://work-wheels-tqs.atlassian.net/jira/dashboards/10001) |
| Engineering | [Actions](https://github.com/Amorim3000/work-wheels/actions) · [Pull requests](https://github.com/Amorim3000/work-wheels/pulls) · [SonarCloud](https://sonarcloud.io/dashboard?id=Amorim3000_work-wheels) |
| Contributing and agents | [CONTRIBUTING](CONTRIBUTING.md) · [AGENTS](AGENTS.md) · [Specs](specs/README.md) · [QA handoff](qa/README.md) |
| Documentation | [Repository source](doc/content/) · [Published site, when enabled](https://amorim3000.github.io/work-wheels/) |

Staging (`https://deti-tqs-05.ua.pt`) and observability run on the DETI VM (`192.168.160.29`, campus network/VPN, Caddy `tls internal`). Full qualification, `demo` promotion, Xray re-import and formal release acceptance remain tracked in the [final evidence index](docs/evidence/final/README.md). Some links require project or UA network access.

<details>
<summary>Repository structure</summary>

```text
app/
  backend/      Spring Boot business modules and REST API
  frontend/     React web application
  simulator/    Independent MQTT telemetry publisher
  e2e/          Playwright scenarios
  load/         k6 load checks
  compose.yml   Local stack
specs/          Feature specifications and implementation plans
doc/           MkDocs documentation source
docs/          Academic deliverables and reports
.github/       CI workflows and repository automation
```

</details>

## Team

| Member | Responsibility |
| --- | --- |
| Afonso Santos | Team Coordinator & Product Owner |
| Nuno Costa | QA Engineer |
| Francisco Correia | DevOps Master |

All members contribute to development and review.

---

<div align="center">

**Work Wheels** · TQS 2026/27 · Universidade de Aveiro

</div>

## Final delivery & quality evidence (`WW-131`)

Kept in its own section so concurrent documentation PRs (e.g. QA Manual v2 in [#176](https://github.com/Amorim3000/work-wheels/pull/176)) merge without conflicting on the `Project resources` table above.

- **Live staging deployment (UA campus network / VPN, Caddy `tls internal` on `192.168.160.29`):** [`https://deti-tqs-05.ua.pt`](https://deti-tqs-05.ua.pt) (status: `/api/v1/status`, deployed SHA `9051902e`, run [`51032151374`](https://github.com/Amorim3000/work-wheels/actions/runs/51032151374))
- **Published documentation (GitHub Pages):** [`https://amorim3000.github.io/work-wheels/`](https://amorim3000.github.io/work-wheels/)
- **Grafana observability (private loopback on VM):** `ssh -i ~/.ssh/work-wheels-tqs -L 3201:127.0.0.1:3201 <user>@deti-tqs-05.ua.pt` → `http://localhost:3201` (dashboard `Work Wheels baseline & SLOs`)
- **Latest report PDFs (21 Dec 2026, checkpoint):** [Product Specification v3](docs/TQS26-Product-Specification-v3.pdf) · [QA Manual v3](docs/TQS26-Quality-Manual-v3.pdf)
- **Evidence index, 34-practice matrix, sanitized SLO JSON & demo script:** [docs/evidence/final/README.md](docs/evidence/final/README.md) · [compliance-matrix.md](docs/evidence/final/compliance-matrix.md) · [load-slo1-slo2-2026-12-22.json](docs/evidence/final/load-slo1-slo2-2026-12-22.json) · [slo-evidence-2026-12-21.json](docs/evidence/final/slo-evidence-2026-12-21.json) · [demo-script.md](docs/evidence/final/demo-script.md)
- **DETI VM runbook & troubleshooting (`H01–H06`):** [doc/content/development/delivery-rollback.md](doc/content/development/delivery-rollback.md)
- **SLO evaluation & k6 harnesses/adapters:** `app/deploy/slo-runner.py` · `app/deploy/k6-adapter.py` · `app/deploy/check-load-result.py` · `app/deploy/k6-slo1-booking.js` · `app/deploy/k6-slo5-dashboards.js` · `app/deploy/prepare-load-fixture.py`
- **Repository label catalogue (offline/preview only):** [.github/labels/README.md](.github/labels/README.md)
- **OpenAPI / Swagger UI (local stack; not exposed publicly on staging):** `http://localhost:8080/swagger-ui.html` · `http://localhost:8080/v3/api-docs` (run `make up` first)
