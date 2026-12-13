> Status: Draft / Pending independent approval; approver: none. The domain-registration design depends on PO answers W85-Q1 to W85-Q5; nothing below may be built before them and before approval of spec and plan (QA Manual §2.3).

# Implementation Plan: WW-85

**Spec**: [spec.md](spec.md). **Base**: origin/main 20e7711; stack refs in [handoff.md](handoff.md).

## Summary

Three additions to code that exists, in this order: (1) tests that close the 401/403/404/CSRF/session gaps and the Cucumber set tagged `@REQ_WW-85` (no production code); (2) refusal of a deactivated account at sign-in (small, needs a read from WW-86's account table); (3) registration by e-mail domain (new data, one service, one public route, reusing the invitation machinery).

## Architecture inside the modular monolith

| Module | Package | Content | Label |
| --- | --- | --- | --- |
| `organization` | `domain` | `EmailAddress` (normalization and validation, pure), `RegistrationPolicy` (decides eligible or not from facts: domain owner, account exists, pending invitation), no Spring/JPA | Proposed |
| `organization` | `application` | `RegistrationService` (queue consumer: system-scope lookup, creates the DOMAIN invitation reusing the compensation of `InvitationService`), `RegistrationQueue` (bounded, in process), `EmailDomainService` (allocate and remove domains) | Proposed |
| `organization` | `adapter/web` | `RegistrationController` (`POST /api/v1/registrations`), domain management routes (contract with WW-13) | Proposed |
| `organization` | `adapter/persistence` | JDBC for `organization_domain` and the new invitation source | Proposed |
| `organization` | `api` | `MembershipService.isDeactivated(subject)` (default `false`) | Proposed, Developer contract with WW-86 |
| `iam` | | `BrowserSecurityConfiguration` success handler calls `isDeactivated`; `SecurityConfiguration.routes()` gets the registration rule | Proposed |

`iam` depends only on `organization.api` (as today). The registration code lives in `organization` because it writes `invitation` and reads `organization`; `iam` never reads those tables. The constitution rule "no Spring in domain" is kept by putting `EmailAddress` and `RegistrationPolicy` in `domain`. Reuse, not duplication: `InvitationService` already contains the create-invitation-in-Authentik-with-compensation sequence (`:71-122`); the plan extracts the Authentik create and compensation helpers into package-private methods used by both `invite()` and `RegistrationService` rather than copying them. Constraint: no behaviour change for existing invitations (the existing `ProvisioningIT` tests stay green and unchanged).

## Request flow and transactions

Constant work on the request thread (`RegistrationController`): parse the body (size, fields), syntax-check and normalize the e-mail, apply the throttles, put one item on a bounded in-process queue, answer the neutral 202. Every well-formed request is enqueued, including malformed e-mails and unknown domains, so latency does not depend on eligibility (SC-001 has a planned timing test: identity-provider stub delayed 2 s, latency unchanged). Queue full: 429 `TOO_MANY_REQUESTS` (a statement about load, not eligibility). No identity-provider, mail or eligibility work runs on the request thread.

Worker (`RegistrationService.register(rawEmail, name)`), system scope (the lookup runs before any tenant; XD-16), **no database transaction held across a remote call**:

1. Normalize again; refuse malformed as "not eligible".
2. Short system-scope read of `organization_domain` by exact domain, own transaction, closed. Not found: stop. (This read is only a fast exit; the decisive check is in step 4.)
3. `authentik.userExists(email)` and local check (`account.email`, any status; stack V15/V18): exists: stop. (Remote call, no transaction open.)
4. Short transaction: `SELECT ... FROM organization_domain WHERE domain = ? FOR KEY SHARE` (or `FOR SHARE`); no row: stop. In the same transaction `INSERT invitation (source DOMAIN, EMPLOYEE, org, default dept, invited_by 'system:domain-registration', PENDING, expires_at +72 h)`, commit. Domain removal takes `FOR UPDATE` on the same row first, so the two serialize: either the invitation is inserted before the removal (and the removal revokes it) or the worker finds no row and stops. On `DuplicateKeyException` (a pending invitation exists, or a concurrent request won): stop. This also gives precedence to an explicit invitation (W85-Q5).
5. Outside any transaction: re-check the domain row and that the invitation is still PENDING (short read) immediately before the Authentik call and again before sending the mail; if the domain vanished or the invitation was revoked, compensate (revoke the local row if still PENDING, delete the Authentik invitation by name) and send nothing. Then create the Authentik invitation, store `authentik_invitation` (short transaction), send the mail. The compensation helpers of `InvitationService` (`withdrawOnRollback`, deterministic name `ww-<id>`) are reused; the transaction shape is not (`invite()` keeps its single transaction, unchanged). This difference is a design point to agree with Afonso (W85-Q13).
6. Any `RestClientException` or `MailException`: revoke the local row in a short transaction, delete the Authentik invitation by name, log and count the failure. The caller already has its 202 (W85-Q6).

Residual, accepted for the first version (PO, W85-Q6): items on the queue are lost on a restart; the person repeats the request.

Limits (values Proposed, PO, W85-Q8):

- Throttle key per address: lower-case domain + local part cut at the first `+`; `victim+1@a.example` and `victim+2@a.example` share one key. The invitation and the mail go to the address as entered.
- Per-domain mails per hour and PENDING DOMAIN invitations per organization (caps; reaching one is silent, counted as `throttled`).
- Source key: the client address as forwarded by the trusted reverse proxy only (ADR 0015); never a client-supplied header. Mechanism (proxy limit or in-process limiter) to agree with Nuno; not verified which exists.
- No revoke-and-replace: while a PENDING DOMAIN invitation for the address is inside its 72 h validity, a repeat creates nothing (neutral 202). The same link is resent only if it is retrievable without creating a new invitation; otherwise the person waits for expiry or asks the Client Manager to invite. This stops anyone invalidating a victim's link.
- The limiter component is shared with the per-subject limits on the payment routes of WW-87 (`POST /bookings/{id}/trip`, `POST /trips`, 429 + `Retry-After`); whichever story merges first builds it in `api`.

Binding at first sign-in is unchanged: `ProvisionedJwtConverter.invitation` → `JdbcMembershipService.bind` (stack `:170-230`): lock account, consume invitation with one UPDATE, `ensureAccount`, insert membership. The stack trigger `membership_account_rules` (V17) rejects a wrong role/organization pairing, so the database backs FR-006.

Domain allocation (`EmailDomainService`): Fleet Manager only. Transaction: lock the `organization` row, insert into `organization_domain` (PK conflict → `409 DOMAIN_TAKEN` only to the operator, who sees all organizations), deny list check first (`422 VALIDATION_FAILED` field `domain`). Removal: lock `organization`, revoke PENDING DOMAIN invitations of that domain, delete the domain, after commit delete their Authentik invitations (as `retireExpired` does).

### Locks (XD-17, real implementations)

Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. This story's operations:

| Operation | Locks, in order | Real implementation |
| --- | --- | --- |
| Bind invitation (existing) | `account` row `FOR UPDATE` (`lockedStatus`), `invitation` row (UPDATE), `membership` insert (trigger updates `account`) | stack `JdbcMembershipService.java:178-229, 299-304` |
| Provision ADMIN (existing) | `account` `FOR UPDATE OF a` | stack `:254-283` |
| Registration worker | none on `account` (no row yet); `organization_domain` row `FOR KEY SHARE` in the transaction that inserts the invitation (a new leaf lock, taken after the `organization` lock in the global order; the worker holds no `organization` lock, so it takes the domain row alone); unique index on pending e-mail serializes duplicates; each transaction is short and none spans a remote call | new |
| Allocate or remove domain | `organization` row `FOR UPDATE`, then `organization_domain` row `FOR UPDATE` (before the delete and before revoking), then `invitation` | new, consistent with the order |
| Sign-in refusal check | none (read only of `account.status`) | new method |
| Deactivation (WW-86, consumed) | `account` exclusive first | `AccountAdministration.deactivate` |

Races to check: removal of a domain versus the registration worker (lookup, insert invitation, Authentik call, mail): serialized by the domain row lock above, and the re-checks before the Authentik call and before the mail close the window after the insert; deactivation versus first binding (already serialized by the account lock, `AccountConcurrencyIT`); removal of a domain versus binding of a DOMAIN invitation (binding consumes an invitation that removal revoked in the same transaction: the UPDATE sees REVOKED and affects zero rows).

## Deactivated sign-in (AC5)

On the OIDC success handler of the browser chain: read `isDeactivated(sub)` (system scope, one subject, read only). If true: invalidate the session, clear the security context, redirect to `/login?error`. The role gate stays as defence in depth. The session filter is not changed (WW-86 owns "no authority on next request"). Depends on W85-Q9; alternative A (no change) means this section is dropped and the AC5 test asserts "no authority".

## Failure behaviour

| Failure | Behaviour |
| --- | --- |
| Authentik down during registration | Local row revoked, Authentik invitation deleted by name, 202 already sent, metric `registration_delivery_failed` |
| Mail failure | Same (the invitation is withdrawn, as `MAIL_UNAVAILABLE` withdraws it today) |
| Restart with items on the queue | Items lost, nobody mailed; accepted residual, the person repeats (W85-Q6) |
| Queue full | 429 `TOO_MANY_REQUESTS`, metric `throttled` |
| Lost Authentik response | Cleanup by deterministic name `ww-<id>` (existing) |
| Database down | 5xx Problem Details `SERVICE_UNAVAILABLE`-style from the global handler (not eligibility-dependent) |
| Authentik down during sign-in | Authentik's own page; no local state |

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
