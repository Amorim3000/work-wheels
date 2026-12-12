# WW-86 (account administration). Copied from specs/WW-86-account-admin/test-design/WW-86.feature, the independent test
# design of 2026-12-11, without changing any scenario, example or expected value of the scenarios kept. Implementation went
# ahead on the developer's authorization with the QA Manual §2.3 approval of spec.md and plan.md still pending (see the
# handoff); these scenarios do not stand in for that approval.
#
# Only scenarios that can run now are here (the CI gate refuses skipped tests, so nothing is tagged @wip). Not copied, with
# the reason; each stays in the test design and is tracked in the handoff:
#   - every @depends_WW-30/31/87/88 scenario (no booking or trip module; AccountConcurrencyIT covers WW-86's side of the
#     contract with a test-only fake) and every @e2e scenario (Playwright: app/e2e/tests/accounts.spec.ts);
#   - AC1 "invites a client manager ... pending": needs Mailpit; the invitation flow is WW-85's (InvitationsApiIT, E2E);
#   - AC1 expiry outline: the acceptance context has no controllable clock (AccountAdminApiIT covers pending vs expired);
#   - AC1 "Each entry carries ... only" (needs a booking) and "does not call the identity provider once per entry" (needs
#     a request-counting stub; AccountAdminApiIT verifies that the list makes no Authentik call at all);
#   - AC2 "identity-provider failure ... retried" (needs a backend restart; AccountAdminApiIT drives the retry from a
#     fresh component over the persisted state); AC2 sessions/stale claims (AccountAdminApiIT, real session chain);
#   - AC3 "An added role applies from the next request" (@depends_DEC-09): WW86-D01 waits for the ADR 0014 amendment;
#     LocalRoleAuthorityIT covers it under the switch, AccountAdminApiIT pins the rule in force;
#   - AC3 "Removing a person's only role" (@pending_po): its official-rule oracle (200, no role left) disagrees with the
#     shared service's provisional 409 LAST_ROLE (WW-22 Q14), as in WW-22's own feature;
#   - AC5 outline "The broader existing refusals" and "An expired invitation does not block ...": they have the admin
#     invite an EMPLOYEE, which the invitation matrix (WW-85) refuses with 403 before any duplicate check. Question for
#     the test designer; ProvisioningIT covers both refusals and the expired case with an inviter allowed to invite;
#   - Examples row "admin | unknown-subject | 404 | ACCOUNT_NOT_FOUND": the test design expects ACCOUNT_NOT_FOUND, the
#     contract (contracts/admin-accounts.md, XD-14) MEMBER_NOT_FOUND. Open question for the test designer; the
#     implementation follows the contract.
# The identity provider is a Mockito double at the AuthentikClient boundary (IdentityProviderDoubles), not WireMock.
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

  @TEST_pending @AC1
  Scenario: An accepted invitation is listed only as its account; a revoked invitation is not listed
    Given "nova@example.test" was invited as "EMPLOYEE" of "Org A" and accepted the invitation
    And an invitation for "gone@example.test" has status "REVOKED"
    And I am signed in as "admin"
    When I list the accounts
    Then the list has exactly 1 entry for "nova@example.test", of kind "ACCOUNT" with status "ACTIVE"
    And the list has no entry for "gone@example.test"

  @TEST_pending @AC1 @FR-012
  Scenario: A deactivated account whose identity-provider disable has not succeeded shows "synchronization pending"
    Given the identity provider stub fails every "disable user" request
    And I am signed in as "admin"
    When I deactivate the account "marta"
    And I list the accounts
    Then the entry for "marta" has status "DEACTIVATED_SYNC_PENDING"

  @TEST_pending @AC2
  Scenario: Deactivation keeps the account, its memberships and its records
    # FR-016. BR19: cancelled and past bookings keep the department they were accepted under.
    Given I am signed in as "admin"
    When I deactivate the account "paula"
    Then the account "paula" still exists with status "DEACTIVATED"
    And the membership rows of "paula" are unchanged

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

  @TEST_pending @AC4
  Scenario: The FLEET_MANAGER + ADMIN identity gets platform administration and fleet operations, and nothing of a client
    Given I am signed in as "duo"
    When I send "GET /api/v1/admin/accounts"
    Then the response status is 200
    When I send "GET /api/v1/demo/fleet"
    Then the response status is 200
    When I send "GET /api/v1/demo/client"
    Then the response status is 403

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
