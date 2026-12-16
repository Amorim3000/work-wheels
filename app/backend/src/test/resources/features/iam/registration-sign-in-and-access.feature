# WW-85 (registration, sign-in and role-based access). From the independent test design of 2026-12-13,
# specs/WW-85-domain-registration/test-design/features/, with the PO decisions of 2026-12-14 (decisions.md). Expected values
# are those of the design; steps are reworded where this suite has one person per scenario or no controllable clock.
#
# Runs on the real application, PostgreSQL and the real sign-in callback. The identity provider is a stub
# (StubIdentityProvider): real Authentik behaviour is checked by Playwright (app/e2e/tests).
#
# Only scenarios that can run are here (the CI gate refuses skipped tests). Not copied, with the reason and where they are:
#   - AC1b, registration by e-mail domain: out of the MVP (PO, 2026-12-14);
#   - AC1a activation link, e-mail delivery, link used twice, flow without a token: need Authentik and Mailpit
#     (app/e2e/tests/invitations.spec.ts); expiry at 72 hours and re-invitation: ProvisioningIT, InvitationServiceTest;
#   - AC2a home page and navigation per role, wrong password, silent or password sign-in: Playwright;
#   - AC3 every route x role x credential, path variants, completeness: AccessMatrixIT, RouteCoverageIT;
#   - AC4 every route that takes an id, lists and the database level: ExistenceHidingIT, TenantIsolationIT,
#     OrganizationTenantIsolationIT;
#   - AC5 refusal in every synchronization state, unreadable status, races: SignInAndSessionIT, AccountStatusIT;
#     the last client manager: account-administration.feature (WW-86);
#   - AC6 expiry in real time and the message in the page: SignInAndSessionIT, app/e2e/tests/session-expiry.spec.ts.
@REQ_WW-85
Feature: Registration by invitation, sign-in and role-based access (US16)
  As an organization or the operator
  I want only invited people to register, and everyone to reach only what their role and organization allow
  So that nobody else can see or change our data

  Background:
    Given client organizations "Org-A" and "Org-B" with their people

  # ---- AC1a: registration by invitation only

  @TEST_pending @AC1 @AC1a
  Scenario: A valid invitation creates exactly the invited role in the invited organization
    Given "carla.a" invited "ana.new@a.example" as "EMPLOYEE" into "Org-A"
    When the person behind "ana.new@a.example" signs in for the first time with that invitation
    Then the new person holds exactly the role "EMPLOYEE" in "Org-A"
    And the invitation for "ana.new@a.example" is "ACCEPTED"

  @TEST_pending @AC1 @AC1a
  Scenario Outline: Without a valid invitation nobody is registered
    Given "carla.a" invited "ana.new@a.example" as "EMPLOYEE" into "Org-A"
    When somebody signs in with <claim>
    Then that person is refused with 403 on "GET /api/v1/me"
    And no account exists for that person

    Examples:
      | claim                                              |
      | no invitation                                      |
      | an invitation that does not exist                  |
      | the invitation but another e-mail address          |
      | the invitation but the role CLIENT_MANAGER         |
      | the invitation after it expired                    |
      | the invitation after somebody else accepted it     |

  @TEST_pending @AC1 @AC1a
  Scenario Outline: Who may invite which role
    When "<inviter>" invites "new.person@a.example" as "<role>" into "<organization>"
    Then the response status is 201
    And the number of pending invitations for "new.person@a.example" is 1

    Examples:
      | inviter      | role           | organization |
      | root.admin   | FLEET_MANAGER  | WW-Operator  |
      | root.admin   | CLIENT_MANAGER | Org-A        |
      | felipe.fleet | CLIENT_MANAGER | Org-A        |
      | felipe.fleet | TECHNICIAN     | WW-Operator  |
      | carla.a      | EMPLOYEE       | Org-A        |

  @TEST_pending @AC1 @AC1a
  Scenario Outline: Inviting a role outside the inviter's authority is 403 and leaves no trace
    When "<inviter>" invites "new.person@a.example" as "<role>" into "<organization>"
    Then the response status is 403
    And the error code is "ACCESS_DENIED"
    And no invitation, identity or e-mail exists for "new.person@a.example"

    Examples:
      | inviter      | role           | organization |
      | root.admin   | ADMIN          | WW-Operator  |
      | root.admin   | TECHNICIAN     | WW-Operator  |
      | root.admin   | EMPLOYEE       | Org-A        |
      | felipe.fleet | ADMIN          | WW-Operator  |
      | felipe.fleet | FLEET_MANAGER  | WW-Operator  |
      | felipe.fleet | EMPLOYEE       | Org-A        |
      | carla.a      | ADMIN          | Org-A        |
      | carla.a      | FLEET_MANAGER  | WW-Operator  |
      | carla.a      | TECHNICIAN     | WW-Operator  |
      | carla.a      | CLIENT_MANAGER | Org-A        |
      | carla.a      | EMPLOYEE       | Org-B        |
      | ana.a        | EMPLOYEE       | Org-A        |
      | tiago.tech   | TECHNICIAN     | WW-Operator  |

  @TEST_pending @AC1 @AC1a
  Scenario Outline: Someone with several roles may invite the union of their rows and nothing more
    Given "<person>" also holds the role "<second role>"
    When "<person>" invites "new.person@a.example" as "<role>" into "<organization>"
    Then the response status is <status>
    And the number of pending invitations for "new.person@a.example" is <pending>

    Examples:
      | person       | second role | role           | organization | status | pending |
      | felipe.fleet | ADMIN       | FLEET_MANAGER  | WW-Operator  | 201    | 1       |
      | felipe.fleet | ADMIN       | CLIENT_MANAGER | Org-A        | 201    | 1       |
      | felipe.fleet | ADMIN       | TECHNICIAN     | WW-Operator  | 201    | 1       |
      | felipe.fleet | ADMIN       | EMPLOYEE       | Org-A        | 403    | 0       |
      | felipe.fleet | ADMIN       | ADMIN          | WW-Operator  | 403    | 0       |
      | tiago.tech   | ADMIN       | FLEET_MANAGER  | WW-Operator  | 201    | 1       |
      | tiago.tech   | ADMIN       | TECHNICIAN     | WW-Operator  | 403    | 0       |
      | felipe.fleet | TECHNICIAN  | FLEET_MANAGER  | WW-Operator  | 403    | 0       |
      | carla.a      | EMPLOYEE    | EMPLOYEE       | Org-A        | 201    | 1       |
      | carla.a      | EMPLOYEE    | CLIENT_MANAGER | Org-A        | 403    | 0       |

  @TEST_pending @AC1 @AC1a
  Scenario Outline: An invitation with a field outside the contract is refused and leaves no trace
    # PO decision of 2026-12-16 (decisions.md): 400, where such a field used to be ignored.
    When "carla.a" invites "new.person@a.example" into "Org-A" with the extra field "<field>"
    Then the response status is 400
    And the error code is "INVALID_REQUEST"
    And no invitation, identity or e-mail exists for "new.person@a.example"

    Examples:
      | field   |
      | roles   |
      | status  |
      | inviter |

  @TEST_pending @AC1 @AC1a
  Scenario: An address with a live invitation is a conflict that does not name the other organization
    Given "carla.a" invited "ana.new@a.example" as "EMPLOYEE" into "Org-A"
    When "bruno.b" invites "ana.new@a.example" as "EMPLOYEE" into "Org-B"
    Then the response status is 409
    And the error code is "INVITATION_PENDING"
    And the response does not name "Org-A"

  # ---- AC2a: browser sign-in, tokens stay on the server

  @TEST_pending @AC2 @AC2a
  Scenario Outline: After sign-in the session carries exactly the role of the person
    When "<person>" signs in through the browser
    Then the browser is sent to "/app"
    And the session of "<person>" holds exactly the role "<role>"
    And the browser holds one HttpOnly, Secure, SameSite=Lax cookie named "ww_session" and no token

    Examples:
      | person       | role           |
      | felipe.fleet | FLEET_MANAGER  |
      | carla.a      | CLIENT_MANAGER |
      | ana.a        | EMPLOYEE       |
      | tiago.tech   | TECHNICIAN     |
      | root.admin   | ADMIN          |

  @TEST_pending @AC2 @AC2a
  Scenario: The session id changes at sign-in
    When "carla.a" signs in through the browser
    Then the cookie the browser held before the sign-in is anonymous

  # ---- AC2b: machine clients

  @TEST_pending @AC2 @AC2b
  Scenario: A machine client needs no cookie and no CSRF token and creates no session
    When a machine client of "felipe.fleet" posts a vehicle
    Then the response status is 201
    And the response sets no cookie

  @TEST_pending @AC2 @AC2b
  Scenario Outline: A bearer token that breaks a validation rule is refused
    When a machine client calls "GET /api/v1/me" with <token>
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"
    And the response sets no cookie

    Examples:
      | token                                    |
      | a token whose signature is invalid       |
      | an expired token                         |
      | a token from another issuer              |
      | a token with another audience            |
      | an ID token                              |
      | a token with the signature algorithm none |
      | an empty bearer value                    |
      | a malformed bearer value                 |

  @TEST_pending @AC2 @AC2b
  Scenario: A valid cookie never rescues an invalid bearer token
    Given "carla.a" is signed in through the browser
    When that browser also sends a malformed bearer value to "GET /api/v1/me"
    Then the response status is 401

  # ---- AC3a, AC3b, AC3c: 401, 403 and CSRF

  @TEST_pending @AC3 @AC3a
  Scenario Outline: Without a session or a token every protected operation is 401
    When nobody signed in sends "<request>"
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"
    And the response sets no cookie

    Examples:
      | request                      |
      | GET /api/v1/me               |
      | GET /api/v1/vehicles         |
      | POST /api/v1/vehicles        |
      | POST /api/v1/invitations     |
      | GET /api/v1/departments      |
      | GET /api/v1/admin/accounts   |
      | GET /api/v1/does-not-exist   |

  @TEST_pending @AC3 @AC3b
  Scenario Outline: An insufficient role is 403, with a session and with a token
    When "<person>" sends "<request>" with a session and with a token
    Then both answers are 403 with code "ACCESS_DENIED"

    Examples:
      | person       | request                        |
      | ana.a        | GET /api/v1/vehicles           |
      | ana.a        | POST /api/v1/invitations       |
      | carla.a      | POST /api/v1/vehicles          |
      | carla.a      | GET /api/v1/admin/accounts     |
      | tiago.tech   | GET /api/v1/vehicles           |
      | felipe.fleet | GET /api/v1/demo/client        |
      | root.admin   | GET /api/v1/vehicles           |
      | root.admin   | GET /api/v1/does-not-exist     |

  @TEST_pending @AC3 @AC3c
  Scenario Outline: A cookie mutation without a valid CSRF token is refused and changes nothing
    Given "felipe.fleet" is signed in through the browser
    When that browser posts a vehicle with <token>
    Then the response status is 403
    And the error code is "CSRF_TOKEN_REQUIRED"
    And that vehicle does not exist

    Examples:
      | token                           |
      | no CSRF token                   |
      | a random CSRF token             |
      | the CSRF token of another person |

  @TEST_pending @AC3 @AC3c
  Scenario: The same mutation with the token of the session succeeds
    Given "felipe.fleet" is signed in through the browser
    When that browser posts a vehicle with its own CSRF token
    Then the response status is 201

  # ---- AC4: isolation between organizations

  @TEST_pending @AC4
  Scenario: A vehicle of another organization looks like one that does not exist
    Given a vehicle allocated to "Org-B"
    When "carla.a" asks for that vehicle and for one that exists nowhere
    Then both answers are 404 with code "VEHICLE_NOT_FOUND" and the same body

  @TEST_pending @AC4
  Scenario: Inviting into another organization looks like inviting into one that does not exist
    # PO decision W85-Q11 (2026-12-14): 403, the documented exception to "404 for a foreign id".
    When "carla.a" invites into "Org-B" and into an organization that exists nowhere
    Then both answers are 403 with code "ACCESS_DENIED" and the same body

  # ---- AC5: a deactivated account cannot sign in

  @TEST_pending @AC5
  Scenario: A deactivated person is refused although the identity provider still accepts the password
    # PO decision W85-Q9, option B (2026-12-14).
    Given the person "ana.a" is deactivated and the identity provider does not know it yet
    When "ana.a" signs in through the browser
    Then the browser is signed out of the identity provider and returns to "/login?error"
    And that browser holds no session

  @TEST_pending @AC5
  Scenario: An open session and an earlier token lose all authority
    Given "ana.a" is signed in through the browser
    When the person "ana.a" is deactivated and the identity provider does not know it yet
    And "ana.a" sends "GET /api/v1/demo/employee" with a session and with a token
    Then both answers are 403 with code "ACCESS_DENIED"

  @TEST_pending @AC5
  Scenario Outline: Nothing registers a deactivated person again
    Given "carla.a" invited "ana.new@a.example" as "EMPLOYEE" into "Org-A"
    And the person "ana.a" is deactivated and the identity provider does not know it yet
    When "ana.a" signs in through the browser with <claim>
    Then the browser is signed out of the identity provider and returns to "/login?error"
    And "ana.a" is still deactivated with the same memberships

    Examples:
      | claim                  |
      | the ADMIN group        |
      | a pending invitation   |

  # ---- AC6: the session ends

  @TEST_pending @AC6
  Scenario Outline: An idle session ends after 30 minutes
    # The container's own session is made idle; no cookie is removed. PO decision W85-Q10 (2026-12-14).
    Given "carla.a" is signed in through the browser
    When that browser makes no request for <idle>
    And that browser sends "GET /api/v1/vehicles"
    Then the response status is <status>

    Examples:
      | idle                  | status |
      | 29 minutes 55 seconds | 200    |
      | 30 minutes 1 seconds  | 401    |
      | 300 minutes 0 seconds | 401    |

  @TEST_pending @AC6
  Scenario Outline: A session ends 8 hours after its sign-in, however active
    Given "carla.a" signed in through the browser <age> ago
    When that browser sends "GET /api/v1/vehicles"
    Then the response status is <status>

    Examples:
      | age                   | status |
      | 479 minutes 0 seconds | 200    |
      | 481 minutes 0 seconds | 401    |

  @TEST_pending @AC6
  Scenario: After expiry the person must sign in again
    Given "carla.a" is signed in through the browser
    When that browser makes no request for 31 minutes 0 seconds
    And that browser posts a vehicle with its own CSRF token
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"
    When "carla.a" signs in through the browser
    Then the cookie the browser held before the sign-in is anonymous
    And the session of "carla.a" holds exactly the role "CLIENT_MANAGER"
