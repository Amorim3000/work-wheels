# Work Wheels — Fleet-as-a-Service for corporate service pools

[![CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml)
[![Docs](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4-6DB33F)
![React](https://img.shields.io/badge/React-Vite-61DAFB)
![Playwright](https://img.shields.io/badge/E2E-Playwright-2EAD33)
![Authentik](https://img.shields.io/badge/IdP-Authentik-FD4B2D)

Work Wheels manages shared electric bikes and cargo bikes for institutional clients. Employees reserve vehicles for work trips, client managers configure quotas, and the operator handles fleet state, telemetry, maintenance and relocations.

**Project phase:** walking skeleton plus the first core slice (iteration I2, under review). Implemented on the integration branch: OIDC-protected API, vehicle registration/edit/list with PostgreSQL persistence (WW-25, contract values still pending Product Owner validation) and an MQTT telemetry consumer that keeps the latest vehicle state (WW-59). A Work Wheels sign-in UI (login, invitation activation, password recovery, role-guarded areas) runs on Authentik in the background; the role areas still show synthetic demonstration data. Bookings, telemetry history (TimescaleDB), billing and deployment monitoring are not implemented yet.

## Quick Start

Requirements: Docker with Compose v2, `make`, `curl`, `openssl`. Node 22+ for E2E; Maven is optional (`make test` falls back to a Docker Maven image).

```bash
make setup && make up    # generates app/.env with random secrets, then builds and starts the stack
make smoke               # checks backend, frontend, same-origin proxy, OIDC discovery, Authentik and Mailpit
make creds               # demo usernames and the local demo password
```

`app/.env` is git-ignored (mode 600). `make setup` is idempotent: existing values are never overwritten, only missing keys are added. Everything runs in the Compose project `work-wheels`, so other Docker projects are never touched.

## Tech stack

Java 21 / Spring Boot 4 modular monolith, PostgreSQL, MQTT (Mosquitto) with a replaceable telemetry simulator, React + Vite frontend, Authentik (OIDC) for identity, Playwright for E2E, MkDocs for documentation.

## Commands

| Command | What it does |
| --- | --- |
| `make setup` | Create `app/.env` with random secrets (idempotent) |
| `make up` / `down` / `restart` | Build and start, stop (keeps data), or both |
| `make dev` | Start the stack and follow backend/frontend logs |
| `make build` / `ps` / `logs` | Build images, container status, follow logs (`S=backend` for one service) |
| `make seed` | Re-apply the demo organizations and memberships (idempotent; also done on every backend start) |
| `make reset` | Delete this project's containers **and volumes** (asks; `FORCE=1` skips) |
| `make test` / `integration` | Backend unit tests / `mvn verify` |
| `make e2e` | Playwright against the running stack |
| `make check` | Integration tests + frontend build + strict docs |
| `make smoke` | curl health checks on the running stack |
| `make docs` | Strict MkDocs build |
| `make creds` | Print demo usernames and password (from local `app/.env`) |

## Services and ports

Host ports bind to `127.0.0.1` and can be overridden in `app/.env`.

| Service | Default URL / port | Override |
| --- | --- | --- |
| Frontend | <http://localhost:3000> | `FRONTEND_HOST_PORT` |
| Backend API | <http://localhost:8080/api/v1/status> | `BACKEND_HOST_PORT` |
| Authentik | <http://localhost:9000> | `AUTHENTIK_HTTP_PORT` |
| Mailpit UI (all outgoing email: invitations, recovery) | <http://localhost:8025> | `MAILPIT_UI_PORT` |
| PostgreSQL | 5432 | `DB_HOST_PORT` |
| MQTT broker | 1883 | `MQTT_HOST_PORT` |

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
- [Product Specification v1 (PDF, draft for review)](docs/TQS26-Product-Specification-v1.pdf) — WW-53; source in `doc/content/requirements/product-specification.md`
- [Architecture task WW-21](https://work-wheels-tqs.atlassian.net/browse/WW-21) and [merged architecture PR #22](https://github.com/Amorim3000/work-wheels/pull/22)
- [QA Manual v1 (PDF)](docs/TQS26-Quality-Manual-v1.pdf) and [source](doc/content/qa/quality-manual.md) — practice matrix, AI policy, gaps
- [GitHub Actions](https://github.com/Amorim3000/work-wheels/actions) and [Pull Requests](https://github.com/Amorim3000/work-wheels/pulls)
- [MkDocs site](https://amorim3000.github.io/work-wheels/) — available only after the Pages workflow succeeds and GitHub Pages is enabled

SonarQube, observability dashboards, a live deployed application, and Xray execution evidence **do not have verified public links yet**.

## Repository structure

```text
app/
  backend/       Spring Boot 4 / Java 21 walking skeleton
  frontend/      React / Vite placeholder
  simulator/     independent synthetic MQTT publisher
  e2e/           Playwright scaffold (manual workflow)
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
