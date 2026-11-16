# Developer setup

Use Java 21, Maven 3.9+, Node 22+, Python 3.12 and Docker.

| Component | Command |
| --- | --- |
| Backend unit + integration phase | `cd app/backend && mvn -B clean verify` |
| Frontend build | `cd app/frontend && npm install && npm run build` |
| Strict docs | `python -m pip install -r doc/requirements.txt && mkdocs build -f doc/mkdocs.yml --strict` |
| Local stack | `docker compose -f app/compose.yml up --build` |
| E2E (separate) | `cd app/e2e && npm install && npx playwright test` |

Only the backend status/health endpoints, the web placeholder and telemetry **publishing** exist in the skeleton. Real business features and telemetry consumption are future tasks.
