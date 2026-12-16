> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# WW-85 concurrency, isolation and failure-injection design

Rules for every case. Assertions run on **committed** data read by a separate connection after all threads joined (never from a response). Threads are released from one `CountDownLatch` after each has built its request, so contention is real. Fixed seed for any random choice; the seed and every counterexample are printed. A case runs 20 rounds with fresh data per round (unique `WW-TEST-85nn` e-mails and domains) and passes only if all 20 pass; one failing round is a defect, not flakiness. No sleeps: waiting uses the latch, a bounded `Future.get`, or polling a committed row with a 10 s ceiling. Fake identity provider and fake mail sink record every call, with a per-call fault switch. The clock is injected. The database user is not a superuser and does not bypass row-level security.

## Concurrency

| Id | Scenario tag | Setup | Attempts and synchronisation | Invariants on committed data | Expected counts |
|---|---|---|---|---|---|
| C1 | ac1 "Two simultaneous registrations" (@pending_po) | `a.example` owned by Org-A; `ana@a.example` has no account and no invitation | 10 threads, 10 identical requests, one latch; run also with 10 addresses differing only by case and trailing space | One PENDING invitation per normalized address; account rows 0 until the link is used; every answer equal | invitation rows 1; IdP invitations 1; mails 1; answers identical (10 of 10) |
| C2 | ac1 "Same domain at the same time" | Org-A, Org-B, no owner of `race.example` | 2 requests (PUT domains of A and of B), also a variant with `Race.Example` vs `race.example` and one with IDN vs punycode forms | The normalized domain has at most one owner row (database constraint, not application check) | successes 1; 409 DOMAIN_TAKEN 1; owner rows 1 |
| C3 | ac1 "Invitation and registration for one address" (@pending_afonso) | `a.example` owned by Org-A | Thread 1: Client Manager invites `ana@a.example` as EMPLOYEE; thread 2: registration of the same address; both orders forced by two latches in separate rounds | One PENDING invitation; whichever wins, the loser changes nothing; no account created from the loser | invitations 1; mails 1; IdP invitations 1 |
| C4 | ac5 "Concurrent first requests bind once" | PENDING invitation for `ana@a.example` | 8 simultaneous first requests with tokens of one identity (cookie and bearer mixed) | One membership row per (account, organization, role); one account; invitation consumed once | memberships 1; accounts 1; all 8 answers carry role EMPLOYEE |
| C5 | ac5 "Race with deactivation" (@needs_WW-86) | Active account with a session; a request stream of N=200 reads | Thread A deactivates and records the commit instant `t` (read from the database, not the clock); thread B sends requests and records the time each one started and its answer | Linearizability: no request that **started after `t`** succeeds; requests that started before `t` may succeed | 0 successes after `t`; checked for session and bearer |
| C6 | ac1 invitation expiry | PENDING invitation expiring at `T`; clock injected | Replace-expired call races the use of the old link at `T+1s` | Exactly one of: old link used (invitation consumed, new one refused as conflict) or old link refused (new one pending). Never both usable | usable links at the end: 1 |
| C7 | ac1 domain removal | `a.example` owned by Org-A; `ana@a.example` has a PENDING domain invitation | Thread 1 removes the domain; thread 2 uses the link | After both finish: a membership exists only if the link was committed before the removal; no PENDING domain invitation of `a.example` remains | memberships 0 or 1 consistent with commit order; pending 0 |
| C8 | ac3 CSRF vs sign-out | Cookie session | 5 mutations race with a sign-out | Every mutation that committed carried a valid token and a valid session at its start; none succeeds after sign-out returns | mutations after sign-out success 0 |
| C9 | ac2 session id | Anonymous cookie `S1` | 5 parallel callback completions with the same code | At most one session issued; the others fail | sessions 1 |

## Failure injection and idempotency

