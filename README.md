# Work Wheels — Fleet-as-a-Service for corporate service pools

[![CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml)
[![Docs](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml)

Work Wheels manages shared electric bikes and cargo bikes for institutional clients. Employees reserve vehicles for work trips, client managers configure quotas, and the operator handles fleet state, telemetry, maintenance and relocations.

**Project phase:** walking skeleton plus the first core slice (iteration I2, under review). Implemented on the integration branch: OIDC-protected API, vehicle registration/edit/list with PostgreSQL persistence (WW-25, contract values still pending Product Owner validation) and an MQTT telemetry consumer that keeps the latest vehicle state (WW-59). The UI is a placeholder; bookings, telemetry history (TimescaleDB), billing and deployment monitoring are not implemented yet.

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

## Developer quick start

Requirements: Java 21, Maven 3.9+, Node 22+, Python 3.12+, Docker + Docker Compose.

```bash
# From repository root: backend tests
mvn -B -ntp -f app/backend/pom.xml clean verify

# Frontend type-check and build
cd app/frontend && npm install --no-audit --no-fund && npm run build
cd ../..

# Docs (the same strict command used in CI)
python -m pip install -r doc/requirements.txt
mkdocs build -f doc/mkdocs.yml --strict
mkdocs serve -f doc/mkdocs.yml

# Local containers (optional)
docker compose -f app/compose.yml up --build
```

Backend status: `GET http://localhost:8080/api/v1/status`; actuator health: `GET http://localhost:8080/actuator/health`. The Compose frontend is at `http://localhost:3000/`.

## Delivery and verification

Feature changes use Jira-linked branches and PRs targeting `main` **after** architecture integration. The initial skeleton CI checks backend tests, frontend build, strict MkDocs and Trivy. Separate workflows cover E2E, load testing and an Xray import template; they are not evidence of production readiness.

Repository administrators must enable and enforce branch protections and Pages, and supply SonarQube / Xray / VM deployment credentials. See the [CI and deployment guide](doc/content/development/ci.md) and the [QA register](doc/content/qa/index.md). **No auto-merge or production deployment** is part of the skeleton.

TQS 2026/27, Universidade de Aveiro. All example organizations and test data are synthetic.
