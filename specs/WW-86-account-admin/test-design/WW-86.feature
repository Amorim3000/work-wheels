@REQ_WW-86
Feature: Account administration (US17)
  As the platform administrator
  I want to see invitations and accounts with their status, deactivate accounts and change roles
  So that only the right people can act, from their next request, and leavers stop holding vehicles and quota

  # Independent test design, 2026-12-11. Derived from specs/WW-86-account-admin/spec.md, contracts/admin-accounts.md,
  # data-model.md, WW-22 contracts/departments-api.md (shared refusal codes), the register review-decisions-i4.md
  # (XD-14, XD-15a/b/d, XD-16, XD-17, XD-18) and ADR 0014/0016/0018. Not derived from any implementation. Nothing has run.
  #
  # Tags: @REQ_WW-86 on the feature; on each scenario exactly one @TEST_pending and the stable AC id (@AC1..@AC6) or, for a
  # rule outside the Jira ACs, its id (@FR-012, @FR-025). @pending_po: the oracle follows the official rule; the proposal
  # and its oracle are in a comment. @depends_<x>: cannot run before <x> exists. @e2e: executed by Playwright, not by
  # Cucumber (QA Manual: web UI automation is not wired to Cucumber); kept here as the specification of the check.
  # When copied under app/backend/src/test/resources/features/, add @wip until implemented.
  #
  # Synthetic data. Organizations: "Org A" and "Org B" (client), "Work Wheels" (operator). People: "rui" (CLIENT_MANAGER, A),
  # "paula" (CLIENT_MANAGER + EMPLOYEE, A), "marta" (EMPLOYEE, A), "sofia" (CLIENT_MANAGER, B), "ines" (FLEET_MANAGER),
  # "carlos" (TECHNICIAN), "admin" (ADMIN only), "duo" (FLEET_MANAGER + ADMIN, the PR #108 multi-role seed).
  # The identity provider (Authentik admin API) is replaced by a WireMock stub in Cucumber; E-mail is read from Mailpit.
  # The clock is fixed unless a scenario sets it.

  Background:
    Given the seeded organizations and people of this feature exist with active accounts
    And the identity provider stub accepts every request

  # ---------------------------------------------------------------------------------------------------------------
  # AC1 — an invitation shows as pending; the list shows every status
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1
  Scenario: An admin invites a client manager and the list shows the invitation as pending
    Given I am signed in as "admin"
    When I invite "nova.gestora@example.test" as "CLIENT_MANAGER" of "Org A"
    Then the invitation is accepted for sending
    And an invitation e-mail to "nova.gestora@example.test" arrives
    When I list the accounts
    Then the list has exactly 1 entry for "nova.gestora@example.test"
    And that entry has kind "INVITATION", status "PENDING", roles "CLIENT_MANAGER" and organization "Org A"
    And no entry of kind "ACCOUNT" has the e-mail "nova.gestora@example.test"

  @TEST_pending @AC1
  Scenario Outline: An invitation is pending strictly before its expiry and expired from the expiry instant
    # data-model.md: Pending = expires_at > now; Expired = expires_at <= now. Validity 72 h.
    Given the clock is "2026-12-10T10:00:00Z"
    And an invitation for "late@example.test" as "EMPLOYEE" of "Org A" expires at "<expiresAt>"
    And I am signed in as "admin"
    When I list the accounts
    Then the entry for "late@example.test" has status "<status>"

    Examples:
      | expiresAt            | status  |
      | 2026-12-10T10:00:01Z | PENDING |
      | 2026-12-10T10:00:00Z | EXPIRED |
      | 2026-12-10T09:59:59Z | EXPIRED |

  @TEST_pending @AC1
  Scenario: An accepted invitation is listed only as its account; a revoked invitation is not listed
    Given "nova@example.test" was invited as "EMPLOYEE" of "Org A" and accepted the invitation
    And an invitation for "gone@example.test" has status "REVOKED"
    And I am signed in as "admin"
    When I list the accounts
    Then the list has exactly 1 entry for "nova@example.test", of kind "ACCOUNT" with status "ACTIVE"
    And the list has no entry for "gone@example.test"

  @TEST_pending @AC1
  Scenario: Each entry carries identity, organization, roles and status only
    Given "marta" has a future booking
    And I am signed in as "admin"
    When I list the accounts
    Then every entry has only fields from "kind, id, subject, email, name, roles, organizationId, organizationName, status, expiresAt"
    And the response does not mention any booking, trip, vehicle or department

  @TEST_pending @AC1
  Scenario: The list does not call the identity provider once per entry
    Given there is 1 account in "Org B"
    And I am signed in as "admin"
    When I list the accounts filtered to "Org B"
    And 29 more accounts are created in "Org B"
    And I list the accounts filtered to "Org B" again
    Then the number of identity-provider requests made by the second listing equals the number made by the first

  @TEST_pending @AC1 @FR-012
  Scenario: A deactivated account whose identity-provider disable has not succeeded shows "synchronization pending"
    Given the identity provider stub fails every "disable user" request
    And I am signed in as "admin"
    When I deactivate the account "marta"
    And I list the accounts
    Then the entry for "marta" has status "DEACTIVATED_SYNC_PENDING"

  # ---------------------------------------------------------------------------------------------------------------
  # AC2 — deactivation: no sign-in, no authority, future bookings cancelled free, refused during an active trip
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC2
  Scenario: A deactivated account can no longer sign in
    # Jira AC2 first sentence. The sign-in refusal itself is shown end to end in E-86-03 (Playwright, real Authentik);
    # here the observable contract is the disable request sent after the local commit (FR-012).
    Given I am signed in as "admin"
    When I deactivate the account "marta"
    Then the response status is 200
    And the response has subject "marta" and status "DEACTIVATED" or "DEACTIVATED_SYNC_PENDING"
    And the identity provider received exactly 1 "disable user" request for "marta"
    And the entry for "marta" reaches status "DEACTIVATED" within the retry period

  @TEST_pending @AC2
  Scenario: Sessions and tokens issued before the deactivation get no authority from the next request
    # US2 scenario 5: "401/403 as for an unprovisioned identity". The oracle is relative: the same status and code that an
    # identity with no membership gets on the same request (control identity "stranger"). See README finding F-86-02.
    Given "marta" has an open browser session and a bearer token issued before the change
    And "stranger" is a signed-in identity with no membership
    And I am signed in as "admin"
    When I deactivate the account "marta"
    Then on the next request through the browser session "marta" gets on "GET /api/v1/me" the same status and code as "stranger"
    And on the next request with the bearer token "marta" gets on "GET /api/v1/demo/employee" the same status and code as "stranger"
    And neither answer is 2xx

  @TEST_pending @AC2
  Scenario: Stale claims never bring a deactivated account back
    # FR-011: the account status is checked before invitation binding and ADMIN provisioning.
    Given the account of "marta" is deactivated
    And "marta" presents a token that still carries a "ww_invite" claim for a pending invitation and the admin-group claim
    When "marta" calls "GET /api/v1/me"
    Then the answer is not 2xx
    And "marta" has the same membership rows as before the call, and no ADMIN membership
    And the invitation is still "PENDING"

  @TEST_pending @AC2 @depends_WW-30 @depends_WW-31
  Scenario Outline: Future bookings are cancelled automatically, without charge, and stop counting against quota
    # D-10 (PO decision). Quota is simultaneous use (XD-07): released means the booking no longer counts in its interval.
    Given the clock is "2026-12-07T09:00:00Z"
    And "marta" of "Org A" department "General" has <n> accepted future bookings starting from "2026-12-08T10:00:00Z"
    And "marta" has 1 booking that ended at "2026-12-07T08:59:00Z"
    And I am signed in as "admin"
    When I deactivate the account "marta"
    Then the response status is 200
    And the response has cancelledBookings <n>
    And each of those <n> bookings is cancelled and keeps department "General"
    And no charge was recorded for any of them
    And none of them counts against the quota of "General" during its interval
    And the booking that ended at "2026-12-07T08:59:00Z" is unchanged

    Examples:
      | n |
      | 0 |
      | 1 |
      | 3 |

  @TEST_pending @AC2 @depends_WW-87 @depends_WW-88
  Scenario: Deactivation is refused while a trip is active, and succeeds once the trip has ended
    Given "marta" has an active trip and 1 accepted future booking
    And I am signed in as "admin"
    When I deactivate the account "marta"
    Then the response status is 409
    And the error code is "ACTIVE_TRIP"
    And the account "marta" is active, its memberships are unchanged and its future booking is not cancelled
    And the trip of "marta" is still active
    And the identity provider received no "disable user" request
    When the trip of "marta" ends
    And I deactivate the account "marta"
    Then the response status is 200
    And the response has cancelledBookings 1

  @TEST_pending @AC2 @depends_WW-87
  Scenario: A trip whose deposit hold is still pending is not active
    # ADR 0020 / D-16 / P-4: the trip becomes active only after the hold is accepted; the pending hold is reconciled once.
    Given "marta" has a booking whose trip start is waiting for a deposit hold in state "PENDING"
    And I am signed in as "admin"
    When I deactivate the account "marta"
    Then the response status is 200
    And that booking is cancelled
    And exactly 1 reconciliation of the pending hold was requested

  @TEST_pending @AC2 @depends_WW-30
  Scenario: Deactivating twice returns the current state and cancels nothing twice
    Given "marta" has 2 accepted future bookings
    And I am signed in as "admin"
    When I deactivate the account "marta"
    And I deactivate the account "marta"
    Then both responses have status 200
    And the first response has cancelledBookings 2 and the second has cancelledBookings 0
    And each booking was cancelled exactly once

  @TEST_pending @AC2
  Scenario: Deactivation keeps the account, its memberships and its records
    # FR-016. BR19: cancelled and past bookings keep the department they were accepted under.
    Given I am signed in as "admin"
    When I deactivate the account "paula"
    Then the account "paula" still exists with status "DEACTIVATED"
    And the membership rows of "paula" are unchanged

  @TEST_pending @AC2
  Scenario Outline: Only a non-ADMIN account other than the caller's own can be deactivated
    Given I am signed in as "<actor>"
    When I deactivate the account "<target>"
    Then the response status is <status>
    And the error code is "<code>"
    And the account "<target>" is unchanged where it exists

    Examples:
      | actor | target         | status | code               |
      | admin | admin          | 403    | TARGET_NOT_ALLOWED |
      | admin | duo            | 403    | TARGET_NOT_ALLOWED |
      | admin | unknown-subject | 404   | ACCOUNT_NOT_FOUND  |

  @TEST_pending @AC2 @FR-012
  Scenario: An identity-provider failure leaves the account deactivated and is retried automatically until it succeeds
    # WW86-E02 / SC-009. The account is never reactivated to compensate. The restart is part of the integration test.
    Given the identity provider stub fails every "disable user" request
    And I am signed in as "admin"
    When I deactivate the account "marta"
    Then the response status is 200
    And the response has status "DEACTIVATED_SYNC_PENDING"
    And "marta" gets no authority on her next request
    When the backend restarts
    And the identity provider stub accepts every request
    Then without any admin action the entry for "marta" reaches status "DEACTIVATED" within the retry period
    And the identity provider received at least 1 successful "disable user" request for "marta"
    And the account "marta" was never active again in between

  @TEST_pending @AC2
  Scenario: Deactivating one of two client managers of an organization is allowed
    # Positive control for the last-client-manager guard; valid under the official rule and the proposal.
    Given I am signed in as "admin"
    When I deactivate the account "paula"
    Then the response status is 200
    And "rui" is still an active client manager of "Org A"

  @TEST_pending @AC2 @pending_po
  Scenario: Deactivating the last active client manager of an organization (XD-15a)
    # Official rule: none; D-10 allows deactivation without an active trip. Oracle: all-or-nothing.
    # Proposal D-WW22-02 (Pending PO approval) — oracle if accepted:
    #   Then the response status is 409
    #   And the error code is "LAST_CLIENT_MANAGER"
    #   And the account "sofia" is active, its memberships are unchanged, and the identity provider received no request
    Given I am signed in as "admin"
    When I deactivate the account "sofia"
    Then the outcome is exactly one of these, with no partial change:
      | outcome |
      | the response status is 200 and the account "sofia" is deactivated with its memberships kept |
      | the request is refused, the account "sofia" is active and its memberships are unchanged |

  @TEST_pending @AC2 @pending_po @depends_WW-30 @depends_WW-31
  Scenario: A booking whose start window is open and has no trip (XD-15b)
    # Booking 14:00-15:00, no-show limit 15 min (D-15), deactivation at 14:07, no trip started.
    # Official rule: D-10 cancels *future* bookings; it says nothing on a booking whose window is open. Oracle: the
    # deactivation succeeds (no active trip) and the future booking is cancelled; the open-window booking is not asserted.
    # Proposal WW86-D03 (Pending PO approval, XD-15b) — oracle if accepted:
    #   And the response has cancelledBookings 2
    #   And the 14:00 booking is cancelled at 14:07, free of charge, and its vehicle and quota are released at once
    Given the clock is "2026-12-07T14:07:00Z"
    And "marta" has a booking from "2026-12-07T14:00:00Z" to "2026-12-07T15:00:00Z" without a trip
    And "marta" has a booking from "2026-12-08T10:00:00Z" to "2026-12-08T11:00:00Z" without a trip
    And I am signed in as "admin"
    When I deactivate the account "marta"
    Then the response status is 200
    And the booking from "2026-12-08T10:00:00Z" is cancelled without charge

  # ---------------------------------------------------------------------------------------------------------------
  # AC3 — a role change applies from the user's next request
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC3 @depends_DEC-09
  Scenario: An added role applies from the next request on the browser session and the bearer token
    # WW86-D01 / XD-15d: local memberships are the authority (ADR 0014 amendment pending team approval).
    Given "marta" has an open browser session and a bearer token issued before the change
    And I am signed in as "admin"
    When I set the roles of account "marta" to "CLIENT_MANAGER"
    Then the response status is 200
    And the response lists roles "CLIENT_MANAGER, EMPLOYEE"
    And on the next request through the browser session "marta" is allowed "GET /api/v1/demo/client"
    And on the next request with the bearer token "marta" is allowed "GET /api/v1/demo/client"

  @TEST_pending @AC3
  Scenario: A removed role stops applying from the next request on both paths
    Given "paula" has an open browser session and a bearer token issued before the change
    And I am signed in as "admin"
    When I set the roles of account "paula" to ""
    Then the response status is 200
    And the response lists roles "EMPLOYEE"
    And on the next request through the browser session "paula" is refused with 403 on "GET /api/v1/demo/client"
    And on the next request with the bearer token "paula" is refused with 403 on "GET /api/v1/demo/client"
    And on the next request through the browser session "paula" is allowed "GET /api/v1/demo/employee"

  @TEST_pending @AC3
  Scenario: A fleet manager grants CLIENT_MANAGER inside the account's own organization; other roles stay untouched
    Given I am signed in as "ines"
    When I set the roles of account "marta" to "CLIENT_MANAGER"
    Then the response status is 200
    And the response lists roles "CLIENT_MANAGER, EMPLOYEE"
    And the CLIENT_MANAGER membership of "marta" belongs to "Org A"
    And the EMPLOYEE membership of "marta" is unchanged

  @TEST_pending @AC3 @depends_WW-30
  Scenario: A role change by an admin or a fleet manager never cancels a booking
    # US3 scenario 3 / WW86-D02: these actors never manage EMPLOYEE.
    Given "marta" has 2 accepted future bookings
    And I am signed in as "ines"
    When I set the roles of account "marta" to "CLIENT_MANAGER"
    And I set the roles of account "marta" to ""
    Then both responses have status 200
    And both bookings of "marta" are unchanged

  @TEST_pending @AC3
  Scenario: Repeating the same role change returns the current state
    Given I am signed in as "admin"
    When I set the roles of account "marta" to "CLIENT_MANAGER"
    And I set the roles of account "marta" to "CLIENT_MANAGER"
    Then both responses have status 200 and the same body
    And "marta" has exactly 1 membership row with role "CLIENT_MANAGER"

  @TEST_pending @AC3
  Scenario Outline: The shared policy refusals pass through unchanged and change nothing
    # Codes defined once in WW-22 contracts/departments-api.md; WW-22 owns the full matrix unit test.
    Given I am signed in as "<actor>"
    When I set the roles of account "<target>" to "<roles>"
    Then the response status is 403
    And the error code is "TARGET_NOT_ALLOWED"
    And the membership rows of "<target>" are unchanged

    Examples:
      | actor | target | roles                        |
      | admin | marta  | ADMIN                        |
      | admin | marta  | EMPLOYEE                     |
      | admin | carlos | TECHNICIAN                   |
      | admin | duo    | FLEET_MANAGER                |
      | ines  | marta  | FLEET_MANAGER                |
      | ines  | marta  | EMPLOYEE                     |
      | ines  | marta  | ADMIN                        |
      | ines  | duo    | CLIENT_MANAGER               |
      | ines  | ines   | TECHNICIAN                   |
      | duo   | duo    | CLIENT_MANAGER               |

  @TEST_pending @AC3
  Scenario Outline: A role change that would move an account to another organization is refused and changes nothing
    # FR-022 / ADR 0016: client roles only inside the account's client organization; operator roles in the operator
    # organization. The refusal code is not specified (README finding F-86-04); only "refused, nothing changed" is asserted.
    Given I am signed in as "<actor>"
    When I set the roles of account "<target>" to "<roles>"
    Then the response status is a 4xx
    And the membership rows of "<target>" are unchanged
    And the account "<target>" still belongs to "<organization>"

    Examples:
      | actor | target | roles          | organization |
      | admin | marta  | FLEET_MANAGER  | Org A        |
      | ines  | marta  | TECHNICIAN     | Org A        |
      | admin | carlos | CLIENT_MANAGER | Work Wheels  |
      | ines  | carlos | CLIENT_MANAGER | Work Wheels  |

  @TEST_pending @AC3
  Scenario Outline: Unknown, deactivated or malformed targets
    Given the account of "marta" is deactivated
    And I am signed in as "admin"
    When I send PUT "/api/v1/admin/accounts/<subject>/roles" with body "<body>"
    Then the response status is <status>
    And the error code is "<code>"

    Examples:
      | subject         | body                                          | status | code                |
      | unknown-subject | {"roles": ["CLIENT_MANAGER"]}                 | 404    | MEMBER_NOT_FOUND    |
      | {marta}         | {"roles": ["CLIENT_MANAGER"]}                 | 409    | ACCOUNT_DEACTIVATED |
      | {rui}           | {"roles": ["SUPERVISOR"]}                     | 422    | VALIDATION_FAILED   |
      | {rui}           | {"roles": ["CLIENT_MANAGER", "CLIENT_MANAGER"]} | 422  | VALIDATION_FAILED   |
      | {rui}           | {"role": "CLIENT_MANAGER"}                    | 422    | VALIDATION_FAILED   |
      | {rui}           | not json                                      | 422    | VALIDATION_FAILED   |

  @TEST_pending @AC3 @pending_po
  Scenario: Removing a person's only role (WW-22 Q14 / XD-15c related question)
    # Official rule: AC3 — the change applies from the next request; with no role left the person has no authority.
    # Proposal FR-026 (Pending PO approval) — oracle if accepted:
    #   Then the response status is 409
    #   And the error code is "LAST_ROLE"
    #   And the membership rows of "carlos" are unchanged
    Given I am signed in as "ines"
    When I set the roles of account "carlos" to ""
    Then the response status is 200
    And "carlos" holds no role
    And on his next request "carlos" is refused with 403 on "GET /api/v1/demo/technician"

  @TEST_pending @AC3 @pending_po
  Scenario: Removing CLIENT_MANAGER from the last active client manager (XD-15a)
    # Official rule: none. Sofia gets EMPLOYEE first so that LAST_ROLE cannot apply (see WW-22 finding F-22-05).
    # Proposal D-WW22-02 — oracle if accepted: 409 LAST_CLIENT_MANAGER; "sofia" keeps "CLIENT_MANAGER, EMPLOYEE".
    Given "sofia" also holds the role "EMPLOYEE" in "Org B"
    And I am signed in as "admin"
    When I set the roles of account "sofia" to ""
    Then the outcome is exactly one of these, with no partial change:
      | outcome |
      | the response status is 200 and "sofia" holds exactly the roles "EMPLOYEE" |
      | the request is refused and "sofia" still holds exactly the roles "CLIENT_MANAGER, EMPLOYEE" |

  # ---------------------------------------------------------------------------------------------------------------
  # AC4 — platform administration is admin-only; admin rights grant no fleet or business permission
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC4
  Scenario Outline: Every platform-administration operation refuses callers without ADMIN
    # FR-030 / FR-032 (reviewer reading of "every account operation", listed for PO confirmation).
    Given I am signed in with the single role "<role>"
    When I send "<request>"
    Then the response status is 403
    And the error code is "ACCESS_DENIED"
    And no account changed

    Examples:
      | role           | request                                             |
      | FLEET_MANAGER  | GET /api/v1/admin/accounts                          |
      | FLEET_MANAGER  | POST /api/v1/admin/accounts/{marta}/deactivation    |
      | CLIENT_MANAGER | GET /api/v1/admin/accounts                          |
      | CLIENT_MANAGER | POST /api/v1/admin/accounts/{marta}/deactivation    |
      | CLIENT_MANAGER | PUT /api/v1/admin/accounts/{marta}/roles            |
      | EMPLOYEE       | GET /api/v1/admin/accounts                          |
      | EMPLOYEE       | POST /api/v1/admin/accounts/{marta}/deactivation    |
      | EMPLOYEE       | PUT /api/v1/admin/accounts/{marta}/roles            |
      | TECHNICIAN     | GET /api/v1/admin/accounts                          |
      | TECHNICIAN     | POST /api/v1/admin/accounts/{marta}/deactivation    |
      | TECHNICIAN     | PUT /api/v1/admin/accounts/{marta}/roles            |

  @TEST_pending @AC4
  Scenario Outline: Without credentials every platform-administration operation answers 401
    When I send "<request>" without credentials
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"

    Examples:
      | request                                          |
      | GET /api/v1/admin/accounts                       |
      | POST /api/v1/admin/accounts/{marta}/deactivation |
      | PUT /api/v1/admin/accounts/{marta}/roles         |

  @TEST_pending @AC4
  Scenario Outline: An admin with no other role is refused every fleet and business operation
    # ADR 0014: admin rights grant no fleet or business permission, and no tenant scope (FR-031).
    Given I am signed in as "admin"
    When I send "<request>"
    Then the response status is 403

    Examples:
      | request                         |
      | GET /api/v1/vehicles            |
      | GET /api/v1/demo/fleet          |
      | GET /api/v1/demo/client         |
      | GET /api/v1/demo/employee       |
      | GET /api/v1/demo/technician     |
      | GET /api/v1/departments         |
      | GET /api/v1/memberships         |
      | PUT /api/v1/memberships/{marta} |

  @TEST_pending @AC4
  Scenario: The FLEET_MANAGER + ADMIN identity gets platform administration and fleet operations, and nothing of a client
    Given I am signed in as "duo"
    When I send "GET /api/v1/admin/accounts"
    Then the response status is 200
    When I send "GET /api/v1/demo/fleet"
    Then the response status is 200
    When I send "GET /api/v1/demo/client"
    Then the response status is 403

  # ---------------------------------------------------------------------------------------------------------------
  # AC5 — a duplicate invitation is refused with a reason
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC5
  Scenario: Inviting an e-mail that already has an active account in the organization is refused before anything is sent
    Given "marta" has the e-mail "marta@example.test"
    And I am signed in as "admin"
    When I invite "marta@example.test" as "CLIENT_MANAGER" of "Org A"
    Then the response status is 409
    And the error code is "IDENTITY_EXISTS"
    And the error has a human-readable detail
    And the identity provider received no "create invitation" request
    And no e-mail to "marta@example.test" was sent

  @TEST_pending @AC5
  Scenario Outline: The broader existing refusals (WW86-E06, FR-040)
    # AC5 names only "an active account in the organization"; FR-040 keeps the existing, broader refusals (finding F-86-01).
    Given <precondition>
    And I am signed in as "admin"
    When I invite "<email>" as "EMPLOYEE" of "Org A"
    Then the response status is 409
    And the error code is "<code>"
    And the identity provider received no "create invitation" request

    Examples:
      | precondition                                                 | email                | code               |
      | the account of "marta" with e-mail "marta@example.test" is deactivated | marta@example.test | IDENTITY_EXISTS |
      | "sofia" of "Org B" has the e-mail "sofia@example.test"       | sofia@example.test   | IDENTITY_EXISTS    |
      | a pending invitation exists for "wait@example.test"          | wait@example.test    | INVITATION_PENDING |
      | a pending invitation exists for "wait@example.test"          | WAIT@Example.test    | INVITATION_PENDING |

  @TEST_pending @AC5
  Scenario: An expired invitation does not block a new invitation to the same e-mail
    Given an invitation for "late@example.test" as "EMPLOYEE" of "Org A" expired yesterday
    And I am signed in as "admin"
    When I invite "late@example.test" as "EMPLOYEE" of "Org A"
    Then the invitation is accepted for sending
    And the list has exactly 1 entry for "late@example.test", with status "PENDING"

  # ---------------------------------------------------------------------------------------------------------------
  # AC6 — platform health (Jira: "to be confirmed at refinement"; WW86-D05/D06). Executed by Playwright.
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC6 @pending_po @e2e
  Scenario: The admin sees the platform health status and the technical-metrics panel
    # Jira AC6 as written (PO confirmation pending at refinement). E2E has no Prometheus (WW-117 RQ8), so the metrics read
    # "unavailable" with the reason "metrics source not reachable"; platformHealth comes from the backend itself.
    Given I am signed in as "admin" in the browser
    When I open "Platform health" in the admin area
    Then I see the health status "Up"
    And I see the technical metrics panel with API p95 latency, error rate and telemetry lag p95
    And each metric reads "unavailable" with the reason "metrics source not reachable", never 0 and never healthy

  @TEST_pending @AC6 @pending_po @e2e
  Scenario Outline: DOWN and UNKNOWN are never shown as healthy
    # The WW-117 response is stubbed in the browser (Playwright route) with platformHealth = <value>; the page is the
    # object under test, not the backend mapping (owned by WW-117 FR-015).
    Given I am signed in as "admin" in the browser
    And the technical-metrics response carries platformHealth "<value>"
    When I open "Platform health" in the admin area
    Then I see the health status "<shown>" in text
    And no healthy indicator (text, icon or colour) is shown

    Examples:
      | value   | shown   |
      | DOWN    | Down    |
      | UNKNOWN | Unknown |

  @TEST_pending @AC6 @pending_po @e2e
  Scenario: The platform health page never calls the actuator from the browser
    Given I am signed in as "admin" in the browser
    When I open "Platform health" in the admin area
    Then the browser made no request to a path starting with "/actuator"
    And the panel data came from "GET /api/v1/reporting/technical-metrics?period=PT1H"
