# Draft / Pending independent approval. Designed only: not executed, not approved.
@REQ_WW-85
Feature: Another organization's resources are refused without revealing that they exist (AC4)
  As a client organization
  I want nobody from another organization to read, change or even detect my data
  So that tenant isolation (BR17) holds in every route, in both authentication modes and in the database

  # Independent test design, 2026-12-13. Status: designed, not executed, not approved. Sources as in ww85-ac1-registration.feature.
  # Tags: @TEST_TBD-new-split-of-WW-92-AC4.
  # CENTRAL ORACLE (metamorphic, valid for any status code the PO picks in XD-14 / W85-Q11): for a caller of organization B, the
  # answer to "resource id of organization A" and the answer to "an id that exists nowhere" are the SAME in status, code, headers
  # (except date, request id, instance) and body. Existence of an A resource is never inferable from any response of a B caller.
  #
  # FIXTURE: client organizations "Org-A" and "Org-B"; operator organization "WW-Operator". Vehicles "WW-TEST-8401" (Org-A),
  # "WW-TEST-8402" (Org-B), "WW-TEST-8403" (unallocated). People: "carla.a" and "bruno.b" client managers, "ana.a" employee of Org-A,
  # "felipe.fleet" fleet manager. "ghost-id" is a well-formed id that exists nowhere. Pairs of callers run in cookie and bearer mode.

  Background:
    Given client organizations "Org-A" and "Org-B" and the operator organization "WW-Operator"
    And vehicles "WW-TEST-8401" of "Org-A", "WW-TEST-8402" of "Org-B" and "WW-TEST-8403" unallocated

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @critical
  Scenario Outline: A client manager of B is answered the same for a vehicle of A and for an id that does not exist
    When "bruno.b" as <mode> sends "<method>" for the vehicle "WW-TEST-8401" and then for "ghost-id"
    Then the two answers have the status 404 and the same code "VEHICLE_NOT_FOUND"
    And the two answers have the same body apart from the instance
    And the vehicle "WW-TEST-8401" is unchanged

    Examples:
      | mode   | method |
      | cookie | GET    |
      | bearer | GET    |
      | cookie | HEAD   |
      | bearer | PUT    |

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation
  Scenario: A client manager of B who is also refused the write route cannot learn existence from the order of checks
    When "bruno.b" as cookie sends "PUT" with an invalid body for "WW-TEST-8401" and for "ghost-id"
    Then both answers are 404 with the same code and body, not a validation error for one and 404 for the other

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @critical
  Scenario Outline: List and search routes return only the caller's organization and never mention other organizations
    When "<person>" as <mode> lists the vehicles
    Then the list contains exactly <visible>
    And the response does not mention "<hidden>"

    Examples:
      | person       | mode   | visible                       | hidden       |
      | carla.a      | cookie | WW-TEST-8401                  | WW-TEST-8402 |
      | bruno.b      | bearer | WW-TEST-8402                  | WW-TEST-8401 |
      | carla.a      | bearer | WW-TEST-8401                  | WW-TEST-8403 |
      | felipe.fleet | cookie | WW-TEST-8401, WW-TEST-8402, WW-TEST-8403 | none |

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation
  Scenario: Filters, paging and sorting cannot reach another organization
    When "carla.a" lists the vehicles with the filter "organizationId" of "Org-B"
    Then the list is empty or ignores the filter, and never contains "WW-TEST-8402"
    When "carla.a" asks for a page beyond the end and a sort by a field that exists only for operators
    Then no vehicle of "Org-B" appears and the answer does not differ from the answer of an organization with no vehicles

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation
  Scenario: Organizations are listed by tenant
    When "carla.a" lists the organizations
    Then the list is exactly "Org-A"
    When "bruno.b" lists the organizations
    Then the list is exactly "Org-B"
    When "felipe.fleet" lists the organizations
    Then the list contains "Org-A" and "Org-B" and "WW-Operator" is not offered for provisioning

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @critical
  Scenario: A client manager cannot tell whether another organization exists from the invitation route
    When "carla.a" invites "z@a.example" as "EMPLOYEE" into the id of "Org-B"
    And "carla.a" invites "z@a.example" as "EMPLOYEE" into the id "ghost-id"
    Then the two answers have the same status, code and body apart from the instance
    # FINDING F-08: on origin/main the first answer is 403 ACCESS_DENIED and the second 400 INVALID_REQUEST (existing-access-surface.md),
    # so the pair differs and tells a Client Manager which organization ids exist. Only the equality is the oracle; whether the shared
    # answer is 403 or 404 is the open decision W85-Q11 / XD-14. Decided on 2026-12-14: 403 (W85-Q11).

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation
  Scenario: The shared answer for another organization's id on the invitation route is the decided one
    When "carla.a" invites into the id of "Org-B"
    Then the response status is 403
    # PO decision W85-Q11 (2026-12-14): 403, the documented exception to XD-14.
    And the response does not say "organization" exists or not

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @security
  Scenario: An employee of A cannot learn anything about B even through errors of routes that are not for the employee role
    When "ana.a" as cookie calls "GET /api/v1/vehicles/WW-TEST-8402" and "GET /api/v1/vehicles/ghost-id"
    Then both answers are 403 "ACCESS_DENIED" with the same body

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation
  Scenario: A mutation that targets two organizations at once is refused as a whole
    When "carla.a" invites "q@a.example" as "EMPLOYEE" into "Org-A" with the department of "Org-B"
    Then the response status is 403 or 404 or 400
    And no invitation exists for "q@a.example"
    And the answer does not distinguish an existing department of "Org-B" from a department that exists nowhere

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @critical
  Scenario: A client manager with no organization sees nothing and is never treated as an operator
    Given "orphan.c" holds the role CLIENT_MANAGER with no organization
    When "orphan.c" lists the vehicles and the organizations
    Then the vehicle call answers 403 and the organization list is empty

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @critical
  Scenario: A person who somehow belongs to two client organizations gets no scope at all, never all organizations
    Given "twin.ab" has memberships in "Org-A" and in "Org-B" (a fixture written directly in the database)
    When "twin.ab" lists the vehicles
    Then the response status is 403 or the list is empty, and it is never the union of both organizations
    # Today the rule is "one account, one organization" (PO answer in the decision register). The fixture is a corruption test.

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation
  Scenario: An operator who is also a client manager keeps the operator scope only on operator routes
    Given "felipe.fleet" also holds CLIENT_MANAGER in "Org-A"
    When he lists the vehicles
    Then the list contains the vehicles of every organization
    When he is only a client manager of "Org-A" and lists the vehicles
    Then the list contains only "Org-A" vehicles

  # ---- database level (the safety net, BR17: a forgotten filter returns nothing)

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @critical @integration
  Scenario Outline: Every tenant table hides other organizations even when the query forgets its filter
    Given the application connects with a role that does not bypass row-level security
    And the tenant scope is "<scope>"
    When an unfiltered "SELECT * FROM <table>" runs
    Then the rows returned belong only to "<visible>"
    And an INSERT or UPDATE of a row of another organization is refused

    # One row per tenant-owned table on the stack. WW-85 adds organization_domain (pending). The owning stories add booking, trip,
    # ledger, ticket, department, membership, invitation, account. A table with an organization column and no row here fails the
    # completeness scenario of the matrix file.
    Examples:
      | table               | scope    | visible              |
      | vehicle             | Org-A    | Org-A                |
      | vehicle             | none     | nothing              |
      | vehicle             | operator | every organization   |
      | organization        | Org-A    | Org-A                |
      | invitation          | Org-A    | Org-A                |
      | membership          | Org-A    | Org-A                |
      | department          | Org-A    | Org-A                |
      # organization_domain: out of scope (PO, 2026-12-14), the table does not exist

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @integration
  Scenario: The tenant scope never leaks between requests on a pooled connection
    When a request of "carla.a" ends and a request without any scope runs on the same connection
    Then the second request sees nothing and cannot write

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @out_of_scope @integration
  Scenario: The system-scope lookup of a domain returns the owning organization to the service only
    Given "Org-A" owns the domain "a.example"
    When an anonymous caller registers "ana@a.example"
    Then nothing in the HTTP response, the logs at INFO level, the metrics labels and the e-mail subject names "Org-A" or its id
    And the database user of the lookup can read the domain table only through the one lookup operation

  @TEST_TBD-new-split-of-WW-92-AC4 @AC4 @isolation @security
  Scenario: Another organization's activation link or invitation id is not an access path
    Given a pending invitation of "Org-A" with the id "INV-A"
    When "bruno.b" calls any invitation-related route with the id "INV-A" and then with an id that exists nowhere
    Then the two answers are the same
