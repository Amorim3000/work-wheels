> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Implementation Plan: WW-85

**Spec**: [spec.md](spec.md). **Base**: origin/main 20e7711; stack refs in [handoff.md](handoff.md).

## Scope after the PO decisions

Two parts are built: (1) the tests that prove the six criteria and (2) the refusal of a deactivated account at sign-in. Part (3), registration by e-mail domain, is out of the MVP (PO, 2026-12-14). These sections describe part (3) only and are **not built**: "Request flow and transactions", the registration and allocation rows of "Locks", "Failure behaviour" (except sign-in), "Migration plan", "Observability", the registration route in "Security", and the feature switch in "Rollout". There is no new table, migration, route, switch or CSRF exemption.

**Base used:** `origin/main` 20e7711 (from the specification commits) + `WW-86-account-admin` 7fdcc89 (PR #112, which carries #111, #120 and #110) + `WW-22-departments` 8e96350 (the newer head of #110, a lock-order fix). The newer head of #111 only merges `main` into the stack and conflicts with it; that merge belongs to its owner.

## Summary

As planned before the PO decisions; part (3) was then left out. Three additions to code that exists, in this order: (1) tests that close the 401/403/404/CSRF/session gaps and the Cucumber set tagged `@REQ_WW-85` (no production code); (2) refusal of a deactivated account at sign-in (small, needs a read from WW-86's account table); (3) registration by e-mail domain (new data, one service, one public route, reusing the invitation machinery).

## Architecture inside the modular monolith

| Module | Package | Content | Label |
| --- | --- | --- | --- |
| `organization` | `domain` | `EmailAddress` (normalization and validation, pure), `RegistrationPolicy` (decides eligible or not from facts: domain owner, account exists, pending invitation), no Spring/JPA | Proposed |
| `organization` | `application` | `RegistrationService` (queue consumer: system-scope lookup, creates the DOMAIN invitation reusing the compensation of `InvitationService`), `RegistrationQueue` (bounded, in process), `EmailDomainService` (allocate and remove domains) | Proposed |
| `organization` | `adapter/web` | `RegistrationController` (`POST /api/v1/registrations`), domain management routes (contract with WW-13) | Proposed |
| `organization` | `adapter/persistence` | JDBC for `organization_domain` and the new invitation source | Proposed |
| `organization` | `api` | `MembershipService.isDeactivated(subject)` (abstract, **no default**: a default `false` would let a deactivated account in) | Proposed, Developer contract with WW-86 |
| `iam` | | `BrowserSecurityConfiguration` success handler calls `isDeactivated`; `SecurityConfiguration.routes()` gets the registration rule | Proposed |

`iam` depends only on `organization.api` (as today). The registration code lives in `organization` because it writes `invitation` and reads `organization`; `iam` never reads those tables. The constitution rule "no Spring in domain" is kept by putting `EmailAddress` and `RegistrationPolicy` in `domain`. Reuse, not duplication: `InvitationService` already contains the create-invitation-in-Authentik-with-compensation sequence (`:71-122`); the plan extracts the Authentik create and compensation helpers into package-private methods used by both `invite()` and `RegistrationService` rather than copying them. Constraint: no behaviour change for existing invitations (the existing `ProvisioningIT` tests stay green and unchanged).

## Request flow and transactions

Constant work on the request thread (`RegistrationController`): parse the body (size, fields), syntax-check and normalize the e-mail, apply source/queue throttles, put one item on a bounded in-process queue, answer the neutral 202. Every well-formed request is enqueued, including malformed e-mails and unknown domains, so latency does not depend on eligibility (SC-001 has a planned timing test: identity-provider stub delayed 2 s, latency unchanged). **Only** source throttle and full queue return 429 `TOO_MANY_REQUESTS`; per-address / per-domain / per-org caps run in the worker (or post-enqueue) and **always return neutral 202** (never leak eligibility). No identity-provider, mail or eligibility work runs on the request thread.

Worker (`RegistrationService.register(rawEmail, name)`), system scope (the lookup runs before any tenant; XD-16), **no database transaction held across a remote call**:

1. Normalize again; refuse malformed as "not eligible".
2. Short system-scope read of `organization_domain` by exact domain, own transaction, closed. Not found: stop. (This read is only a fast exit; the decisive check is in step 4.)
3. `authentik.userExists(email)` and local check (`account.email`, any status; stack V15/V18): exists: stop. (Remote call, no transaction open.)
4. Short Tx A (system scope): lock `organization` (`FOR KEY SHARE`) then `organization_domain WHERE domain = ? FOR KEY SHARE`; no row: stop. Call `retireExpired(email)` (so expired `PENDING` rows do not permanently block registration on `uq_invitation_pending_email`); check no active `PENDING` invitation and no `account` exists; insert `invitation` with pre-mail state `CREATING` (or commit `PENDING` only in Tx B after Step 5 succeeds — never commit `PENDING` with placeholder `authentik_invitation = id` before `createInvitation` + `mailer.send`, which would cause a 72h victim lockout on crash or let domain removal delete a placeholder UUID).
5. Outside any transaction: create the Authentik invitation (`ww-<id>`); re-check the domain row and `CREATING` row immediately before sending mail; send mail; then short Tx B: lock `organization FOR KEY SHARE` → `organization_domain FOR KEY SHARE` (if missing → compensate by deleting `ww-<id>` and revoking `CREATING`), `UPDATE invitation SET status = 'PENDING', authentik_invitation = :token WHERE id = :id AND status = 'CREATING'`. Stale `CREATING` rows (> 2 min) are retired by `retireExpired` and `ww-<id>` deleted. The compensation helpers of `InvitationService` (`deterministic name ww-<id>`, `deleteInvitationNamed`) are reused; the transaction shape is not (`invite()` keeps its single transaction, unchanged). This difference is a design point to agree with Afonso (W85-Q13).
6. Any `RestClientException` or `MailException`: revoke the local row in a short transaction, delete the Authentik invitation by name, log and count the failure. The caller already has its 202 (W85-Q6).

Residual, accepted for the first version (PO, W85-Q6): items on the queue are lost on a restart; the person repeats the request.

Limits (values Proposed, PO, W85-Q8):

- Throttle key per address: lower-case domain + local part cut at the first `+`; `victim+1@a.example` and `victim+2@a.example` share one key. The invitation and the mail go to the address as entered.
- Per-domain mails per hour and PENDING DOMAIN invitations per organization (caps; reaching one is silent, counted as `throttled`).
- Source key: the client address as forwarded by the trusted reverse proxy only (ADR 0015); never a client-supplied header. **Gap verified in `origin/WW-91-integration-base`:** `bff_proxy.conf:4` uses `$proxy_add_x_forwarded_for` and `application.yml:1-4` has no `server.forward-headers-strategy: native` / Tomcat `RemoteIpValve` internal-proxies config, and `nginx.conf` has no `limit_req`. Configure `forward-headers-strategy: native` + trusted proxies (or overwrite `X-Forwarded-For $remote_addr` at edge Nginx) with Nuno per ADR 0015; bound all in-process throttle maps with TTL + `maximumSize` (Caffeine/LRU) to prevent OOM DoS.
- No revoke-and-replace: while a PENDING DOMAIN invitation for the address is inside its 72 h validity, a repeat creates nothing (neutral 202). The same link is resent only if it is retrievable without creating a new invitation; otherwise the person waits for expiry or asks the Client Manager to invite. This stops anyone invalidating a victim's link.
- The limiter component is shared with the per-subject limits on the payment routes of WW-87 (`POST /bookings/{id}/trip`, `POST /trips`, 429 + `Retry-After`); whichever story merges first builds it in `api`.

Binding at first sign-in is unchanged: `ProvisionedJwtConverter.invitation` → `JdbcMembershipService.bind` (stack `:170-230`): lock account, consume invitation with one UPDATE, `ensureAccount`, insert membership. The stack trigger `membership_account_rules` (V17) rejects a wrong role/organization pairing, so the database backs FR-006.

Domain allocation (`EmailDomainService`): Fleet Manager only. Transaction: lock `organization` (`FOR NO KEY UPDATE`), insert into `organization_domain` (PK conflict → `409 DOMAIN_TAKEN` only to the operator, who sees all organizations), deny list check first (`422 VALIDATION_FAILED` field `domain`). Removal: lock `organization` (`FOR NO KEY UPDATE`, which serializes concurrent domain mutations and conflicts with `lockQuota`'s `FOR SHARE`, while **never** deadlocking with `INSERT invitation` / `INSERT membership` implicit FK `FOR KEY SHARE` — reproduced as `40P01` in PostgreSQL 18 spike when `FOR UPDATE` was used), then `organization_domain` (`FOR UPDATE`), revoke PENDING DOMAIN invitations of that domain, delete the domain, after commit delete their Authentik invitations (as `retireExpired` does).

### Locks (XD-17, real implementations)

Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. This story's operations:

| Operation | Locks, in order | Real implementation |
| --- | --- | --- |
| Bind invitation (existing) | `account` row `FOR UPDATE` (`lockedStatus`), `invitation` row (UPDATE), `membership` insert (trigger updates `account`) | stack `JdbcMembershipService.java:178-229, 299-304` |
| Provision ADMIN (existing) | `account` `FOR UPDATE OF a` | stack `:254-283` |
| Registration worker | none on `account` (no row yet); `organization` `FOR KEY SHARE` → `organization_domain` `FOR KEY SHARE` in Tx A (`retireExpired` + `CREATING`) and Tx B (`PENDING` commit); avoids `40P01` deadlock with `INSERT invitation` implicit FK `FOR KEY SHARE` on `organization` | new |
| Allocate or remove domain | `organization` row `FOR NO KEY UPDATE` (never `FOR UPDATE`, preventing `40P01` with FK `FOR KEY SHARE`), then `organization_domain` row `FOR UPDATE`, then `invitation` | new, consistent with the order |
| Sign-in refusal check | none (read only of `account.status`) | new method |
| Deactivation (WW-86, consumed) | `account` exclusive first | `AccountAdministration.deactivate` |

Races to check: removal of a domain versus the registration worker (lookup, insert invitation, Authentik call, mail): serialized by the domain row lock above, and the re-checks before the Authentik call and before the mail close the window after the insert; deactivation versus first binding (already serialized by the account lock, `AccountConcurrencyIT`); removal of a domain versus binding of a DOMAIN invitation (binding consumes an invitation that removal revoked in the same transaction: the UPDATE sees REVOKED and affects zero rows).

## Deactivated sign-in (AC5)

On the OIDC callback (`BrowserSecurityConfiguration`, **before** `landing` and **outside** `recordProfile`'s `try/catch` — or in `OidcUserService` before `successfulAuthentication` saves `HttpSession`): read `isDeactivated(sub)` (system scope, one subject, read only; fail-closed on `DataAccessException`). If true or on repository error: explicitly `request.getSession(false)?.invalidate()`, `SecurityContextHolder.clearContext()`, expire `ww_session`, and send the browser through the identity provider's end-session endpoint back to `/login?error` (as built, after the independent review; `LoginPage` in `App.tsx` must render `?error` alert). Also move `ProvisionedSessionFilter` **before `CsrfFilter`** so expired >8h sessions on mutations return `401 UNAUTHENTICATED` rather than `403 CSRF_TOKEN_REQUIRED`. Decided: W85-Q9 option B. The filter order was already changed by #112 (7fdcc89).

## Failure behaviour

| Failure | Behaviour |
| --- | --- |
| Authentik down during registration | Local row revoked, Authentik invitation deleted by name, 202 already sent, metric `registration_delivery_failed` |
| Mail failure | Same (the invitation is withdrawn, as `MAIL_UNAVAILABLE` withdraws it today) |
| Restart with items on the queue | Items lost, nobody mailed; accepted residual, the person repeats (W85-Q6) |
| Queue full | 429 `TOO_MANY_REQUESTS`, metric `throttled` |
| Lost Authentik response | Cleanup by deterministic name `ww-<id>` (existing) |
| Database down | 5xx Problem Details `SERVICE_UNAVAILABLE`-style from the global handler (not eligibility-dependent) |
| Authentik down during sign-in | Authentik's own page, or `/login?error` when the code exchange fails; no session |
| Account status unreadable at the callback | The sign-in is refused, as for a deactivated account (fail closed) |

## Migration plan

One Flyway migration named "organization e-mail domains and invitation source": create `organization_domain` with RLS, add `invitation.source` with check. It reads no RLS-forced table, so no backfill is needed; if a backfill is ever added it must `SET LOCAL app.cross_organization = 'on'` (XD-20). The number is the first free on the composed tree (V22 today; WW-33 reaches V21) and must be re-checked at rebase. Test: Flyway upgrade IT on a populated V21 schema.

## Observability

Counters: `registration_requests_total{outcome}` where outcome is internal (`sent`, `not_eligible`, `exists`, `pending`, `failed`, `throttled`, `queue_full`) and never returned to the caller; log line per request without the e-mail (hash of the domain only). Alert on `failed` above a threshold, which is how the silent-failure choice of W85-Q6 is made safe.

## Security

Public route `POST /api/v1/registrations` added to `SecurityConfiguration.routes()` as `permitAll` for that method and path only, and only when `work-wheels.registration.enabled=true`; `anyRequest().denyAll()` stays. With the switch off the path is an unlisted route: anonymous 401, authenticated 403 (as `SecurityApiTest.unlistedEndpointsAreDeniedByDefault`), not 404. A request carrying an invalid `Authorization: Bearer` header is handled by the bearer chain and answered 401 (clients must not send tokens to this route). CSRF exemption for this one path only (research R8). Request body limited (size and fields), content type JSON, no reflection of input in the response. No secrets are added. The deny list and the throttle values are configuration. ZAP baseline against the route is optional per Jira.

## Rollout and implementation order

Position: before WW-30 only in the sense that WW-30 needs the account-status contract from WW-86, not anything from this story. Suggested order inside WW-85: 1 matrix tests and route-coverage test (no production code, can start now); 2 deactivated sign-in (after W85-Q9 and the WW-86 `isDeactivated` contract); 3 domain registration (after W85-Q1 to Q5, W85-Q12 and security review). Feature switch `work-wheels.registration.enabled` default `false` until the PO accepts the rules: with it off the route does not exist (see Security).

## Risks

| Risk | Mitigation |
| --- | --- |
| Rules invented without approval | Everything Proposed; switch off by default; spec lists owners |
| Mail abuse to client staff | Throttle key without `+tag`, per-domain and per-organization caps, source key from the trusted proxy, no revoke-and-replace, mail only for allocated domains |
| Timing reveals eligibility, or a slow identity provider exhausts the pool | Constant work on the request thread; worker holds no transaction across a remote call |
| Allocated domain not owned by the client, or re-registered later | No proof exists; PO decision W85-Q17 (options: Client Manager confirmation, DNS TXT proof, expiry and re-confirmation); the deny list is a partial control only |
| Former employee keeps access | Out of scope; the Client Manager or Admin deactivates (WW-86); recorded limitation |
| Shared files changed by #110, #112, #120 and this story (`SecurityConfiguration`, `BrowserSecurityConfiguration`, `JdbcMembershipService`, `ProvisionedSessionFilter`) | Small additive edits, rebase late, tell the owners (W85-Q13) |
| JDK IDN is IDNA 2003 | ASCII-only fallback (research R4) |
| Identity tables lack RLS on `main` until V16 merges | Domain table is born with RLS; invitation tests run on the stack |

## Constitution check

QA process: Gherkin ACs, unit tests for domain logic (`EmailAddress`, `RegistrationPolicy`), integration tests for adapters: planned. Domain isolation: domain package free of Spring/JPA; modules cross only through `api`. Scope: only the missing capabilities; nothing invented for other domains. Testing integrity: oracles written independently in `test-design/`, assertions never weakened. Secrets: none; synthetic domains `*.example`. Result: passes for the design; recheck after implementation. Not an approval.
