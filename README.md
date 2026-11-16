# Work Wheels — Fleet-as-a-Service for corporate service pools

[![CI](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml/badge.svg)](https://github.com/Amorim3000/work-wheels/actions/workflows/ci.yml)

## 1. Project abstract

**Work Wheels** is a light-mobility fleet-as-a-service platform. A specialised operator supplies
e-bikes / cargo e-bikes and managed services (maintenance, battery management, relocation) to a large
institutional client under SLAs. Concretisation: **Service pools** — the client's staff book vehicles for
work trips; the client defines departments and per-department quotas, and the platform handles
overlapping bookings, telemetry-driven vehicle state and maintenance tickets.

(TQS 2026/27, Universidade de Aveiro. All company/institution names are fictional.)

## 2. Project team

| Name | Role |
|------|------|
| Afonso Santos | Team Coordinator |
| Afonso Santos | Product Owner |
| Nuno Costa | QA Engineer |
| Francisco Correia | DevOps Master |

(All members are also developers.)

## 3. Project bookmarks

- [Jira backlog](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog)
- Xray / test dashboard: <link>
- Documentation space: <link>
- API documentation (OpenAPI): <link>
- Static analysis dashboard (SonarQube): <link>
- Observability dashboard (Grafana): <link>
- Deployed application: <link>
- Related repositories: none (monorepo)

## Repository layout

```
README.md          this file
AGENTS.md          agent instructions (AI2)
CONTRIBUTING.md    code style + review checklist (Q5)
.github/           CI workflows, pull request template
docs/              reports (PDF) and presentation
backend/           Spring Boot (Java 21) — REST API
simulator/         fleet telemetry simulator (own container)
frontend/          web UI
e2e/               end-to-end tests (Playwright/Selenium)
docker-compose.yml production-like environment (D3)
```

## Quick start

```bash
docker compose up -d      # database, broker, simulator
cd backend && mvn verify  # unit + integration tests
```
