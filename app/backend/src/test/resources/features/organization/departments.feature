# WW-22 (departments and employees). Copied from specs/WW-22-departments/test-design/WW-22.feature, the independent test
# design of 2026-12-11, without changing any scenario, example or expected value. Implementation went ahead on the
# developer's authorization with the QA Manual §2.3 approval of spec.md and plan.md still pending (see the handoff);
# these scenarios do not stand in for that approval.
#
# @wip (Quality Manual: excluded, reported skipped, never passed) marks what cannot run yet, and why:
#   - @depends_WW-23 quota: read through WW-23's endpoint, not built yet (DepartmentsApiIT checks the stored quota).
#   - @depends_DEC-09: local memberships as the role authority (ADR amendment, WW-86).
#   - @DEC-08: the role change goes through WW-86's admin endpoint (LastClientManagerIT covers the shared guard).
#   - @Q14: the asserted oracle is the official rule (200, no role left); the plan and contract implement the
#     provisional rule (409 LAST_ROLE, Pending PO approval). The two disagree until the PO answers Q14.
#   - @DEC-10, @BR19 with bookings: WW-30, WW-31 and WW-87 do not exist; no booking is faked.
#   - The "only bookings in the past" example (WW-30), split into its own Examples block to carry the tag.
# The "browser session" steps send an access token issued before the change: this suite talks HTTP and cannot sign in to
# Authentik to open a real BFF session. The session chain itself is proven in DepartmentsApiIT (same session, before and
# after the role removal, through ProvisionedSessionFilter and the real database). The deactivated account (DEC-19) is a database fixture; WW-86's deactivation
# operation does not exist yet.
@REQ_WW-22
Feature: Manage departments and employees (US02)
  As a client manager
  I want to create the departments of my organization and place each employee in one, with explicit roles
  So that quotas and usage follow the real structure, and no other organization can see or change it

  # Independent test design, 2026-12-11. Derived from specs/WW-22-departments/spec.md, contracts/departments-api.md,
  # contracts/organization-api.md, data-model.md, the register review-decisions-i4.md (XD-08, XD-14..XD-17) and ADR 0014/0016.
  # Not derived from any implementation: none exists. Nothing here has run.
  #
  # Tags: @REQ_WW-22 on the feature; on each scenario exactly one @TEST_pending (to be replaced by the per-criterion Xray
  # Test key, one Test per criterion, several scenarios may share it) and the stable AC id (@AC1..@AC5) or, for a rule that
  # is not a Jira AC, the decision id (@DEC-08, @DEC-10, @Q14). @pending_po: the oracle follows the official rule; the
  # proposal and the oracle it would bring are in a comment. @depends_<story>: cannot run before that story exists.
  # When copied under app/backend/src/test/resources/features/, add @wip until the story is implemented (QA Manual).
  #
  # Synthetic data only. "Org A" and "Org B" are client organizations; each starts with its default department "General".
  # Rui is the client manager of Org A, Sofia the client manager of Org B. Subjects are random UUIDs created by the fixture.
  # Permission probes: the existing role-gated routes /api/v1/demo/{employee,client,fleet,technician} and GET /api/v1/admin/accounts.

  Background:
    Given the client organizations "Org A" and "Org B" exist, each with its default department "General"
    And "rui" is the only active client manager of "Org A"
    And "sofia" is the only active client manager of "Org B"

  # ---------------------------------------------------------------------------------------------------------------
  # AC1 — create a department and see it in the organization's list
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1
  Scenario: A client manager creates a department and sees it in his organization's list
    Given I am signed in as "rui"
    When I create the department "Cardiology"
    Then the response status is 201
    And the response has name "Cardiology" and isDefault false
    And the department list of "Org A" contains "Cardiology" exactly 1 time
    And the department list of "Org B" does not contain "Cardiology"

  @TEST_pending @AC1
  Scenario: The list holds only the caller's departments, ordered by name, with one default
    Given "Org A" has the departments "Radiology" and "Cardiology"
    And "Org B" has the department "Oncology"
    And I am signed in as "rui"
    When I list the departments
    Then the response status is 200
    And the department names are, in this order, "Cardiology", "General", "Radiology"
    And exactly one department is marked default, and it is "General"

  @TEST_pending @AC1
  Scenario: An organization with only its default department lists one element
    Given I am signed in as "sofia"
    When I list the departments
    Then the department names are, in this order, "General"

  @TEST_pending @AC1
  Scenario Outline: A name already used in the organization, ignoring case and surrounding spaces, is refused
    Given "Org A" has the department "Cardiology"
    And I am signed in as "rui"
    When I create the department "<name>"
    Then the response status is 409
    And the error code is "DEPARTMENT_EXISTS"
    And the department list of "Org A" contains exactly 1 department whose name equals "cardiology" ignoring case

    # "{sp}" stands for one space character (Gherkin trims table cells); the step expands it before sending.
    Examples:
      | name                       |
      | Cardiology                 |
      | cardiology                 |
      | CARDIOLOGY                 |
      | {sp}Cardiology             |
      | Cardiology{sp}             |
      | {sp}{sp}cardiology{sp}{sp} |

  @TEST_pending @AC1
  Scenario: The same name in another organization is allowed
    Given "Org B" has the department "Cardiology"
    And I am signed in as "rui"
    When I create the department "Cardiology"
    Then the response status is 201
    And the department list of "Org A" contains "Cardiology" exactly 1 time
    And the department list of "Org B" contains "Cardiology" exactly 1 time

  @TEST_pending @AC1
  Scenario Outline: Names of 1 and 120 characters after trimming are accepted, stored trimmed
    Given I am signed in as "rui"
    When I create the department "<name>"
    Then the response status is 201
    And the response has name "<stored>"

    # "{sp}" = one space; "{NxC}" = the character C repeated N times (step expands both).
    Examples:
      | name                      | stored           |
      | X                         | X                |
      | {sp}{sp}Oncology{sp}      | Oncology         |
      | {120xa}           | {120xa}  |
      | {sp}{120xb}{sp}   | {120xb}  |
      | {120xé}           | {120xé}  |

  @TEST_pending @AC1
  Scenario Outline: A blank name or a name over 120 characters after trimming is a validation failure
    Given I am signed in as "rui"
    When I create the department "<name>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "name"
    And the department list of "Org A" is unchanged

    Examples:
      | name             |
      | {0xa}    |
      | {sp}{sp}{sp}     |
      | {121xa}  |
      | {121xé}  |

  @TEST_pending @AC1
  Scenario: A request without a name is a validation failure
    Given I am signed in as "rui"
    When I send POST "/api/v1/departments" with body "{}"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "name"

  @TEST_pending @AC1
  Scenario: Creating a department never changes the default department
    Given I am signed in as "rui"
    When I create the department "Cardiology"
    Then exactly one department of "Org A" is marked default, and it is "General"

  @TEST_pending @AC1 @depends_WW-23 @wip
  Scenario: A new department starts with quota equal to the organization's allocated vehicles (DEC-20)
    # Developer contract with WW-23 (initial-quota rule, XD-07). The quota is read through WW-23's endpoint.
    Given "Org A" has 12 allocated vehicles
    And I am signed in as "rui"
    When I create the department "Oncology"
    Then the response status is 201
    And the quota of department "Oncology" is 12

  # ---------------------------------------------------------------------------------------------------------------
  # AC2 — department and explicit roles give exactly those permissions (no implied hierarchy)
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC2
  Scenario: Placing an employee gives exactly the employee permissions and nothing else
    Given "Org A" has the department "Cardiology"
    And "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "rui"
    When I set the placement of "marta" to department "Cardiology" and roles "EMPLOYEE"
    Then the response status is 200
    And the member "marta" has department "Cardiology" and roles "EMPLOYEE"
    And on her next request "marta" is allowed "GET /api/v1/demo/employee"
    And on her next request "marta" is refused with 403 on each of:
      | request                       |
      | GET /api/v1/demo/client       |
      | GET /api/v1/demo/fleet        |
      | GET /api/v1/demo/technician   |
      | GET /api/v1/admin/accounts    |
      | GET /api/v1/departments       |
      | POST /api/v1/departments      |
      | GET /api/v1/memberships       |

  @TEST_pending @AC2
  Scenario: Removing EMPLOYEE from a person who keeps CLIENT_MANAGER takes effect from the next request
    # Paula keeps CLIENT_MANAGER, so the provisional LAST_ROLE rule (Q14) does not apply. No booking exists here;
    # the booking effects of removing EMPLOYEE are the separate @DEC-10 scenarios.
    Given "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER, EMPLOYEE"
    And "paula" has an open browser session and a bearer token issued before the change
    And I am signed in as "rui"
    When I set the placement of "paula" to department "General" and roles ""
    Then the response status is 200
    And the member "paula" has roles "CLIENT_MANAGER"
    And on the next request through the browser session "paula" is refused with 403 on "GET /api/v1/demo/employee"
    And on the next request with the bearer token "paula" is refused with 403 on "GET /api/v1/demo/employee"
    And on the next request through the browser session "paula" is allowed "GET /api/v1/demo/client"

  @TEST_pending @AC2 @depends_DEC-09 @wip
  Scenario: Granting EMPLOYEE takes effect from the next request, without a new sign-in
    # FR-008: today an added role has no effect until the identity provider's claims carry it. Runs once local
    # memberships are the role authority (DEC-09 / XD-15d, ADR amendment pending team approval; built by WW-86).
    Given "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER"
    And "paula" has an open browser session and a bearer token issued before the change
    And I am signed in as "rui"
    When I set the placement of "paula" to department "General" and roles "EMPLOYEE"
    Then the response status is 200
    And the member "paula" has roles "CLIENT_MANAGER, EMPLOYEE"
    And on the next request through the browser session "paula" is allowed "GET /api/v1/demo/employee"
    And on the next request with the bearer token "paula" is allowed "GET /api/v1/demo/employee"

  @TEST_pending @AC2
  Scenario: Roles outside the client manager's authority stay untouched and every row carries the same department
    Given "Org A" has the department "Radiology"
    And "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER, EMPLOYEE"
    And I am signed in as "rui"
    When I set the placement of "paula" to department "Radiology" and roles "EMPLOYEE"
    Then the response status is 200
    And the response lists roles "CLIENT_MANAGER, EMPLOYEE"
    And every membership row of "paula" in "Org A" has department "Radiology"
    And the CLIENT_MANAGER membership of "paula" keeps its organization "Org A" and its creation time

  @TEST_pending @AC2
  Scenario Outline: A client manager cannot set any role other than EMPLOYEE
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "rui"
    When I set the placement of "marta" to department "General" and roles "<roles>"
    Then the response status is 403
    And the error code is "TARGET_NOT_ALLOWED"
    And the membership rows of "marta" are unchanged

    Examples:
      | roles                     |
      | CLIENT_MANAGER            |
      | FLEET_MANAGER             |
      | TECHNICIAN                |
      | ADMIN                     |
      | EMPLOYEE, CLIENT_MANAGER  |
      | EMPLOYEE, ADMIN           |

  @TEST_pending @AC2
  Scenario: A client manager cannot change his own placement or roles
    # Contract: the caller's own subject is refused with 403 TARGET_NOT_ALLOWED. Whether a department-only change of
    # oneself is also refused is not stated explicitly (see README finding F-22-03); this scenario covers a role change.
    Given "rui" also holds the role "EMPLOYEE" in "Org A"
    And I am signed in as "rui"
    When I set the placement of "rui" to department "General" and roles ""
    Then the response status is 403
    And the error code is "TARGET_NOT_ALLOWED"
    And the membership rows of "rui" are unchanged

  @TEST_pending @AC2
  Scenario Outline: A malformed placement is a validation failure and changes nothing
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "rui"
    When I send PUT "/api/v1/memberships/{marta}" with body "<body>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the membership rows of "marta" are unchanged

    Examples:
      | body                                                            |
      | {"roles": ["EMPLOYEE"]}                                         |
      | {"departmentId": "{General}", "roles": ["SUPERVISOR"]}          |
      | {"departmentId": "{General}", "roles": ["EMPLOYEE", "EMPLOYEE"]} |
      | {"departmentId": "not-a-uuid", "roles": ["EMPLOYEE"]}           |
      | not json                                                        |

  @TEST_pending @AC2
  Scenario: The member list shows name, e-mail, department, roles and status of the caller's members only
    Given "Org A" has the department "Cardiology"
    And "marta" is a member of "Org A" in "Cardiology" with roles "EMPLOYEE"
    And "marta" has the profile name "Marta Oliveira" and e-mail "marta@example.test"
    And "bruno" is a member of "Org B" in "General" with roles "EMPLOYEE"
    And I am signed in as "rui"
    When I list the members
    Then the response status is 200
    And the member "marta" is listed with name "Marta Oliveira", e-mail "marta@example.test", department "Cardiology", roles "EMPLOYEE" and status "ACTIVE"
    And the member "rui" is listed with roles "CLIENT_MANAGER"
    And no member of "Org B" is listed

  @TEST_pending @AC2 @depends_WW-86
  Scenario: A deactivated member stays listed, read-only, and cannot be placed (DEC-19)
    Given "Org A" has the department "Cardiology"
    And "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And the account of "marta" is deactivated
    And I am signed in as "rui"
    When I list the members
    Then the member "marta" is listed with status "DEACTIVATED"
    When I set the placement of "marta" to department "Cardiology" and roles "EMPLOYEE"
    Then the response status is 409
    And the error code is "ACCOUNT_DEACTIVATED"
    And the membership rows of "marta" are unchanged

  @TEST_pending @AC2
  Scenario Outline: Only a client manager may use the department and member routes
    # FR-017. ADMIN implies no business authority (ADR 0014); fleet managers and admins change roles only through
    # WW-86's PUT /api/v1/admin/accounts/{subject}/roles. The id in the path exists, so a 403 here leaks nothing.
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in with the single role "<role>"
    When I send "<request>"
    Then the response status is 403
    And the error code is "ACCESS_DENIED"
    And nothing of "Org A" changed

    Examples:
      | role          | request                                 |
      | EMPLOYEE      | GET /api/v1/departments                 |
      | EMPLOYEE      | POST /api/v1/departments                |
      | EMPLOYEE      | GET /api/v1/memberships                 |
      | EMPLOYEE      | PUT /api/v1/memberships/{marta}         |
      | TECHNICIAN    | GET /api/v1/departments                 |
      | TECHNICIAN    | PUT /api/v1/memberships/{marta}         |
      | FLEET_MANAGER | GET /api/v1/departments                 |
      | FLEET_MANAGER | POST /api/v1/departments                |
      | FLEET_MANAGER | GET /api/v1/memberships/{marta}         |
      | FLEET_MANAGER | PUT /api/v1/memberships/{marta}         |
      | ADMIN         | GET /api/v1/departments                 |
      | ADMIN         | POST /api/v1/departments                |
      | ADMIN         | GET /api/v1/memberships                 |
      | ADMIN         | PUT /api/v1/memberships/{marta}         |

  @TEST_pending @AC2
  Scenario: Without credentials the routes answer 401
    When I send "GET /api/v1/departments" without credentials
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"

  @TEST_pending @DEC-08 @wip
  Scenario: Removing CLIENT_MANAGER from one of two client managers is allowed (positive control for the guard)
    # Reached through the shared role-change service, here via WW-86's endpoint, because a client manager cannot
    # remove CLIENT_MANAGER (DEC-07). Valid under the official rules and under the DEC-08 proposal.
    Given "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER, EMPLOYEE"
    And I am signed in as the platform admin
    When I set the roles of account "paula" to ""
    Then the response status is 200
    And the account "paula" holds roles "EMPLOYEE"
    And "rui" is still an active client manager of "Org A"

  @TEST_pending @DEC-08 @pending_po @wip
  Scenario: Removing the last active client manager's role (XD-15a)
    # Official rule: none (FR-C3, FR-M2, UC11 are silent), so this scenario asserts only that no partial change happens.
    # Proposal D-WW22-02 (Pending PO approval, XD-15a) — oracle if accepted:
    #   Then the response status is 409
    #   And the error code is "LAST_CLIENT_MANAGER"
    #   And "rui" still holds roles "CLIENT_MANAGER, EMPLOYEE" and "Org A" still has 1 active client manager
    # Rui also holds EMPLOYEE so that LAST_ROLE (Q14) cannot apply at the same time (see README finding F-22-05).
    Given "rui" also holds the role "EMPLOYEE" in "Org A"
    And I am signed in as the platform admin
    When I set the roles of account "rui" to ""
    Then the outcome is exactly one of these, with no partial change:
      | outcome |
      | the response status is 200 and "rui" holds exactly the roles "EMPLOYEE" |
      | the request is refused and "rui" still holds exactly the roles "CLIENT_MANAGER, EMPLOYEE" |

  @TEST_pending @DEC-08 @pending_po @depends_WW-86 @wip
  Scenario: Deactivating the last active client manager (XD-15a, guard called by WW-86 deactivation)
    # Official rule: none; D-10 allows deactivation without an active trip. Oracle below: no partial change.
    # Proposal D-WW22-02 — oracle if accepted: 409 LAST_CLIENT_MANAGER; account "rui" ACTIVE; memberships unchanged;
    # the identity provider received no disable request.
    Given I am signed in as the platform admin
    When I deactivate the account "rui"
    Then the outcome is exactly one of these, with no partial change:
      | outcome |
      | the response status is 200 and the account "rui" is deactivated with its memberships kept |
      | the request is refused, the account "rui" is active and its memberships are unchanged |

  @TEST_pending @Q14 @pending_po @wip
  Scenario: Removing an employee's only role
    # Official rule: AC2 — the person has exactly the permissions of the set of roles given; the empty set gives none.
    # Proposal Q14 / XD-15c related question (Pending PO approval) — oracle if accepted:
    #   Then the response status is 409
    #   And the error code is "LAST_ROLE"
    #   And the membership rows of "marta" are unchanged
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "rui"
    When I set the placement of "marta" to department "General" and roles ""
    Then the response status is 200
    And "marta" holds no role in "Org A"
    And on her next request "marta" is refused with 403 on "GET /api/v1/demo/employee"

  @TEST_pending @DEC-10 @pending_po @depends_WW-30 @depends_WW-31 @wip
  Scenario: Removing EMPLOYEE from a person with bookings not yet started (XD-15c)
    # Fixed clock 2026-12-07T14:07:00Z. No-show limit 15 min (D-15): the 14:00 booking's start window is open, no trip.
    # Official rule: none on bookings for a role removal; AC2 requires only the role effect. BR19 forbids nothing here.
    # Proposal DEC-10 (Pending PO approval, XD-15c) — oracle if accepted:
    #   And both bookings of "paula" are cancelled, with no charge, and no longer count against "General"'s quota
    #   And the response reports nothing about other members' bookings (no other booking changed)
    Given the clock is "2026-12-07T14:07:00Z"
    And "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER, EMPLOYEE"
    And "paula" has a booking from "2026-12-08T10:00:00Z" to "2026-12-08T11:00:00Z" without a trip
    And "paula" has a booking from "2026-12-07T14:00:00Z" to "2026-12-07T15:00:00Z" without a trip
    And I am signed in as "rui"
    When I set the placement of "paula" to department "General" and roles ""
    Then the response status is 200
    And the member "paula" has roles "CLIENT_MANAGER"
    And no booking of another member changed

  @TEST_pending @DEC-10 @pending_po @depends_WW-87 @wip
  Scenario: Removing EMPLOYEE from a person with a trip in progress (XD-15c)
    # Official rule: none. Oracle below: the trip is never ended by a role change, and no partial change.
    # Proposal DEC-10 — oracle if accepted: 409 ACTIVE_TRIP; "paula" still holds "CLIENT_MANAGER, EMPLOYEE"; her other
    # bookings unchanged.
    Given "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER, EMPLOYEE"
    And "paula" has a trip in progress
    And I am signed in as "rui"
    When I set the placement of "paula" to department "General" and roles ""
    Then the trip of "paula" is still in progress
    And the outcome is exactly one of these, with no partial change:
      | outcome |
      | the response status is 200 and "paula" holds exactly the roles "CLIENT_MANAGER" |
      | the request is refused and "paula" still holds exactly the roles "CLIENT_MANAGER, EMPLOYEE" |

  # ---------------------------------------------------------------------------------------------------------------
  # AC3 — a move keeps existing bookings on the old department; new bookings use the new one (BR19)
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC3 @BR19 @depends_WW-30 @wip
  Scenario: Existing bookings keep their department after a move; new bookings use the new one
    # Example of spec.md User Story 3 and XD-08. Bookings are created through WW-30's real API, never a test-only table.
    # Charge attribution (overtime billed to Cardiology) is asserted by the billing stories, not here.
    Given "Org A" has the departments "Cardiology" and "Radiology"
    And "joao" is a member of "Org A" in "Cardiology" with roles "EMPLOYEE"
    And "joao" has an accepted booking from "2026-12-08T10:00:00Z" to "2026-12-08T11:00:00Z"
    And I am signed in as "rui"
    When I set the placement of "joao" to department "Radiology" and roles "EMPLOYEE"
    Then the response status is 200
    And that booking still has department "Cardiology", is not cancelled and is not deleted
    And at "2026-12-08T10:30:00Z" that booking counts against the quota of "Cardiology" and not of "Radiology"
    When "joao" books from "2026-12-08T12:00:00Z" to "2026-12-08T13:00:00Z"
    Then the new booking has department "Radiology"
    And at "2026-12-08T12:30:00Z" the new booking counts against the quota of "Radiology" and not of "Cardiology"

  @TEST_pending @AC3 @BR19 @depends_WW-30 @wip
  Scenario: A booking that ends exactly at the move instant is not counted after it ends
    # Half-open interval [start, end): BR2/BR19 "until they end".
    Given "Org A" has the departments "Cardiology" and "Radiology"
    And the clock is "2026-12-07T09:30:00Z"
    And "joao" is a member of "Org A" in "Cardiology" with roles "EMPLOYEE"
    And "joao" has an accepted booking from "2026-12-07T09:00:00Z" to "2026-12-07T10:00:00Z"
    And the clock is "2026-12-07T10:00:00Z"
    And I am signed in as "rui"
    When I set the placement of "joao" to department "Radiology" and roles "EMPLOYEE"
    Then that booking still has department "Cardiology"
    And at "2026-12-07T10:00:00Z" that booking counts against no department's quota

  @TEST_pending @AC3
  Scenario: A move changes only the moved person's membership rows
    # Runnable before WW-30: a snapshot of every application table is compared before and after the placement.
    Given "Org A" has the departments "Cardiology" and "Radiology"
    And "joao" is a member of "Org A" in "Cardiology" with roles "CLIENT_MANAGER, EMPLOYEE"
    And I am signed in as "rui"
    When I set the placement of "joao" to department "Radiology" and roles "EMPLOYEE"
    Then the response status is 200
    And every membership row of "joao" in "Org A" has department "Radiology"
    And no row of any table changed except the department of the membership rows of "joao"
    And the department attributed to a new booking of "joao" is "Radiology"

  @TEST_pending @AC3
  Scenario Outline: Moves with nothing to preserve are accepted
    Given "Org A" has the departments "Cardiology" and "Radiology"
    And "joao" is a member of "Org A" in "Cardiology" with roles "EMPLOYEE"
    And "joao" has <bookings>
    And I am signed in as "rui"
    When I set the placement of "joao" to department "<target>" and roles "EMPLOYEE"
    Then the response status is 200
    And the member "joao" has department "<target>"

    Examples:
      | bookings                    | target     |
      | no bookings                 | Radiology  |
      | no bookings                 | Cardiology |
    # Same row as in the test design, split into its own block only to tag it: past bookings need WW-30.
    @depends_WW-30 @wip
    Examples:
      | bookings                    | target     |
      | only bookings in the past   | Radiology  |

  # ---------------------------------------------------------------------------------------------------------------
  # AC4 — no duplicate active membership
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC4
  Scenario: Submitting the same placement twice creates no duplicate and answers with the current state
    Given "Org A" has the department "Cardiology"
    And "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "rui"
    When I set the placement of "marta" to department "Cardiology" and roles "EMPLOYEE"
    And I set the placement of "marta" to department "Cardiology" and roles "EMPLOYEE"
    Then both responses have status 200 and the same body
    And "marta" has exactly 1 membership row with role "EMPLOYEE"
    And "marta" has exactly 1 membership row in total

  @TEST_pending @AC4
  Scenario: Granting EMPLOYEE twice to a person who also holds CLIENT_MANAGER creates one EMPLOYEE row
    Given "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER"
    And I am signed in as "rui"
    When I set the placement of "paula" to department "General" and roles "EMPLOYEE"
    And I set the placement of "paula" to department "General" and roles "EMPLOYEE"
    Then both responses have status 200 and the same body
    And "paula" has exactly 1 membership row with role "EMPLOYEE" and exactly 1 with role "CLIENT_MANAGER"

  @TEST_pending @AC4
  Scenario: The same placement submitted concurrently creates no duplicate
    # Technique and repetitions: concurrency-and-isolation.md, case C-22-01.
    Given "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER"
    And I am signed in as "rui"
    When 2 identical placements of "paula" to department "General" and roles "EMPLOYEE" are submitted at the same time
    Then every response has status 200
    And "paula" has exactly 1 membership row with role "EMPLOYEE"

  @TEST_pending @AC4
  Scenario: Two different placements submitted concurrently leave one consistent department
    # Technique: concurrency-and-isolation.md, case C-22-02.
    Given "Org A" has the departments "Cardiology" and "Radiology"
    And "paula" is a member of "Org A" in "General" with roles "CLIENT_MANAGER, EMPLOYEE"
    When "rui" and a second client manager "teresa" of "Org A" place "paula" at the same time in "Cardiology" and "Radiology"
    Then every membership row of "paula" carries the same department, and it is "Cardiology" or "Radiology"
    And "paula" has exactly 1 membership row with role "EMPLOYEE" and exactly 1 with role "CLIENT_MANAGER"

  # ---------------------------------------------------------------------------------------------------------------
  # AC5 — another organization cannot see or change departments or employees, even by id
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC5
  Scenario: Another organization's manager lists none of them
    Given "Org A" has the department "Cardiology"
    And "marta" is a member of "Org A" in "Cardiology" with roles "EMPLOYEE"
    And I am signed in as "sofia"
    When I list the departments
    Then the response does not mention "Cardiology" nor any department id of "Org A"
    When I list the members
    Then the response does not mention "marta" nor any subject, name or e-mail of "Org A"

  @TEST_pending @AC5
  Scenario: Reading a member of another organization is indistinguishable from an unknown member
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "sofia"
    When I read the member "marta"
    And I read a member with a random subject
    Then both responses have status 404 and error code "MEMBER_NOT_FOUND"
    And both bodies are equal except for "instance"

  @TEST_pending @AC5
  Scenario Outline: Changing a member of another organization is indistinguishable from an unknown member and changes nothing
    # The forbidden-role row checks that the policy refusal (403) does not reveal existence before the tenant lookup:
    # whatever the evaluation order, the answer for "marta" must equal the answer for a random subject.
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And "Org B" has the department "Oncology"
    And I am signed in as "sofia"
    When I send PUT "/api/v1/memberships/{marta}" with body "<body>"
    And I send PUT "/api/v1/memberships/{random subject}" with body "<body>"
    Then both responses have the same status and error code
    And both bodies are equal except for "instance"
    And the membership rows of "marta" are unchanged

    Examples:
      | body                                                       |
      | {"departmentId": "{Oncology}", "roles": ["EMPLOYEE"]}      |
      | {"departmentId": "{Oncology}", "roles": []}                |
      | {"departmentId": "{General of Org A}", "roles": ["EMPLOYEE"]} |
      | {"departmentId": "{Oncology}", "roles": ["CLIENT_MANAGER"]} |

  @TEST_pending @AC5
  Scenario: Placing an own employee in another organization's department is indistinguishable from an unknown department
    Given "Org A" has the department "Cardiology"
    And "bruno" is a member of "Org B" in "General" with roles "EMPLOYEE"
    And I am signed in as "sofia"
    When I set the placement of "bruno" to the department "Cardiology" of "Org A" and roles "EMPLOYEE"
    And I set the placement of "bruno" to a department with a random id and roles "EMPLOYEE"
    Then both responses have status 404 and error code "DEPARTMENT_NOT_FOUND"
    And both bodies are equal except for "instance"
    And the membership rows of "bruno" are unchanged

  @TEST_pending @AC5
  Scenario: An organization id in the creation body is ignored; the department is created in the caller's organization
    Given I am signed in as "sofia"
    When I send POST "/api/v1/departments" with body "{"name": "Intrusion", "organizationId": "{Org A}"}"
    Then the response status is 201
    And the department list of "Org B" contains "Intrusion"
    And the department list of "Org A" does not contain "Intrusion"

  @TEST_pending @AC5
  Scenario: A role refusal does not reveal whether another organization's member exists
    Given "marta" is a member of "Org A" in "General" with roles "EMPLOYEE"
    And I am signed in as "bruno", an employee of "Org B"
    When I read the member "marta"
    And I read a member with a random subject
    Then both responses have status 403 and error code "ACCESS_DENIED"
    And both bodies are equal except for "instance"

  @TEST_pending @AC5
  Scenario: Sign-in, /me and invitations keep working once organization tables have row-level security
    # FR-014 regression: RLS on organization, department, membership and invitation must not break identity flows
    # that run before a tenant scope exists (research R6 bounded system scope).
    Given row-level security is enabled and forced on "organization", "department", "membership" and "invitation"
    And the application connects with a database role without BYPASSRLS
    When "marta" of "Org A" signs in
    Then GET "/api/v1/me" answers 200 with organization "Org A" and roles "EMPLOYEE"
    When "rui" invites "nova@example.test" as "EMPLOYEE" of "Org A" and the invitation is accepted
    Then "nova" is a member of "Org A" in "General" with roles "EMPLOYEE"
