# Draft / Pending independent approval. Designed only: not executed, not approved.
@REQ_WW-85
Feature: 401, 403 and CSRF across every protected route group (AC3)
  As the owner of the platform
  I want every route to refuse a missing credential, a wrong role and a forged browser request in the same way
  So that no story can ship a route that bypasses the access rules

  # Independent test design, 2026-12-13. Status: designed, not executed, not approved. Sources as in ww85-ac1-registration.feature.
  # Tags: @TEST_TBD-new-split-of-WW-92-AC3a (401), -AC3b (403), -AC3c (CSRF). The three behaviours of Jira AC3 should be three Xray
  # Tests (finding F-03); if the team keeps one Test per criterion, the three tags merge.
  #
  # THE CALLER KINDS (each scenario that says "every caller kind" runs all of them against the route):
  #   anonymous-browser     no cookie, no Authorization header
  #   garbage-bearer        Authorization: Bearer <malformed or invalid token>
  #   fleet, client, employee, technician, admin   one person per role, each with exactly that role, signed in as
  #   (cookie)              browser session + CSRF token when the method needs one
  #   (bearer)              valid access token, no cookie, no CSRF token
  # ORACLE for a route R with allowed role set A (A comes from the route table of the story that owns R, never from this file's
  # observation of the code):
  #   anonymous-browser, garbage-bearer       -> 401 UNAUTHENTICATED, application/problem+json, no Set-Cookie with a session
  #   a role in A, either mode                -> not 401 and not 403 (a business status is possible: 200, 201, 404 for a missing id...)
  #   a role not in A, either mode            -> 403 ACCESS_DENIED, application/problem+json, nothing changed
  # A route whose role set A is empty (no rule) behaves as "every authenticated caller gets 403".
  # Route groups below marked @needs_WW-nn exist only when that story is on the stack. Their allowed sets are an OPEN TABLE: the owner
  # story fills the "allowed" column from its own acceptance criteria. The completeness scenario at the end fails when a route has no row.
  #
  # FIXTURE: as in the other features. A client-manager "carla.a" of Org-A owns a vehicle "WW-TEST-8501" of Org-A.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And a vehicle "WW-TEST-8501" allocated to "Org-A"

  # ------------------------------------------------------------------ AC3a: no credential -> 401

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3 @critical
  Scenario Outline: A request with no credential or a garbage credential is 401 on every protected route
    When an anonymous browser and a garbage bearer each call "<method> <path>"
    Then both responses have status 401
    And the error code is "UNAUTHENTICATED"
    And the content type is "application/problem+json"
    And the body contains no stack trace, no class name, no route list and no role name
    And no session cookie is set

    Examples: main
      | method | path                          |
      | GET    | /api/v1/me                    |
      | GET    | /api/v1/demo/fleet            |
      | GET    | /api/v1/demo/client           |
      | GET    | /api/v1/demo/employee         |
      | GET    | /api/v1/demo/technician       |
      | GET    | /api/v1/vehicles              |
      | GET    | /api/v1/vehicles/WW-8501-ID   |
      | HEAD   | /api/v1/vehicles              |
      | POST   | /api/v1/vehicles              |
      | PUT    | /api/v1/vehicles/WW-8501-ID   |
      | POST   | /api/v1/invitations           |
      | POST   | /api/v1/organizations         |
      | GET    | /api/v1/organizations         |
      | GET    | /actuator/env                 |
      | GET    | /actuator/metrics             |

    @needs_WW-22 @needs_WW-86 @needs_WW-30 @needs_WW-87 @needs_WW-88 @needs_WW-116 @needs_WW-105
    Examples: other stories (route paths are the paths of each story's contract, one row per route and method)
      | method | path                                   |
      | GET    | every route of departments and memberships |
      | POST   | every route of accounts administration (/api/v1/admin/**) |
      | GET    | every route of tickets and technician tickets |
      | GET    | every route of hubs                    |
      | POST   | every route of bookings                |
      | POST   | every route of trips                   |
      | GET    | every route of dashboards and reporting |

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3
  Scenario Outline: The public routes need no credential and expose no business data
    When an anonymous browser calls "GET <path>"
    Then the response status is 200
    And the body contains no organization, person, vehicle or booking data

    Examples:
      | path                  |
      | /api/v1/status        |
      | /actuator/health      |
      | /actuator/info        |
      | /v3/api-docs          |
      | /swagger-ui.html      |

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3 @security
  Scenario Outline: A protected route cannot be reached by changing how the path is written
    When an anonymous browser calls "GET <path>"
    Then the response status is never 200
    And the status is 401, 403 or 404

    Examples:
      | path                                   |
      | /api/v1/vehicles/                      |
      | /api/v1//vehicles                      |
      | /API/V1/VEHICLES                       |
      | /api/v1/vehicles.json                  |
      | /api/v1/vehicles;jsessionid=x          |
      | /api/v1/vehicles/%2e%2e/me             |
      | /api/v1/./vehicles                     |
      | /api/v1/status/../vehicles             |
      | /api/v1/%76ehicles                     |
      | /actuator/health/../env                |

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3 @security
  Scenario Outline: The same path variants do not widen the access of a role that is not allowed
    When "ana.a" (employee) as <mode> calls "GET <path>"
    Then the response status is never 200

    Examples:
      | mode    | path                         |
      | cookie  | /api/v1/vehicles/            |
      | bearer  | /api/v1/vehicles;x=y         |
      | cookie  | /api/v1/demo/fleet/          |
      | bearer  | /api/v1/demo//fleet          |

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3
  Scenario Outline: An unlisted route or method is denied by default, with 401 for nobody and 403 for everybody who signed in
    When <caller> calls "<method> <path>"
    Then the response status is <status>

    Examples:
      | caller                   | method | path                           | status |
      | an anonymous browser     | GET    | /api/v1/does-not-exist         | 401    |
      | "carla.a" as cookie      | GET    | /api/v1/does-not-exist         | 403    |
      | "carla.a" as bearer      | GET    | /api/v1/does-not-exist         | 403    |
      | "root.admin" as cookie   | GET    | /api/v1/does-not-exist         | 403    |
      | "felipe.fleet" as bearer | DELETE | /api/v1/vehicles/WW-8501-ID    | 403    |
      | "felipe.fleet" as bearer | PATCH  | /api/v1/vehicles/WW-8501-ID    | 403    |
      | "felipe.fleet" as bearer | DELETE | /api/v1/organizations          | 403    |
      | "felipe.fleet" as bearer | TRACE  | /api/v1/vehicles               | 403    |
      | "felipe.fleet" as bearer | PUT    | /api/v1/invitations            | 403    |

    # Finding F-04: AC3 says "no session or token returns 401"; the contract says an unlisted route is 403. For an ANONYMOUS caller
    # the AC wins (401) because nothing is revealed; the existing test only covers the authenticated 403.

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3 @pending_afonso
  Scenario: Preflight and OPTIONS requests do not open the API
    When a browser from another origin sends an OPTIONS preflight for "POST /api/v1/vehicles"
    Then the response grants no cross-origin access to a credentialed request from that origin
    # Finding F-11: no source states the CORS policy; the oracle is the weakest one that is safe for any policy.

  # ------------------------------------------------------------------ AC3b: wrong role -> 403

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @critical
  Scenario Outline: Every caller kind gets the status its role earns on each route
    When every caller kind calls "<method> <path>"
    Then the roles "<allowed>" are neither 401 nor 403
    And every other signed-in role gets 403 "ACCESS_DENIED" in cookie mode and in bearer mode
    And a 403 changes nothing in the database

    Examples: main
      | method | path                        | allowed                                        |
      | GET    | /api/v1/me                  | FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN, ADMIN |
      | GET    | /api/v1/demo/fleet          | FLEET_MANAGER                                  |
      | GET    | /api/v1/demo/client         | CLIENT_MANAGER                                 |
      | GET    | /api/v1/demo/employee       | EMPLOYEE                                       |
      | GET    | /api/v1/demo/technician     | TECHNICIAN                                     |
      | GET    | /api/v1/vehicles            | FLEET_MANAGER, CLIENT_MANAGER                  |
      | HEAD   | /api/v1/vehicles            | FLEET_MANAGER, CLIENT_MANAGER                  |
      | GET    | /api/v1/vehicles/{id}       | FLEET_MANAGER, CLIENT_MANAGER                  |
      | HEAD   | /api/v1/vehicles/{id}       | FLEET_MANAGER, CLIENT_MANAGER                  |
      | POST   | /api/v1/vehicles            | FLEET_MANAGER                                  |
      | PUT    | /api/v1/vehicles/{id}       | FLEET_MANAGER                                  |
      | POST   | /api/v1/invitations         | ADMIN, FLEET_MANAGER, CLIENT_MANAGER           |
      | POST   | /api/v1/organizations       | FLEET_MANAGER                                  |
      | GET    | /api/v1/organizations       | ADMIN, FLEET_MANAGER, CLIENT_MANAGER           |
      | GET    | /actuator/env               | FLEET_MANAGER, ADMIN                           |
      | GET    | /actuator/metrics           | FLEET_MANAGER, ADMIN                           |

    # Existing-test caveat (README): the matrix rows are derived from the route contract; the "allowed" column must be approved by
    # a human because the route table is the only written source for the sets of invitations and organizations (finding F-07).

    @needs_WW-85 @pending_po
    Examples: registration and domain allocation (this story)
      | method | path                                     | allowed                                   |
      | GET    | /api/v1/organizations/{id}/email-domains | FLEET_MANAGER, CLIENT_MANAGER (own organization only) |
      | PUT    | /api/v1/organizations/{id}/email-domains | FLEET_MANAGER                             |

    @needs_WW-22 @needs_WW-86 @needs_WW-30 @needs_WW-31 @needs_WW-87 @needs_WW-88 @needs_WW-116 @needs_WW-105
    Examples: other stories (the owning story supplies method, path and allowed set; WW-85 supplies the rule and the check)
      | method | path                                        | allowed                       |
      | any    | every account administration route          | as WW-86 AC                   |
      | any    | every department and membership route       | as WW-22 AC                   |
      | any    | every booking route (create, modify, cancel, search) | as WW-29, WW-30, WW-31 AC |
      | any    | every trip route (start, end)               | as WW-87, WW-88 AC            |
      | any    | every ticket, technician and hub route      | as WW-105, WW-116 AC          |

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @critical
  Scenario: ADMIN is a technical role and gets no business permission, and no business role gets admin permission
    When "root.admin" as cookie and as bearer calls each business route of the matrix
    Then every call answers 403 except "GET /api/v1/me", "POST /api/v1/invitations", "GET /api/v1/organizations", and the actuator routes
    And no other role can call an account administration route
    # The business routes are those of the matrix whose allowed set contains no ADMIN.

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @security
  Scenario Outline: Roles chosen by the client change nothing
    Given "ana.a" is an employee signed in as <mode>
    When the request also carries <attempt>
    And it calls "GET /api/v1/demo/fleet"
    Then the response status is 403

    Examples:
      | mode   | attempt                                         |
      | cookie | the cookie "roles=ROLE_ADMIN"                   |
      | cookie | the header "X-Roles: FLEET_MANAGER"             |
      | cookie | the query parameter "?role=FLEET_MANAGER"       |
      | bearer | a second Authorization header with a fleet token |
      | bearer | the header "X-Forwarded-User: felipe.fleet"     |
      | cookie | the header "X-Organization-Id" of Org-B         |

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3
  Scenario: A 403 never says which role would have been enough
    When "ana.a" (employee) calls "GET /api/v1/vehicles"
    Then the response status is 403
    And the body contains no role name and no organization name

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3
  Scenario Outline: The order of the checks is fixed
    When <situation>
    Then the response status is <status>
    And the error code is "<code>"

    Examples:
      | situation                                                                                      | status | code                |
      | an anonymous browser asks for a vehicle id that does not exist                                 | 401    | UNAUTHENTICATED     |
      | an employee asks for a vehicle of Org-A                                                        | 403    | ACCESS_DENIED       |
      | an employee asks for a vehicle id that does not exist                                          | 403    | ACCESS_DENIED       |
      | a client manager of Org-B asks for a vehicle of Org-A                                          | 404    | VEHICLE_NOT_FOUND   |
      | a client manager of Org-B asks for a vehicle id that does not exist                            | 404    | VEHICLE_NOT_FOUND   |
      | an employee posts to "/api/v1/vehicles" as cookie without the CSRF token                      | 403    | pending (F-02)      |

  # ------------------------------------------------------------------ AC3c: CSRF

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3 @critical
  Scenario Outline: A cookie-authenticated mutation without a valid CSRF token is refused and changes nothing
    Given "felipe.fleet" is signed in as a fleet manager in the browser
    When the browser sends "<method> <path>" with <token>
    Then the response status is 403
    And the error code is "CSRF_TOKEN_REQUIRED"
    And nothing changed in the database

    Examples:
      | method | path                    | token                                           |
      | POST   | /api/v1/vehicles        | no X-XSRF-TOKEN header                          |
      | POST   | /api/v1/vehicles        | an empty X-XSRF-TOKEN header                    |
      | POST   | /api/v1/vehicles        | a random X-XSRF-TOKEN value                     |
      | POST   | /api/v1/vehicles        | the token of another signed-in session          |
      | POST   | /api/v1/vehicles        | the token as a query parameter "_csrf" only     |
      | POST   | /api/v1/vehicles        | the token in the JSON body only                 |
      | POST   | /api/v1/vehicles        | the header "X-CSRF-TOKEN" (wrong name)          |
      | PUT    | /api/v1/vehicles/{id}   | no X-XSRF-TOKEN header                          |
      | POST   | /api/v1/invitations     | no X-XSRF-TOKEN header                          |
      | POST   | /api/v1/organizations   | no X-XSRF-TOKEN header                          |
      | POST   | /logout                 | no X-XSRF-TOKEN header                          |

    # The logout path is the path of the sign-out route in the contract (finding F-13: it is not in the route table).

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3 @critical
  Scenario: The same mutation with the token from GET /api/v1/csrf succeeds
    Given "felipe.fleet" is signed in as a fleet manager in the browser
    When the browser reads the token from "GET /api/v1/csrf" and posts a vehicle with it in "X-XSRF-TOKEN"
    Then the response status is 201

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3
  Scenario Outline: Safe methods need no CSRF token
    Given "felipe.fleet" is signed in as a fleet manager in the browser
    When the browser sends "<method> <path>" without any CSRF token
    Then the response status is 200

    Examples:
      | method | path              |
      | GET    | /api/v1/vehicles  |
      | HEAD   | /api/v1/vehicles  |
      | GET    | /api/v1/me        |

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3 @security
  Scenario: The CSRF token is bound to the session and renewed at sign-in and sign-out
    Given "felipe.fleet" reads the token "T1" before signing in
    When he signs in
    Then a mutation with "T1" is refused with 403 "CSRF_TOKEN_REQUIRED"
    When he reads the new token "T2" and signs out and signs in again
    Then a mutation with "T2" is refused with 403 "CSRF_TOKEN_REQUIRED"

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3
  Scenario: The CSRF endpoint is a browser helper only
    When an anonymous browser calls "GET /api/v1/csrf"
    Then the response status is 200
    And the response carries a token and forbids caching
    When a bearer client calls "GET /api/v1/csrf"
    Then the response status is not 200 with a token
    # Finding F-14: the status for a bearer call to the CSRF helper is not specified.

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3
  Scenario: An anonymous mutation is 401, not a CSRF error
    When an anonymous browser posts "/api/v1/vehicles" without any token
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3
  Scenario: A bearer mutation needs no CSRF token and a cookie request needs it for every unsafe method
    When a bearer client of "felipe.fleet" posts a vehicle without a CSRF token
    Then the response status is 201
    When a cookie session of "felipe.fleet" sends "PUT", "PATCH" and "DELETE" on a vehicle without the CSRF token
    Then every response is 403 (PATCH and DELETE may answer 403 for the missing rule instead)
    And the vehicle is unchanged

  @TEST_TBD-new-split-of-WW-92-AC3c @AC3 @pending_po @proposal_contract
  Scenario: The registration route is the only cookie-chain mutation that needs no CSRF token
    When an anonymous browser posts a well-formed registration without a CSRF token
    Then the response status is 202 or 404 (switch off), never 401 and never 403
    And a signed-in browser posting the same body without a CSRF token also gets 202
    # The exemption is a proposal that needs the security review announced in the spec. The oracle states what the exemption means.

  # ------------------------------------------------------------------ Error format and completeness (FR-016, FR-018)

  @TEST_TBD-new-split-of-WW-92-AC3a @AC3 @critical
  Scenario Outline: Every refusal is RFC 9457 Problem Details with a stable code
    When a caller causes <situation>
    Then the response content type is "application/problem+json"
    And the body has the members "status", "title" and "code"
    And the "status" member equals the HTTP status
    And the "code" member is "<code>"

    Examples:
      | situation                        | code             |
      | no credential                    | UNAUTHENTICATED  |
      | an invalid bearer token          | UNAUTHENTICATED  |
      | a wrong role                     | ACCESS_DENIED    |
      | a missing CSRF token             | CSRF_TOKEN_REQUIRED |
      | an unknown vehicle id            | VEHICLE_NOT_FOUND |
      | a malformed JSON body            | INVALID_REQUEST  |

  @TEST_TBD-new-split-of-WW-92-AC3b @AC3 @critical @completeness
  Scenario: Every route the application serves has a row in the matrix
    Given the list of every request mapping and every security rule of the running application
    When it is compared with the rows of the matrix
    Then no mapping exists without a matrix row
    And no matrix row names a route that the application does not serve
    And every mapping without an explicit security rule answers every caller 401 or 403
    # Mutation target: remove one rule from the security configuration; this scenario must fail.
