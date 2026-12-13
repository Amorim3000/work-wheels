> Status: Draft / Pending independent approval; approver: none. Nothing below has been run. It is how a reviewer validates the feature once implemented.

# Quickstart: validating WW-85 end to end (after implementation)

Prerequisites: the composed stack (see [handoff.md](handoff.md)), Authentik 2026.11 and a local mail catcher from `app/compose.yml`, synthetic domains only (`a.example`, `b.example`).

1. Start the stack with `make` targets from CONTRIBUTING.md; sign in as the Fleet Manager persona.
2. Allocate `a.example` to client organization A (`PUT /api/v1/organizations/{id}/email-domains`). Expected: 200. Repeat for B with the same domain: 409 `DOMAIN_TAKEN`. As the Client Manager of B read A's domains: 404.
3. Anonymous `POST /api/v1/registrations` for `ana@a.example`, then for `bob@unknown.example`. Expected: both 202 with the same body; the catcher holds one mail, for Ana.
4. Open Ana's link, set a password, sign in. Expected: lands on `/app/employee`, organization A, default department; `GET /api/v1/me` shows EMPLOYEE only.
5. Repeat step 3 for Ana again and for an e-mail with a pending invitation. Expected: 202, no new mail.
6. As Admin deactivate Ana (WW-86). Expected: her old session and any bearer token get 403 (or 401 after expiry); a new sign-in attempt ends on `/login?error` with no session cookie (W85-Q9 option B).
7. Run the matrix: `make test`, `make integration`; the Cucumber tag `@REQ_WW-85`; Playwright specs `login`, `invitations`, `session`, `authorization`, `bff`.
8. Wait for or force the idle timeout: the next call is 401 and the SPA shows sign-in.
9. With two browser profiles for organizations A and B, ask B for an id of A on each id-bearing route: 404 with the same body as a missing id (invitations: the status chosen in W85-Q11).

Expected outcomes are stated by the spec; the test designer's oracles in `test-design/` are authoritative once written.
