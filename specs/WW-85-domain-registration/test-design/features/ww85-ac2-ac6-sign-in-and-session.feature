# Draft / Pending independent approval. Designed only: not executed, not approved.
@REQ_WW-85
Feature: Sign-in, role home page, server-side tokens, machine clients and session expiry (AC2, AC6)
  As a registered person or a machine client
  I want to sign in and keep working only while my session is valid
  So that tokens never reach the browser and an ended session always asks me to sign in again

  # Independent test design, 2026-12-13. Status: designed, not executed, not approved. Sources as in ww85-ac1-registration.feature.
  # Tags as there. @TEST_TBD-new-split-of-WW-92-AC2a browser sign-in; -AC2b machine clients; -AC6 session expiry.
  # Time-dependent scenarios use an injectable clock or a short configured timeout; they never sleep for 30 minutes.
  #
  # FIXTURE: one active person per role, each with exactly that role: "felipe.fleet" (FLEET_MANAGER, WW-Operator), "carla.a"
  # (CLIENT_MANAGER, Org-A), "ana.a" (EMPLOYEE, Org-A), "tiago.tech" (TECHNICIAN, WW-Operator), "root.admin" (ADMIN, no organization).
  # Home pages are the five areas of the single-page app. Jira does not list them: the table below is the existing behaviour and
  # needs human confirmation (finding F-06).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"

  # ------------------------------------------------------------------ AC2a: browser

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2 @critical
  Scenario Outline: After sign-in the person lands on the home page of the role and sees only that role's navigation
    When "<person>" signs in through the browser
    Then the browser is at "<home>"
    And the primary navigation has exactly the entries of the role "<role>"
    And "GET /api/v1/me" lists exactly the role "<role>"

    Examples:
      | person     | role           | home            |
      | felipe.fleet | FLEET_MANAGER  | /app/fleet      |
      | carla.a    | CLIENT_MANAGER | /app/client     |
      | ana.a      | EMPLOYEE       | /app/employee   |
      | tiago.tech | TECHNICIAN     | /app/technician |
      | root.admin | ADMIN          | /app/admin      |

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2 @pending_po
  Scenario: A person with two explicit roles gets one defined home page and both navigations
    Given "dora.dual" holds the roles "CLIENT_MANAGER" and "EMPLOYEE" in "Org-A"
    When "dora.dual" signs in through the browser
    Then the browser is at one of the two role areas and the other is reachable from the navigation
    # Finding F-06: no source defines the landing page of a multi-role person; the oracle accepts any of the two, to be decided.

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2 @critical @security
  Scenario: The browser holds one HttpOnly session cookie and never a token
    When "carla.a" signs in through the browser
    Then exactly one cookie named "ww_session" is set by the application
    And that cookie is HttpOnly, SameSite "Lax", and Secure when the site is served over HTTPS
    And no cookie is readable by scripts
    And local storage, session storage and every response body contain no access token, ID token or refresh token
    And no application URL the browser visited contained a token or a session id in its query string

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2 @security
  Scenario: The session id changes at sign-in
    Given an anonymous browser holding the cookie value "S1" issued before sign-in
    When "carla.a" signs in through the browser
    Then the cookie value after sign-in is not "S1"
    And a request carrying "S1" is anonymous

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2 @security
  Scenario: A sign-in callback with an unknown state or a replayed code creates no session
    When the callback is called with an unknown state
    Then no session cookie is set and the person is sent to the sign-in page
    When the callback is called a second time with a code that was already used
    Then no session cookie is set

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2 @security
  Scenario: The authorization request uses PKCE and a fixed redirect address
    When an anonymous browser starts the sign-in
    Then it is redirected to the identity provider's authorization endpoint with a code challenge using S256
    And the redirect address is the configured public address of the application, not a value taken from the request
    And a request that tries to supply another redirect address changes nothing

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2
  Scenario Outline: A wrong password, an unknown person and an empty form are refused without a session
    When a visitor submits <credentials> at the sign-in form
    Then no session cookie is set
    And the message is the same for a wrong password and for an unknown user

    Examples:
      | credentials                        |
      | the user "carla.a" with a wrong password |
      | an unknown user "nobody" with any password |
      | empty fields                       |

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2
  Scenario: A person who signs in with the identity provider but has no membership gets no access
    Given an identity at the identity provider with no invitation and no membership
    When it signs in through the browser
    Then every protected API route answers 403
    And "GET /api/v1/me" answers 403
    And the browser shows the access-denied page

  @TEST_TBD-new-split-of-WW-92-AC2a @AC2
  Scenario: Signing in as another person after sign-out shows the other person and nothing of the first
    Given "carla.a" signed in and signed out
    When "ana.a" signs in through the browser in the same browser
    Then "GET /api/v1/me" shows "ana.a" with role "EMPLOYEE" only
    And no data of "carla.a" is served to this browser

  # ------------------------------------------------------------------ AC2b: machine clients

  @TEST_TBD-new-split-of-WW-92-AC2b @AC2 @critical
  Scenario: A machine client with a valid access token needs no cookie and no CSRF token and creates no session
    Given a machine client with a valid access token of "felipe.fleet"
    When it posts a vehicle with that token and no cookie and no CSRF token
    Then the response status is 201
    And no "Set-Cookie" header is present in the response

  @TEST_TBD-new-split-of-WW-92-AC2b @AC2 @security
  Scenario Outline: A bearer token that does not satisfy the validation rules is refused with 401
    When a machine client calls "GET /api/v1/me" with <token>
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"
    And the content type is "application/problem+json"
    And no "Set-Cookie" header is present in the response

    Examples:
      | token                                             |
      | a token whose signature is invalid                |
      | a token of the right signature that is expired 1 second ago |
      | a token from another issuer                       |
      | a token with another audience                     |
      | an ID token (not an access token) of a real person |
      | a token with the signature algorithm "none"       |
      | an empty bearer value                             |
      | a malformed bearer value                          |

  @TEST_TBD-new-split-of-WW-92-AC2b @AC2 @boundary
  Scenario: A token is accepted until its expiry and refused after it
    Given a valid access token of "carla.a" that expires at "2026-12-14T09:00:10Z"
    When the clock is "2026-12-14T09:00:05Z" and the client calls "GET /api/v1/me"
    Then the response status is 200
    When the clock is "2026-12-14T09:00:15Z" and the client calls "GET /api/v1/me"
    Then the response status is 401

  @TEST_TBD-new-split-of-WW-92-AC2b @AC2
  Scenario: A machine client and a browser session of the same person get the same roles and the same data scope
    Given "carla.a" has a browser session and a valid access token
    When both call "GET /api/v1/me" and "GET /api/v1/vehicles"
    Then the roles, the organization and the vehicle lists are equal

  @TEST_TBD-new-split-of-WW-92-AC2b @AC2 @security
  Scenario: A bearer request is never rescued by a cookie
    Given "carla.a" holds a valid browser session cookie
    When a request carries that cookie and an invalid bearer token
    Then the response status is 401
    # The contract says a request with an Authorization bearer header is handled by the bearer chain only (finding F-10).

  # ------------------------------------------------------------------ AC6: session expiry

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6 @critical
  Scenario Outline: An idle browser session ends at the configured idle timeout
    Given the configured idle timeout is 30 minutes
    And "carla.a" is signed in with a browser session
    When the clock moves forward by <idle> without any request
    And the browser calls "GET /api/v1/vehicles"
    Then the response status is <status>

    Examples:
      | idle              | status |
      | 29 minutes 59 seconds | 200    |
      | 30 minutes 01 seconds | 401    |
      | 5 hours           | 401    |

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6
  Scenario: Activity extends an idle session
    Given the configured idle timeout is 30 minutes
    And "carla.a" is signed in with a browser session
    When the browser calls "GET /api/v1/me" every 20 minutes 4 times
    Then every call answers 200

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6 @critical
  Scenario Outline: After the session ended every call is anonymous and the person is asked to sign in
    Given "carla.a" signed in and the backend session has expired
    When the browser sends <request>
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"
    And no data of "carla.a" is in the response

    Examples:
      | request                                                 |
      | GET /api/v1/vehicles                                    |
      | POST /api/v1/invitations with the old CSRF token        |
      | PUT /api/v1/vehicles/{id} with the old CSRF token       |
      | POST /api/v1/vehicles with no CSRF token                |

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6
  Scenario: The application sends an expired session to the sign-in page with a message
    Given "carla.a" is signed in and the backend session has expired
    When she submits the invitation form in the page
    Then the page shows that the session has expired
    And the browser is at "/login"

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6
  Scenario: Sign-in after expiry is silent while the identity provider session lives and asks for a password after it ended
    Given "carla.a" is signed in and the backend session has expired
    And the identity provider session is still valid
    When she signs in again
    Then she is signed in without typing a password
    Given the identity provider session has also ended
    When she signs in again
    Then she must type her password

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6 @security
  Scenario: An expired session cookie never comes back to life
    Given "carla.a" signed in with the cookie value "S1" and "S1" has expired
    When she signs in again
    Then the new cookie value is not "S1"
    And a request carrying "S1" is anonymous

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6 @pending_po
  Scenario Outline: A session has an absolute age limit even when it is busy
    Given the configured absolute session age is 8 hours
    And "carla.a" is signed in and calls "GET /api/v1/me" every 10 minutes
    When the clock reaches <age> after the sign-in
    And the browser calls "GET /api/v1/me"
    Then the response status is <status>

    # W85-Q10: the absolute limit exists only on an open pull request and is "behaviour change to confirm". The oracle is the PO answer.
    Examples:
      | age                    | status |
      | 7 hours 59 minutes     | 200    |
      | 8 hours 01 minutes     | 401    |

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6
  Scenario: Signing out ends the session at the server and the browser cannot go back to private content
    Given "carla.a" is signed in
    When she signs out with the CSRF token
    Then a request with her old cookie answers 401
    And the identity provider session is ended too
    And going back in the browser shows no authenticated content

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6 @security
  Scenario: Signing out without the CSRF token does nothing
    Given "carla.a" is signed in
    When a page of another site posts to the sign-out route with her cookie and no CSRF token
    Then the response status is 403
    And her session is still valid

  @TEST_TBD-new-split-of-WW-92-AC6 @AC6
  Scenario: Signing out in one tab signs out the others
    Given "carla.a" is signed in in two tabs of one browser
    When she signs out in the first tab
    Then the second tab asks her to sign in on its next call
