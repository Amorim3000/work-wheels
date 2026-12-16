# Draft / Pending independent approval. Designed only: not executed, not approved.
@REQ_WW-85
Feature: Deactivated accounts, explicit roles and revoked memberships (AC5 and the authority rules behind AC3)
  As the platform
  I want authority to depend on an active account and on explicit local roles on every request
  So that deactivation, revocation and role changes take effect at once and never grant more than was assigned

  # Independent test design, 2026-12-13. Status: designed, not executed, not approved. Sources as in ww85-ac1-registration.feature.
  # Tags: @TEST_TBD-new-split-of-WW-92-AC5. The authority rules (explicit roles, revocation) support AC3b and are tagged AC3 where so.
  # Deactivation itself (the operation, its guards, reactivation) belongs to WW-86 (@needs_WW-86): WW-85 owns the end state "no
  # session and no authority". Fixtures write the deactivated state directly or through WW-86 once it exists.
  # W85-Q9: what "cannot sign in" means when the identity provider still has the person enabled. The official floor
  # (Jira AC5) is "a deactivated person ends with no usable session and no authority"; the stricter reading ("the sign-in attempt
  # is refused at the callback") is the PO decision of 2026-12-14 (option B).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And client organization "Org-A"
    And "ana.a" is an active employee of "Org-A" and "carla.a" an active client manager of "Org-A"

  # ------------------------------------------------------------------ AC5

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5 @critical @needs_WW-86
  Scenario Outline: A session or token that existed before the deactivation has no authority afterwards
    Given "ana.a" has <credential> that works
    When the account of "ana.a" is deactivated
    And she calls "<method> <path>" with the same <credential>
    Then the response status is not 2xx
    And the response status is 401 or 403
    And nothing was changed by the call

    Examples:
      | credential              | method | path                    |
      | a browser session       | GET    | /api/v1/me              |
      | a browser session       | GET    | /api/v1/demo/employee   |
      | a bearer access token   | GET    | /api/v1/me              |
      | a bearer access token   | GET    | /api/v1/demo/employee   |

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5 @critical
  Scenario: A deactivated account ends a new sign-in with no usable session
    Given the account of "ana.a" is deactivated and her identity-provider user is still enabled
    When she signs in with the right password
    Then the browser holds no session that authorizes any route
    And "GET /api/v1/me" is answered 401 or 403
    And "GET /api/v1/demo/employee" is answered 401 or 403

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5
  Scenario: The sign-in attempt of a deactivated account is ended at the callback
    Given the account of "ana.a" is deactivated and her identity-provider user is still enabled
    When she signs in with the right password
    Then no session cookie is set and the browser is at "/login" with an error indication
    And no invitation, no ADMIN claim and no earlier token re-creates her account
    # PO decision W85-Q9 option B (2026-12-14). Stricter than the official floor above.

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5
  Scenario: The identity provider refuses a disabled user before the application is involved
    Given the identity-provider user of "ana.a" is disabled
    When she signs in with the right password
    Then the identity provider shows an error, no session cookie is set and no person is shown as signed in

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5 @security @critical
  Scenario Outline: Nothing re-provisions a deactivated account
    Given the account of "ana.a" is deactivated
    When <attempt>
    Then "ana.a" is still deactivated and holds no authority
    And no second account and no new membership exists for her

    Examples:
      | attempt                                                                  |
      | "carla.a" invites "ana.a" again at her address                           |
      | a stale invitation for her address that was pending before deactivation is used |
      | she signs in with a token that claims the ADMIN group                    |
      | she signs in with a token that claims a business role                    |
      | she registers again through the domain path                              |

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5 @concurrency @needs_WW-86
  Scenario: A request that races the deactivation either completes before it or is refused, never half-authorized
    Given "ana.a" has a session and a stream of authenticated requests
    When her account is deactivated while those requests run
    Then every request that started after the deactivation committed is refused
    And every request that started before it either completed with the authority it had or was refused
    And no request after the commit succeeds
    # Execution design: concurrency-and-isolation.md, case C5.

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5 @needs_WW-86
  Scenario: A reactivated person can sign in again and holds the roles she had
    Given the account of "ana.a" was deactivated and is reactivated
    When she signs in
    Then "GET /api/v1/me" lists her role "EMPLOYEE" in "Org-A"

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5 @security
  Scenario: A deactivated person gets the same answers as an unknown person where the answers are public
    When a deactivated person and an unknown person each ask to register, to recover the password and to sign in with a wrong password
    Then the answers are the same in status and in text
    # Account enumeration check; the sign-in with the right password is the only place where the answers legitimately differ.

  @TEST_TBD-new-split-of-WW-92-AC5 @AC5
  Scenario: The last active client manager of an organization is protected
    Given "carla.a" is the only active client manager of "Org-A"
    When the fleet manager deactivates "carla.a"
    Then the response status is 409 with code "LAST_CLIENT_MANAGER"
    # Owned by WW-86 (XD-15a, accepted by the PO on 2026-12-14, PR #112). Listed here because AC5 exists only if the organization keeps a manager who can invite.

  # ------------------------------------------------------------------ explicit roles, membership, revocation (AC3b support)

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @critical
  Scenario: A session whose membership was revoked loses its roles on the next request
    Given "ana.a" holds a browser session and a bearer token that both work
    When her membership in "Org-A" is revoked
    And she calls "GET /api/v1/demo/employee" with each
    Then both answers are 403

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3
  Scenario: A role added to an open session is honoured on the next request, and only the added role
    Given "ana.a" holds a browser session as an EMPLOYEE
    When the fleet manager adds the explicit role TECHNICIAN to "ana.a"
    Then "GET /api/v1/demo/technician" is answered 200 for her
    And "GET /api/v1/demo/fleet" is still answered 403 for her

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @critical
  Scenario Outline: A token claim and a local membership meet
    Given an identity <claim> and <membership>
    When it calls "GET /api/v1/demo/client" as a bearer
    Then the response status is <status>

    # Today both are required. XD-15d (pending) proposes the local membership alone. Rows 1, 2 and 3 hold under both modes; the
    # row marked pending changes with the decision.
    Examples:
      | claim                                    | membership                           | status |
      | whose token claims CLIENT_MANAGER        | with a local CLIENT_MANAGER membership | 200  |
      | whose token claims CLIENT_MANAGER        | with no local membership             | 403    |
      | whose token claims no business group     | with no local membership             | 403    |
      | whose token claims EMPLOYEE only         | with a local CLIENT_MANAGER membership | 403 or 200 (XD-15d, @pending_po) |

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @security @critical
  Scenario: ADMIN comes only from the identity-provider group and implies nothing else
    Given "root.admin" is in the identity-provider group "work-wheels-admin" and holds no business membership
    When he calls the business routes of the matrix
    Then every business route answers 403
    Given "felipe.fleet" holds a token that claims the ADMIN role but is not in the admin group
    When he calls "GET /api/v1/organizations/{id}/..." admin-only routes
    Then every admin-only route answers 403

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @pending_po @security
  Scenario: ADMIN is auto-provisioned only the first time (XD-15d)
    Given "root.admin" was provisioned at his first sign-in and his ADMIN assignment is later revoked locally
    When he signs in again with the group claim still present
    Then he does not hold ADMIN again until it is explicitly granted
    # XD-15d is pending team approval; today the group claim re-provisions at every sign-in.

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3
  Scenario Outline: A person may hold several explicit roles, and each route asks for one of them
    Given "dora.dual" holds <roles> in "Org-A"
    When she calls "<path>"
    Then the response status is <status>

    Examples:
      | roles                            | path                    | status |
      | CLIENT_MANAGER and EMPLOYEE      | /api/v1/demo/client     | 200    |
      | CLIENT_MANAGER and EMPLOYEE      | /api/v1/demo/employee   | 200    |
      | CLIENT_MANAGER and EMPLOYEE      | /api/v1/demo/fleet      | 403    |
      | EMPLOYEE only                    | /api/v1/vehicles        | 403    |
      | CLIENT_MANAGER and TECHNICIAN    | /api/v1/demo/technician | 200    |
      | CLIENT_MANAGER and TECHNICIAN    | /api/v1/demo/fleet      | 403    |

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @security
  Scenario: An invitation grants exactly its role and cannot be used to gain a second role
    Given "ana.a" is an EMPLOYEE of "Org-A"
    When "carla.a" invites her address again as "CLIENT_MANAGER"
    Then the response status is 409
    And "ana.a" still holds exactly EMPLOYEE
    # Role changes of an existing account are WW-86's operation, not an invitation.

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @concurrency
  Scenario: Concurrent first requests of one invited identity bind the invitation exactly once
    Given a pending invitation for "ana@a.example" as "EMPLOYEE" in "Org-A"
    When 8 simultaneous first requests arrive with tokens of the same identity
    Then exactly 1 membership exists for the identity
    And every request answers the same, with the role EMPLOYEE
    # Execution design: concurrency-and-isolation.md, case C4.
