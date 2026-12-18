> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Quickstart: validating WW-85 end to end

Prerequisites: Docker, JDK 21+, Node 22+. This worktree has its own Compose project and ports (`app/.env`: project `ww-85`, offset 20). Synthetic people and addresses only.

1. `make test`, then `make integration`. The second runs the Cucumber features tagged `@REQ_WW-85` (`features/iam/`) and the integration tests on PostgreSQL.
2. `make up`, open `http://localhost:3020`, sign in as each persona (`make creds`). Expected: the role's own area and navigation.
3. As the client manager invite an employee, open the mail in Mailpit (`http://localhost:8045`), activate, sign in. Expected: EMPLOYEE in the same organization.
4. Deactivate that account in the database only, so that Authentik still accepts the password:
   `UPDATE account SET status = 'DEACTIVATED', deactivated_at = now() WHERE email = '<address>';`
   Expected: the open session gets 403 on its next call; a new sign-in with the right password ends on `/login?error` with a message, and `GET /api/v1/me` answers 401.
5. Session limits: start the backend with `WW_SESSION_TIMEOUT=1m`. After a minute without a request the next action shows "Your session has expired" and the sign-in page. `WW_SESSION_MAX_AGE` does the same for a session that stays busy.
6. `make e2e` runs the same checks in Playwright on an isolated stack, with both limits shortened for the two expiry tests only.
