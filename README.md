# Work Wheels — Fleet-as-a-Service for corporate service pools

[![CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml?query=branch%3Amain)
[![Docs](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4-6DB33F)
![React](https://img.shields.io/badge/React-Vite-61DAFB)
![Playwright](https://img.shields.io/badge/E2E-Playwright-2EAD33)
![Authentik](https://img.shields.io/badge/IdP-Authentik-FD4B2D)

Work Wheels manages shared electric bikes and cargo bikes for institutional clients. Employees reserve vehicles for work trips, client managers configure quotas, and the operator handles fleet state, telemetry, maintenance and relocations.

**Project phase:** walking skeleton plus the first core slice (iteration I2, under review). Implemented on the integration branch: OIDC-protected API, vehicle registration/edit/list with PostgreSQL persistence (WW-25, contract values still pending Product Owner validation) and an MQTT telemetry consumer that keeps the latest vehicle state (WW-59). A Work Wheels sign-in UI (login, invitation activation, password recovery, role-guarded areas) runs on Authentik in the background; the role areas still show synthetic demonstration data. Bookings, telemetry history (TimescaleDB), billing and deployment monitoring are not implemented yet.

## Quick Start

Requirements: Docker with Compose v2, `make`, `curl`, `openssl`, Node 22+. Java 21 only for local development (Maven comes with the repository: `app/backend/mvnw`).

```bash
make setup        # check tools, create app/.env with random secrets, install frontend packages (idempotent)
```

There are two ways to work. Pick one; both use the same URLs and accounts, so they cannot run at the same time.

**1. Local development: persistent infrastructure in Docker, backend and frontend on your machine**

```bash
make infra-up     # once: PostgreSQL, Authentik (server, worker, DB), Mailpit, Mosquitto, simulator; waits until ready
make backend      # terminal 1: Spring Boot + DevTools (saving a .java file recompiles and restarts)
make frontend     # terminal 2: Vite with hot reload; proxies the API and Authentik so there is one public origin
# or both at once:  make dev
```

Stop the backend and frontend with Ctrl-C and start them again whenever you like: Authentik, the databases and your sessions' data keep running untouched. `make infra-down` stops the infrastructure without removing it (`make infra-up` resumes the same containers). Authentik takes minutes to start the first time, so leave it running for days.

**2. Everything in Docker**

```bash
make up           # infrastructure + containerized backend and frontend (Nginx), waits until healthy
make smoke        # backend, frontend, same-origin proxy, OIDC discovery, Authentik, Mailpit
make down         # stop and remove the containers, keeping all data
```

Sign in at <http://localhost:3000> (`make creds` prints the demo accounts and password). `app/.env` is git-ignored (mode 600). `make setup` never overwrites existing values.

## Tech stack

Java 21 / Spring Boot 4 modular monolith, PostgreSQL, MQTT (Mosquitto) with a replaceable telemetry simulator, React + Vite frontend, Authentik (OIDC) for identity, Playwright for E2E, MkDocs for documentation.

## Commands

`ENV=e2e` selects the isolated E2E stack instead of the development one (for example `make ps ENV=e2e`).

| Command | What it does |
| --- | --- |
| `make setup` | Check tools, create `app/.env` with random secrets, install frontend packages (idempotent) |
| `make infra-up` / `infra-down` | Start only the infrastructure and wait until ready / stop it, keeping containers and data |
| `make backend` / `frontend` / `dev` | Spring Boot (Maven + DevTools) / Vite with hot reload / both, on your machine |
| `make up` / `down` | Whole stack in Docker / stop and remove containers, keeping data volumes |
| `make restart S=backend` | Restart one service |
| `make ps` / `logs` / `build` | Container status, follow logs (`S=<service>`), build images |
| `make seed` | Re-apply the demo memberships (the backend also does it on every start) |
| `make creds` | Print demo usernames and the local password |
| `make test` / `integration` | Backend unit tests / `mvn verify` (integration and Cucumber) |
| `make check` | Integration + frontend tests and build + strict docs |
| `make smoke` | curl health checks on the running stack |
| `make e2e` | Playwright in its **own** stack (project `work-wheels-e2e`, ports 3100/9100/…, own secrets and volumes); removed afterwards. `KEEP=1` keeps it for diagnosis, `REPEAT=2` runs the suite twice |
| `make docs` / `docs-build` | Serve MkDocs with live reload (<http://localhost:8000>) / strict build |
| `make reset` | Delete the selected environment's containers **and volumes** (asks; `FORCE=1` skips; `ENV=e2e` for the test stack) |

Bare operator install (no demo personas): set `WW_DEMO_DATA=none` and `WW_SEED_ENABLED=false` in `app/.env`. The Work Wheels operator organization exists regardless. The first ADMIN is then made in Authentik (<http://localhost:9000>, user `akadmin`, whose password is `WW_DEMO_PASSWORD`: change it): add a user to the group `work-wheels-admin`; the membership is provisioned on that user's first sign-in. `make reset ENV=e2e` keeps `app/.env.e2e`, so remove it by hand to drop such edits.

## Services and ports

Host ports bind to `127.0.0.1` and can be overridden in `app/.env`. The browser only needs the frontend URL: it is the single public origin (Vite in local mode, Nginx in Docker) and forwards the API and the sign-in flow.

| Service | Default URL / port | Override |
| --- | --- | --- |
| Frontend (public origin) | <http://localhost:3000> | `FRONTEND_HOST_PORT` (and `WW_PUBLIC_URL`) |
| Backend API | <http://localhost:8080/api/v1/status> | `BACKEND_HOST_PORT` |
| API documentation (OpenAPI, Swagger UI; public, read-only, on this branch until PR #43 is merged) | <http://localhost:8080/swagger-ui.html>, <http://localhost:8080/v3/api-docs> | `OPENAPI_ENABLED=false` switches it off |
| Authentik | <http://localhost:9000> | `AUTHENTIK_HTTP_PORT` |
| Mailpit UI (all outgoing email: invitations, recovery) | <http://localhost:8025> | `MAILPIT_UI_PORT` |
| Mailpit SMTP (used by a backend running on the host) | 1025 | `MAILPIT_SMTP_PORT` |
| PostgreSQL | 5432 | `DB_HOST_PORT` |
| MQTT broker | 1883 | `MQTT_HOST_PORT` |

Changing the frontend port changes the OIDC origin: also set `WW_PUBLIC_URL` and run `make infra-up` so Compose recreates the Authentik containers with the new value (`restart` does not re-read the environment).

## Demo accounts

Local Authentik only; the password is `WW_DEMO_PASSWORD` from your `app/.env` (`make creds`). Sign in at <http://localhost:3000>. Two client organizations exist so tenant isolation can be tried out.

| User | Persona | Role | Organization |
| --- | --- | --- | --- |
| `ines.duarte` | Inês Duarte | FLEET_MANAGER | Work Wheels (operator) |
| `carlos.mendes` | Carlos Mendes | TECHNICIAN | Work Wheels (operator) |
| `rui.tavares` | Rui Tavares | CLIENT_MANAGER | Hospital da Ria |
| `marta.oliveira` | Marta Oliveira | EMPLOYEE | Hospital da Ria |
| `sofia.lima` | Sofia Lima | CLIENT_MANAGER | Universidade de Aveiro |
| `tiago.reis` | Tiago Reis | EMPLOYEE | Universidade de Aveiro |
| `platform.admin` | Platform Administrator | ADMIN (technical, no business data) | none |
| `ex.employee` | Former Employee | deactivated account, sign-in must fail | Hospital da Ria |

New users are created by invitation only; emails (activation, password recovery) land in Mailpit. See [Authentication](doc/content/architecture/authentication.md).

## Team

| Name | Role |
| --- | --- |
| Afonso Santos | Team Coordinator and Product Owner |
| Nuno Costa | QA Engineer |
| Francisco Correia | DevOps Master |

All team members contribute code and review.

## Project links

- [WorkWheels Jira Scrum board](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog) — canonical backlog and sprint planning
- [Jira product stories](https://work-wheels-tqs.atlassian.net/issues/?jql=project%20%3D%20WW%20AND%20labels%20%3D%20product-backlog) — 15 Stories
- [Jira/Xray acceptance tests](https://work-wheels-tqs.atlassian.net/issues/?jql=project%20%3D%20WW%20AND%20labels%20%3D%20qa-test) — 16 Test issues (unexecuted)
- [Jira tests dashboard](https://work-wheels-tqs.atlassian.net/jira/dashboards/10001)
- [Product Specification v1 (PDF)](docs/TQS26-Product-Specification-v1.pdf) — WW-53; source in `doc/content/requirements/product-specification.md`
- [Architecture task WW-21](https://work-wheels-tqs.atlassian.net/browse/WW-21) and [merged architecture PR #22](https://github.com/Amorim3000/work-wheels/pull/22)
- [QA Manual v1 (PDF)](docs/TQS26-Quality-Manual-v1.pdf) and [source](doc/content/qa/quality-manual.md) — practice matrix, AI policy, gaps
- [GitHub Actions](https://github.com/Amorim3000/work-wheels/actions) and [Pull Requests](https://github.com/Amorim3000/work-wheels/pulls)
- [MkDocs site](https://amorim3000.github.io/work-wheels/) — available only after the Pages workflow succeeds and GitHub Pages is enabled

SonarQube, observability dashboards, a live deployed application, and Xray execution evidence **do not have verified public links yet**.

## Project bookmarks

Bookmarks that exist only after the staging VM is provisioned (WW-77, blocked by a human). They are placeholders, not live links.

| Bookmark | URL | Status |
| --- | --- | --- |
| Deployed application (staging) | `https://TBD-staging-host` | PENDING: no VM yet |
| Authentik (identity) | `https://TBD-staging-host/application/o/work-wheels/` | PENDING |
| Delivery runs (`delivery-*` jobs of CI) | [Actions: CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml) | Live once the workflow reaches `main`; image build and scan run without the VM |
| Container images | `ghcr.io/<owner>/work-wheels-{backend,frontend,simulator}` (tag `sha-<commit>`) | Live after the first run on `main` |
| Observability dashboard | `TBD` | PENDING: not implemented |

Deployment is by image digest with `app/compose.deploy.yml`; the env file stays outside Git (template: `app/deploy.env.example`). Spec: `specs/WW-77-delivery-seed/spec.md`.

## Repository structure

```text
app/
  backend/       Spring Boot 4 / Java 21 walking skeleton
  frontend/      React / Vite placeholder
  simulator/     independent synthetic MQTT publisher
  e2e/           Playwright suite (make e2e; GitHub workflow on PRs that touch app/)
  load/          k6 smoke-test script
  compose.yml    local services, broker and application containers
doc/
  mkdocs.yml     site navigation and settings
  requirements.txt
  content/
    architecture/
      architecture.svg / architecture.png
      components.md / implementation-gaps.md
      decisions/   seven accepted ADRs and their index
    requirements/  epics, personas, US01–US15
    qa/            QA strategy and evidence register
    development/   CI guide, Jira/Xray matrix, implementation plan
docs/             TQS deliverable PDFs and presentation artifacts
.github/          CI, docs publishing, automation and PR checklist
```

**Architecture:** a [modular monolith with eight domain modules](doc/content/architecture/index.md), approved in [WW-21](https://work-wheels-tqs.atlassian.net/browse/WW-21). The [seven ADRs](doc/content/architecture/decisions/index.md) are **Accepted** in the merged architecture, but not all capabilities are implemented. The [gap register](doc/content/architecture/implementation-gaps.md) tracks what is still missing.

## Delivery and verification

Feature changes use Jira-linked branches and PRs targeting `main` **after** architecture integration. The initial skeleton CI checks backend tests, frontend build, strict MkDocs and Trivy. Separate workflows cover E2E, load testing and an Xray import template; they are not evidence of production readiness.

Repository administrators must enable and enforce branch protections and Pages, and supply SonarQube / Xray / VM deployment credentials. See the [CI and deployment guide](doc/content/development/ci.md) and the [QA register](doc/content/qa/index.md). **No auto-merge or production deployment** is part of the skeleton.

TQS 2026/27, Universidade de Aveiro. All example organizations and test data are synthetic.

## More

[Documentation site](https://amorim3000.github.io/work-wheels/) · [Jira board](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog) · [ADRs](doc/content/architecture/decisions/index.md) · [CONTRIBUTING](CONTRIBUTING.md)
