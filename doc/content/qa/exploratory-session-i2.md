# Exploratory session I2: isolated environment

Isolated stack for the human exploratory charter (quality manual §5.6). It is a separate Compose project (`ww-explore-e2e`), with its own volumes, secrets and ports: the development stack (3000) and the CI Playwright stack are untouched. Data is synthetic. Rebuilt on 2026-11-26 from branch `WW-25-i2-core-integration`, commit `81da0bb` (PR #43 with the architectural alignment merged). The volumes were recreated: the backend now connects as a non-superuser database role so that row-level security applies, and that role is created only on a fresh volume.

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

1. Sign in as `ines.duarte`: register vehicles (valid, duplicate identifier including a different letter case, missing `model`, invalid type), edit, list; new vehicles show `active=false`; try two browser tabs editing the same vehicle (version conflict; `version` is now mandatory on edit).
2. Sign in as `rui.tavares` and `sofia.lima`: each must see only their organization; open a vehicle id of the other organization by URL (expect not found).
3. Watch simulator telemetry update the latest state; trigger the fault path and check the vehicle moves to maintenance.
4. Sign in as `ex.employee` (must fail), recover a password through Mailpit, invite a user as `platform.admin`.
5. Record findings as Jira bugs or Gherkin scenarios; this page is not evidence until a human signs the session notes.

Also check: sign-in uses an HttpOnly session cookie (no token and no script-readable cookie; DevTools, Application tab), a mutating call without the `X-XSRF-TOKEN` header (token from `GET /api/v1/csrf`) is refused, errors come as `application/problem+json`, and the API contract is at <http://localhost:8180/v3/api-docs>.

Known gaps to ignore or confirm: new vehicles are `AVAILABLE` and `active=false` but no activation operation exists yet, the identifier rule (case-insensitive), mandatory version and fault-code table are proposals awaiting PO confirmation ([vehicle contract](../requirements/vehicle-contract.md)), no booking exists, no hub model, telemetry staleness is not shown ([divergences](../requirements/po-divergences.md)).

## Session record (draft for human signature, 2026-11-27)

This section records what is known; it is **not** a completed charter and not evidence until a person signs it.

| Item | Status |
|---|---|
| Tester | The human reviewer of PR #43 (name and signature to be added by them) |
| Reported outcome | The reviewer exercised the application and reported it working |
| Exact commit tested | **Not confirmed.** The environment above was rebuilt from `81da0bb` on 2026-11-26; the reviewed head was `255f485` |
| Scenarios executed | **Not confirmed.** The 45-minute charter above is *not* recorded as executed; no per-step result exists |
| Findings | None reported to the author. Anything found must become a Jira bug or a Gherkin scenario |
| Environment | Isolated stack `ww-explore-e2e`, synthetic data |

To complete the evidence a person should: confirm the commit (`git rev-parse HEAD` of the running build), tick which charter steps they ran with the result, list findings, and sign with the date.
