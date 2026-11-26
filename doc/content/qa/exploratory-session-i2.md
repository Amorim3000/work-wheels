# Exploratory session I2: isolated environment

Isolated stack for the human exploratory charter (quality manual §5.6). It is a separate Compose project (`ww-explore-e2e`), with its own volumes, secrets and ports: the development stack (3000) and the CI Playwright stack are untouched. Data is synthetic. Built from branch `WW-25-i2-core-integration`, commit `00fc87c` (PR #43).

## Access

| Service | URL |
|---|---|
| Application | <http://localhost:3100> |
| API | <http://localhost:8180> |
| Authentik (identity provider) | <http://localhost:9100> |
| Mailpit (invitation and recovery e-mails) | <http://localhost:8125> |

Password for every account below: the value of `WW_DEMO_PASSWORD` in `app/.env.e2e` on the machine that runs the stack (generated at setup, git-ignored, never committed). The stack listens on localhost only; use an SSH tunnel to reach it from another computer.

| Account | Role | Organization |
|---|---|---|
| `ines.duarte` | FLEET_MANAGER | Work Wheels |
| `carlos.mendes` | TECHNICIAN | Work Wheels |
| `platform.admin` | ADMIN (no business data) | none |
| `rui.tavares` | CLIENT_MANAGER | Hospital da Ria |
| `marta.oliveira` | EMPLOYEE | Hospital da Ria |
| `sofia.lima` | CLIENT_MANAGER | Universidade de Aveiro |
| `tiago.reis` | EMPLOYEE | Universidade de Aveiro |
| `ex.employee` | deactivated: sign-in must fail | none |

## Commands

```bash
make up ENV=e2e BASE_PROJECT=ww-explore       # start (builds images, waits until healthy)
make smoke ENV=e2e BASE_PROJECT=ww-explore    # six endpoint checks
make creds ENV=e2e                            # prints usernames and the password
make reset ENV=e2e BASE_PROJECT=ww-explore    # DESTROYS the stack and its volumes
```

## Suggested 45-minute charter (US05 and telemetry)

1. Sign in as `ines.duarte`: register vehicles (valid, duplicate identifier, missing `model`, invalid type), edit, list; try two browser tabs editing the same vehicle (version conflict).
2. Sign in as `rui.tavares` and `sofia.lima`: each must see only their organization; open a vehicle id of the other organization by URL (expect not found).
3. Watch simulator telemetry update the latest state; trigger the fault path and check the vehicle moves to maintenance.
4. Sign in as `ex.employee` (must fail), recover a password through Mailpit, invite a user as `platform.admin`.
5. Record findings as Jira bugs or Gherkin scenarios; this page is not evidence until a human signs the session notes.

Known gaps to ignore or confirm: new vehicles are `AVAILABLE` (the product owner decision N8 says inactive until activated), no booking exists, no hub model, telemetry staleness is not shown ([divergences](../requirements/po-divergences.md)).
