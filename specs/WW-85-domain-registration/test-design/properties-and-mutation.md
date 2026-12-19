> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# WW-85 properties, metamorphic relations, stateful model and mutation targets

## Properties (jqwik; generators described, class names not assumed)

| Id | Statement | Generator |
|---|---|---|
| P1 | For any generated address and any allocation table: the domain the system compares equals the lower-case IDNA ASCII form of the substring after the single `@` of a well-formed address; a match happens iff that string equals an allocated normalized domain. | Local parts and domains from ASCII, Latin-1 accents, Cyrillic/Greek look-alikes, case mixes, spaces, trailing dots, 0 to 3 `@`, quotes; length 1 to 300 |
| P2 | Idempotent normalization: normalize(normalize(x)) = normalize(x), and two addresses that normalize equal produce equal outcomes. | same |
| P3 | A domain-registered account never holds a role other than the proposed one, and never more than one membership, in any sequence of registrations, invitations and sign-ins (SC-002: at least 100 cases). | Sequences of events over 3 organizations, 5 addresses |
| P4 | Total order of refusal: for any route R, caller kind K and credential C, the status is a function of (authentication state, role set, tenant relation, CSRF state) in the order 401, 403, 404 (tenant), 4xx (validation), 2xx. Swapping an invalid body for a valid body never changes a 401 or 403 into something else. | Cartesian over routes (from the registry) and callers |
| P5 | Tenant: for any generated set of tenant rows and any caller scope, every row a read returns belongs to the scope, and the result of a query with the filter removed equals the result with it. | rows over 3 organizations, 4 tables |
| P6 | No path-variant request of an anonymous caller returns 200 for a route whose plain form is not public. | The ten path rewrites of ac3 applied to every route |
| P7 | Every answer to a registration request for any well-formed body with Switch On and Throttle Under is byte-equal apart from the permitted headers. | Combinations of the PICT model |

## Metamorphic relations

| Id | Relation |
|---|---|
| M1 | Replacing an other-organization id by an unknown id leaves the whole response unchanged (apart from instance and request id). |
| M2 | Changing the case or padding of the e-mail in a registration request does not change the outcome. |
| M3 | Switching the authentication mode (cookie with valid CSRF vs bearer) for the same person does not change any status, body or data scope. |
| M4 | Adding an unrelated organization with its own data does not change what any caller sees in the first two. |
| M5 | Raising a person's role set (adding a role) never turns a 2xx into a 4xx on a route; removing it never turns a 4xx into a 2xx on that route. |
| M6 | Time: moving the clock forward with no requests never extends a session; a session that was refused is never accepted later. |

## Stateful (model-based) sketch

State: accounts (none, invited, active, deactivated), invitations (none, pending, used, expired), domains (owner or none), sessions per account (none, live, expired). Commands: invite, register-by-domain, activate, sign-in, request, deactivate, reactivate, revoke membership, allocate domain, remove domain, advance clock. Invariants after every command: one organization per account; at most one pending invitation per address; a domain has at most one owner; an account holds only roles it was explicitly given; a deactivated account holds no authority; a session of an expired or revoked principal has no authority; no response to a B caller depends on A data. Shrinking prints the shortest sequence.

## PICT

`registration-eligibility.pict` has 8 parameters and 6 constraints. Generate at strength 2 for the regular run and at strength 3 for the risk set (`AddressForm`, `DomainState`, `Account`, `Invitation`). Retain the model, the generated cases and the results as evidence (QA Manual: PICT). The oracle rule is in the file header and does not depend on any code.

## Mutation targets (PIT, by rule)

A surviving mutant in any of these means a test is missing:

1. The comparison that decides eligibility (equality, case folding, trailing-dot handling, the `@` split): flip, drop the lower-casing, accept a suffix.
2. The role assigned to a domain-registered person: change the constant, take the role from the request.
3. The 72-hour boundary: `<` versus `<=`, off by one in either direction (the boundary instant itself is an open question, so a mutant there may be equivalent).
4. The idle-timeout comparison and the absolute-age comparison.
5. The order of checks: authentication before authorization, authorization before tenant, CSRF before role.
6. The default-deny final rule: remove it, or change denyAll to permitAll.
7. Each per-route role set in the route table: remove one role, add one role.
8. The tenant filter and the check that a request's organization equals the caller's organization.
9. The "deactivated means no authority" condition at the role gate and at the callback.
10. The compensation after IdP or mail failure (withdraw is skipped).
11. The bearer/browser chain selector.
12. The CSRF exemption: widen it to another path.
