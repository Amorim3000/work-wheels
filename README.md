# Work Wheels — Fleet-as-a-Service for corporate service pools

[![CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml)
[![Docs](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/docs-deploy.yml)

## Project abstract

Work Wheels provides managed light-mobility fleets (e-bikes and cargo e-bikes) to institutional clients, exemplified by the **fictional** Hospital da Ria. Employees reserve service-pool vehicles for work trips; managers set departmental rules and quotas; the operator handles vehicle state, telemetry, maintenance and relocation under SLAs.

**Status:** walking skeleton only. End-user booking, persistence, authentication, billing and the telemetry adapter are **not implemented** yet.

## Team

| Name | Role |
| --- | --- |
| Afonso Santos | Team Coordinator and Product Owner |
| Nuno Costa | QA Engineer |
| Francisco Correia | DevOps Master |

All team members contribute code and reviews.

## Project bookmarks

- [GitHub issues](https://github.com/Amorim3000/work-wheels/issues)
- [Pull requests](https://github.com/Amorim3000/work-wheels/pulls)
- [GitHub Actions](https://github.com/Amorim3000/work-wheels/actions)
- [Documentation](https://amorim3000.github.io/work-wheels/) (available only after Pages is enabled and the documentation deployment succeeds)
- Jira backlog: **link pending** (Jira project key and URL to be added)
- Xray test dashboard: **link pending**
- SonarQube dashboard: **link pending**
- Observability dashboard: **link pending**
- Deployed application: **link pending**
- Related repositories: none (monorepo)

## Repository layout

```text
app/
  backend/      Spring Boot 4 / Java 21 API
  frontend/     React + Vite web skeleton
  simulator/    independent MQTT telemetry publisher
  e2e/          Playwright tests (separate workflow)
  load/         k6 smoke/load script
  compose.yml   local infrastructure and applications
doc/
  mkdocs.yml    MkDocs configuration
  requirements.txt
  content/      architecture, ADRs, stories, QA evidence and developer guides
docs/           PDF reports and presentations required by TQS
.github/        CI, docs publishing, PR policy, dependency updates
AGENTS.md       AI agent working agreement
CONTRIBUTING.md contribution and review checklist
```

## Quick start

Prerequisites: Java 21, Maven 3.9+, Node.js 22+, Python 3.12+, Docker and Docker Compose.

```bash
# Backend: unit tests and the integration-test phase
cd app/backend && mvn -B clean verify

# Frontend
cd ../frontend && npm install && npm run build

# Docs, from repository root
python -m pip install -r doc/requirements.txt
mkdocs serve -f doc/mkdocs.yml
mkdocs build -f doc/mkdocs.yml --strict

# Optional local stack
docker compose -f app/compose.yml up --build
```

Backend status endpoint: `GET http://localhost:8080/api/v1/status`; health endpoint: `GET http://localhost:8080/actuator/health`. Local frontend: `http://localhost:3000/` when Compose is running.

## Quality and delivery

Pull requests must pass CI and receive human review. The strict docs check and backend/frontend checks are provided; protected-branch rules, deployment credentials, SonarQube, Jira/Xray and real staging/production CD **require project-owner setup and are not yet verified**. See [CI/CD setup](doc/content/development/ci.md) and [QA evidence](doc/content/qa/index.md).

TQS 2026/27 — Universidade de Aveiro. Fictional organizations and synthetic development data only.