| Id | Fault | When | Expected committed state | Retry |
|---|---|---|---|---|
| F1 | IdP unreachable | during domain registration, before the IdP call | no invitation row; answer equal to the success answer; failure counted | later request succeeds |
| F2 | IdP creates the invitation, response lost (timeout) | after IdP create | no local row; IdP invitation withdrawn by name | later request succeeds, one IdP invitation |
| F3 | Mail refused | after IdP create | local row withdrawn, IdP invitation withdrawn | later request succeeds |
| F4 | Database commit fails after mail sent | after mail | IdP invitation withdrawn; the mail that was sent leads to a dead link | later request succeeds |
| F5 | Application killed between local commit and mail | restart | invitation PENDING with no mail: the person can ask again after the cooldown (cooldown value pending, W85-Q8); no duplicate account | one PENDING invitation |
| F6 | Registration request retried 5 times by a client that got no answer | any | same as one request (idempotent by normalized address) | - |
| F7 | IdP down at sign-in callback for a deactivated account | callback | no session issued (fail closed) | - |
| F8 | Membership lookup throws at the role gate | any protected request | 401 or 403, never an authorized request | - |

Existing coverage by name: F2 `aLostResponseToTheAuthentikCreateCallStillWithdrawsTheInvitationByName`, F3 `aMailFailureWithdrawsTheAuthentikInvitation...`, F4 `aLocalRollbackAfterTheMailWasSentStillWithdraws...` and `aCommittedInvitationIsNeverWithdrawn` (invitation path, not the domain path); C4 `concurrentFirstRequestsOfTheSameIdentityBothGetTheMembership` (2 requests); C6 `expiredInvitationsAreDeletedInAuthentikOnlyAfterTheRevocationCommits` is related. All others: gap.

## Isolation cases (cross-tenant and cross-user)

| Id | Case | Method | Invariant |
|---|---|---|---|
| I1 | Same call, other tenant | For every tenant-owned route R and every id kind (A's, B's, unknown, unallocated): compare the answers of a B caller | A's id and unknown id are indistinguishable (status, code, body, headers except date/request id) |
| I2 | Forgotten filter | Native `SELECT *` and `UPDATE` on each tenant table under scope A, scope none, operator | A sees only A; none sees nothing and writes nothing; cross-write refused |
| I3 | Pooled connection | Run request of A, then scope-less request on the same physical connection (pool of 1) | No residual scope |
| I4 | Two scopes in parallel | 20 threads alternate A and B callers on the same routes | Every response contains only the caller's rows (check each id) |
| I5 | Cross-user in one organization | Employee of A reads `/me` and any personal route of a colleague | Only own data; no colleague id works (booking stories add their routes) |
| I6 | Role vs tenant order | Employee of A asks for B's vehicle | 403 (role first), same body as for A's vehicle and for an unknown id |
| I7 | Domain lookup | Registration of an allocated domain, then search logs, metrics, mail and response for the organization name and id | No occurrence outside the invitation e-mail to the invitee |
| I8 | Invitation of another organization | B calls every invitation route with A's invitation id and with an unknown one | Equal answers; B's pending-invitation conflict does not mention A (finding F-09) |
| I9 | Identity tables | I2 for `account`, `membership`, `invitation`, `department`, `organization`, `organization_domain` | Only when the stack provides them; WW-85 owns the `organization_domain` row |
| I10 | Deactivated account and tenant | A deactivated person of A signs in | No scope at all, not even an empty-but-valid one that could be used for writes |

## Idempotency, retry and restart summary

Registration is idempotent by normalized address (F6, C1). The invitation use is idempotent for the same identity and refused for another (C4 and "link works once"). A restart never creates an account by itself (F5). Sign-out is idempotent (second sign-out with the old cookie answers 401, not 500).

## Flakiness control

Time is injected and never slept. Counts are exact because the fixtures are unique per round. Network timeouts of fakes are 2 s with a hard failure, never a retry that could hide a duplicate. A race harness failing once is reported with its seed and the order of events, and is not re-run until green.
