# Draft / Pending independent approval. Designed only: not executed, not approved.
@REQ_WW-85
Feature: Registration by invitation or by the organization's e-mail domain (AC1)
  As a person who works for a client organization
  I want to register with an invitation or with my organization's e-mail domain
  So that I can sign in with the role I was given, and nobody else can

  # Independent test design, 2026-12-13. Status: designed, not executed, not approved.
  # Derived from: Jira WW-85 AC1, Product Specification FR-M1, UC11, N5, section 5.2, ADR 0014,
  # and the public contracts in specs/WW-85-domain-registration/contracts/. Oracles are written so that ANY correct implementation
  # satisfies them. plan.md, research.md, data-model.md, test-strategy.md, tasks.md, quickstart.md, handoff.md and
  # review-questions.md were not read.
  #
  # TAGS
  #   @TEST_TBD-new-split-of-WW-92-AC1a   invitation path       @TEST_TBD-new-split-of-WW-92-AC1b   domain path
  #   @pending_po      rule not decided (W85-Q1..Q8). Executable steps assert only what the official AC fixes (a person without invitation
  #                    and without an allocated domain gets no account, no invitation, no mail, no access). The proposed contract
  #                    (202 neutral answer, EMPLOYEE role, default department) is in "# PROPOSAL:" lines and in the scenarios
  #                    tagged @proposal_contract, which are NOT to be implemented until the PO answers.
  #   @pending_afonso  needs a contract that only the story developer can settle.
  #   @isolation @concurrency @critical @security   as usual. @needs_WW-nn: cannot run before that story is on the stack.
  #
  # FIXTURE (synthetic only). Operator organization "WW-Operator". Client organizations "Org-A" (default department "General-A") and
  # "Org-B" (default department "General-B"). People: fleet manager "felipe.fleet", client manager "carla.a" (Org-A), client manager
  # "bruno.b" (Org-B), employee "ana.a" (Org-A). E-mail addresses use *.example only. The mail catcher is the only mail sink.
  # Unless a scenario says otherwise the clock is fixed at 2026-12-14T09:00:00Z.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And client organization "Org-A" with default department "General-A"
    And client organization "Org-B" with default department "General-B"

  # ------------------------------------------------------------------ AC1a: invitation path (behaviour exists on main)

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1 @critical
  Scenario: A valid invitation creates exactly the invited role in the invited organization
    Given "carla.a" is signed in as a client manager of "Org-A"
    When she invites "ana@a.example" as "EMPLOYEE" into "Org-A"
    Then the response status is 201
    And exactly one invitation for "ana@a.example" is pending
    And exactly one e-mail with an activation link is delivered to "ana@a.example"
    When the person behind "ana@a.example" opens the activation link, sets a password and signs in
    Then "ana@a.example" holds exactly the role "EMPLOYEE"
    And "ana@a.example" belongs to "Org-A" and to no other organization
    And the invitation for "ana@a.example" is no longer pending

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1
  Scenario Outline: Who may invite which role (a role not listed for the inviter is refused and nothing is created)
    Given "<inviter>" is signed in as a <inviter role> of "<inviter org>"
    When the inviter invites "new.person@a.example" as "<invited role>" into "<target org>"
    Then the response status is <status>
    And <effect>

    # PROPOSAL: expected values are the existing behaviour described by the story contract "existing-access-surface"; no approved
    # text lists the inviter matrix, so a human must approve this table (finding F-07).
    Examples:
      | inviter    | inviter role   | inviter org | invited role   | target org  | status | effect                                       |
      | carla.a    | client manager | Org-A       | EMPLOYEE       | Org-A       | 201    | one invitation is pending                    |
      | carla.a    | client manager | Org-A       | CLIENT_MANAGER | Org-A       | 403    | no invitation is created                     |
      | carla.a    | client manager | Org-A       | ADMIN          | Org-A       | 403    | no invitation is created                     |
      | carla.a    | client manager | Org-A       | EMPLOYEE       | Org-B       | 403    | no invitation is created                     |
      | felipe.fleet | fleet manager | WW-Operator | CLIENT_MANAGER | Org-A       | 201    | one invitation is pending                    |
      | felipe.fleet | fleet manager | WW-Operator | TECHNICIAN     | WW-Operator | 201    | one invitation is pending                    |
      | felipe.fleet | fleet manager | WW-Operator | ADMIN          | WW-Operator | 403    | no invitation is created                     |
      | ana.a      | employee       | Org-A       | EMPLOYEE       | Org-A       | 403    | no invitation is created                     |

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1 @security
  Scenario: A client manager cannot choose the role or organization by adding fields the contract does not define
    Given "carla.a" is signed in as a client manager of "Org-A"
    When she posts an invitation for "x@a.example" with the extra field "roles": ["ADMIN"]
    Then the response status is 400
    And the error code is "INVALID_REQUEST"
    And no invitation for "x@a.example" exists

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1
  Scenario: The activation link works once and then never again
    Given a pending invitation for "ana@a.example" as "EMPLOYEE" in "Org-A"
    And the person behind "ana@a.example" has activated and signed in
    When another person opens the same activation link
    Then the flow does not continue
    And no second account exists for the link

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1 @boundary
  Scenario Outline: An invitation is valid for 72 hours
    Given a pending invitation for "ana@a.example" created at "2026-12-14T09:00:00Z"
    When the clock moves to "<instant>"
    And the person behind "ana@a.example" opens the activation link and signs in
    Then the invitation is <outcome>

    # The exact instant 72h00m00s is not decided by any source (finding F-05): it is left out on purpose.
    Examples:
      | instant              | outcome  |
      | 2026-12-17T08:59:59Z | accepted |
      | 2026-12-17T09:00:01Z | refused  |
      | 2026-12-20T09:00:00Z | refused  |

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1
  Scenario: A new invitation to the same address after expiry replaces the old one and the old link stays dead
    Given a pending invitation for "ana@a.example" created at "2026-12-14T09:00:00Z"
    And the clock moves to "2026-12-18T09:00:00Z"
    When "carla.a" signs in as a client manager of "Org-A" and invites "ana@a.example" as "EMPLOYEE" into "Org-A"
    Then the response status is 201
    And the first activation link is refused
    And the second activation link is accepted

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1
  Scenario: A second pending invitation for an address with a live invitation is a conflict
    Given a pending invitation for "ana@a.example" as "EMPLOYEE" in "Org-A"
    When "felipe.fleet" signs in as a fleet manager and invites "ana@a.example" as "CLIENT_MANAGER" into "Org-B"
    Then the response status is 409
    And the error code is "INVITATION_PENDING"
    And the pending invitation of "ana@a.example" is still "EMPLOYEE" in "Org-A"

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1
  Scenario: An address that already has an account cannot be invited again
    Given "ana@a.example" has an account in "Org-A"
    When "carla.a" signs in as a client manager of "Org-A" and invites "ana@a.example" as "EMPLOYEE" into "Org-A"
    Then the response status is 409
    And the error code is "IDENTITY_EXISTS"

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1 @security @critical
  Scenario: A person who changes the e-mail address in the identity provider before the first sign-in gets no membership
    Given a pending invitation for "ana@a.example" as "EMPLOYEE" in "Org-A"
    When the person activates the link and changes the account e-mail to "attacker@evil.example" before the first sign-in
    And signs in
    Then no membership exists for that identity
    And a call to "GET /api/v1/me" is answered 403
    And the invitation for "ana@a.example" is still pending or is refused, but never bound to "attacker@evil.example"

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1 @security
  Scenario: A token that merely claims an invitation id, role or organization does not create a membership
    Given an identity with no membership and a token claiming role "CLIENT_MANAGER" and an invitation id that does not exist
    When it calls "GET /api/v1/vehicles" as a bearer
    Then the response status is 403
    And no membership was created for the identity

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1
  Scenario: Someone without an invitation cannot continue the activation flow
    When a visitor opens the activation flow without a token
    Then the flow does not continue
    And no account is created

  @TEST_TBD-new-split-of-WW-92-AC1a @AC1 @isolation
  Scenario: The conflict for an address invited by Org-A does not tell Org-B who invited it
    Given a pending invitation for "ana@a.example" as "EMPLOYEE" in "Org-A"
    When "bruno.b" signs in as a client manager of "Org-B" and invites "ana@a.example" as "EMPLOYEE" into "Org-B"
    Then the response status is 409 with code "INVITATION_PENDING"
    And the response does not mention "Org-A"
    # PO decision W85-Q16 option A (2026-12-14): the global conflict stays and is an accepted limitation. The first oracle of this
    # design asked for isolation (finding F-09); it was replaced by the decision. The answer still never names the organization.

  # ------------------------------------------------------------------ AC1b: domain path: OUT OF SCOPE (PO, 2026-12-14), not built

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @critical
  Scenario: An address of a domain nobody owns gets no account, no invitation and no mail
    Given no organization owns the domain "other.example"
    And no invitation exists for "bob@other.example"
    When "bob@other.example" asks to register
    Then no account exists for "bob@other.example"
    And no invitation exists for "bob@other.example"
    And no e-mail is delivered to "bob@other.example"
    And "bob@other.example" cannot obtain any role by signing in
    # PROPOSAL: the answer is 202 with the same body as for an eligible address (W85-Q6, contracts/registration-api.md).

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @proposal_contract
  Scenario: Refused and accepted registrations are indistinguishable from the response
    Given "Org-A" owns the domain "a.example"
    And no organization owns the domain "other.example"
    When "ana@a.example" asks to register
    And "bob@other.example" asks to register
    Then both responses have the same status, the same body and the same headers except date and request id

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @proposal_contract
  Scenario: An address of an allocated domain receives one activation link and gets only the EMPLOYEE role
    Given "Org-A" owns the domain "a.example"
    And no account and no invitation exist for "ana@a.example"
    When "ana@a.example" asks to register with name "Ana Silva"
    Then exactly one e-mail with an activation link is delivered to "ana@a.example"
    And no membership exists for "ana@a.example" yet
    When the person opens the link, sets a password and signs in
    Then "ana@a.example" holds exactly the role "EMPLOYEE" in "Org-A" and in its default department "General-A"
    And "ana@a.example" holds no other role in any organization

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security @critical
  Scenario Outline: Domain matching works on the normalized domain and never on a partial or look-alike string
    Given "Org-A" owns the domain "a.example"
    When "<address>" asks to register
    Then <result>

    # Oracle: the domain compared is the normalized (ASCII, lower case, no trailing dot) domain part of ONE well-formed address.
    # Whether malformed input is answered 400 or neutrally is pending (W85-Q6); "no mail, no account" holds for every refused row.
    Examples:
      | address                       | result                                          |
      | ana@a.example                 | a link is sent                                  |
      | Ana@A.EXAMPLE                 | a link is sent to the address in lower case     |
      | ana@a.example.                | no account, no invitation, no mail are created  |
      | ana@sub.a.example             | no account, no invitation, no mail are created  |
      | ana@xa.example                | no account, no invitation, no mail are created  |
      | ana@a.example.evil.example    | no account, no invitation, no mail are created  |
      | ana@a.example@evil.example    | no account, no invitation, no mail are created  |
      | "ana@evil.example"@a.example  | no account, no invitation, no mail are created  |
      | ana@a.exampIe                 | no account, no invitation, no mail are created  |
      | ana@а.example                 | no account, no invitation, no mail are created  |
      |  ana@a.example                | a link is sent to the trimmed address           |
      | ana@a.example%0Abcc:x@evil.example | no account, no invitation, no mail are created |

    # Row notes: "a.exampIe" has a capital I for the letter l; "а" in the second-last row is Cyrillic U+0430; the first row with a
    # leading space tests trimming; the last row tests header injection. The mail goes to ONE recipient only.

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security
  Scenario Outline: An internationalized domain is compared by its ASCII form
    Given "Org-A" owns the domain "<allocated>"
    When "ana@<written>" asks to register
    Then <result>

    Examples:
      | allocated         | written            | result                                        |
      | xn--hospital-9wa.example | hospitál.example | a link is sent                          |
      | xn--hospital-9wa.example | HOSPITÁL.example | a link is sent                          |
      | hospital.example  | hospitál.example   | no account, no invitation, no mail are created |
      | hospital.example  | hospital.exаmple   | no account, no invitation, no mail are created |

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope
  Scenario: A single address longer than the limit is refused before any lookup
    When an address of 255 characters in an allocated domain asks to register
    Then no account, no invitation and no mail are created
    # PROPOSAL: 400 INVALID_REQUEST (limit 254, contracts/registration-api.md). Boundary: 254 accepted, 255 refused.

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @proposal_contract
  Scenario: Unknown fields in the registration body are refused so that nobody can ask for a role or an organization
    Given "Org-A" owns the domain "a.example"
    When "mallory@a.example" asks to register with the extra fields "role": "ADMIN" and "organizationId": "Org-B"
    Then the response status is 400
    And the error code is "INVALID_REQUEST"
    And no invitation and no account exist for "mallory@a.example"

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security @critical
  Scenario: The registration request never reveals whether an address already has an account
    Given "ana@a.example" has an active account in "Org-A"
    And "Org-A" owns the domain "a.example"
    When "ana@a.example" asks to register
    Then no second account, no invitation and no mail are created
    And the answer is identical to the answer for a domain nobody owns

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security
  Scenario: A deactivated person who registers again stays deactivated
    Given "ana@a.example" has a deactivated account in "Org-A"
    And "Org-A" owns the domain "a.example"
    When "ana@a.example" asks to register
    Then no invitation and no mail are created
    And "ana@a.example" still cannot use any protected route

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope
  Scenario Outline: An explicit invitation and the domain path meet on the same address
    Given "Org-A" owns the domain "a.example"
    And a pending invitation for "ana@a.example" as "<role>" in "<organization>"
    When "ana@a.example" asks to register
    Then the pending invitation of "ana@a.example" is still "<role>" in "<organization>"
    And no second invitation exists for "ana@a.example"

    # Covers "incompatible invitation": other role, other organization, and an invitation to a role the domain path could never give.
    Examples:
      | role           | organization |
      | CLIENT_MANAGER | Org-A        |
      | EMPLOYEE       | Org-B        |
      | TECHNICIAN     | WW-Operator  |

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security @critical
  Scenario: A verified-looking token from the identity provider is not proof of a domain
    Given "Org-A" owns the domain "a.example"
    And an identity at the identity provider with e-mail "mallory@a.example" and the claim email_verified true
    And that identity never used an activation link
    When it signs in and calls "GET /api/v1/me"
    Then the response status is 403
    And no membership exists for that identity

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security @critical
  Scenario: An attacker who asks for the registration of a victim's address gets nothing
    Given "Org-A" owns the domain "a.example"
    And "victim@a.example" has no account
    When the attacker asks to register "victim@a.example"
    Then the activation link is delivered only to "victim@a.example"
    And nothing in the answer to the attacker contains the link, the invitation id or the invitation token
    And the attacker cannot sign in as "victim@a.example"

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security
  Scenario: An activation link of a domain that was later removed from the organization is dead
    Given "Org-A" owns the domain "a.example"
    And "ana@a.example" asked to register and received a link
    When the fleet manager removes "a.example" from "Org-A"
    Then the link of "ana@a.example" is refused
    And no membership exists for "ana@a.example"
    # Pending (finding F-12): the spec proposes revocation in the same transaction as the removal; no approved source says it.

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security
  Scenario: A domain-registered person who later changes the e-mail address keeps the original organization
    Given "ana@a.example" registered through the domain of "Org-A" and signed in once
    And "Org-B" owns the domain "b.example"
    When the e-mail of her identity changes to "ana@b.example" at the identity provider and she signs in again
    Then she still belongs to "Org-A" and to no other organization

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope
  Scenario Outline: The registration route can be switched off and throttled
    When <situation>
    Then the response status is <status>

    # Numbers belong to W85-Q8; only the existence of a limit and its independence of eligibility are asserted.
    Examples:
      | situation                                                                       | status |
      | the feature switch is off and anyone posts a registration                       | 404    |
      | one source sends more registrations than its configured limit within one window | 429    |

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @critical
  Scenario: The throttle answer does not depend on the eligibility of the address
    Given one source has used up its limit
    When it posts one eligible and one ineligible address
    Then both answers are the same 429

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security
  Scenario Outline: The identity provider or the mail service fails during registration
    Given "Org-A" owns the domain "a.example"
    When the <failure> and "ana@a.example" asks to register
    Then the answer is the same as for a successful request
    And no invitation for "ana@a.example" remains pending locally
    And no invitation for "ana@a.example" remains at the identity provider
    And the failure is logged and counted
    And a later request for "ana@a.example" after recovery succeeds

    Examples:
      | failure                                              |
      | identity provider is unreachable                     |
      | identity provider times out after creating the invitation |
      | mail service refuses the message                     |
      | database commit fails after the mail was sent        |

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @security
  Scenario: Registration is refused for a public mailbox domain that was allocated by mistake
    When the fleet manager tries to allocate "gmail.com" to "Org-A"
    Then the response status is 422
    And the error lists field "domains[0]"
    And "gmail.com" is owned by no organization
    # PROPOSAL only (W85-Q4 deny list). If the PO rejects a deny list this scenario is dropped.

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @isolation
  Scenario: A domain belongs to one organization only
    Given "Org-A" owns the domain "a.example"
    When the fleet manager allocates "A.Example" to "Org-B"
    Then the response status is 409
    And the error code is "DOMAIN_TAKEN"
    And "a.example" is still owned by "Org-A" only

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @isolation @security
  Scenario: Only the fleet manager sees that a domain is taken
    Given "Org-A" owns the domain "a.example"
    When "bruno.b" signs in as a client manager of "Org-B" and tries to allocate "a.example" to "Org-B"
    Then the response status is 403
    And the response does not mention "Org-A"

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @isolation
  Scenario Outline: Domain allocation access follows role and tenant
    Given "Org-A" owns the domain "a.example"
    When <caller> reads or writes the domains of "<target>" as described in "<call>"
    Then the response status is <status>

    Examples:
      | caller                       | target | call                     | status |
      | an anonymous caller          | Org-A  | GET email-domains        | 401    |
      | "felipe.fleet" (fleet manager) | Org-A | GET email-domains       | 200    |
      | "carla.a" (client manager of Org-A) | Org-A | GET email-domains  | 200    |
      | "bruno.b" (client manager of Org-B) | Org-A | GET email-domains  | 404    |
      | "bruno.b" (client manager of Org-B) | a random unknown id | GET email-domains | 404 |
      | "carla.a" (client manager of Org-A) | Org-A | PUT email-domains  | 403    |
      | "ana.a" (employee of Org-A)  | Org-A  | GET email-domains        | 403    |
      | the administrator            | Org-A  | PUT email-domains        | 403    |
      | "felipe.fleet" (fleet manager) | Org-A | PUT without CSRF token (browser) | 403 |
      | "felipe.fleet" (fleet manager) | Org-A | PUT with CSRF token (browser)    | 200 |
      | "felipe.fleet" (fleet manager) | Org-A | PUT as a bearer, no CSRF token   | 200 |

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @isolation
  Scenario: The 404 for another organization's domain list has the same body as for an unknown id
    When "bruno.b" reads the domains of "Org-A" and then of a random unknown id
    Then both answers have the same status and the same body apart from the instance

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @concurrency
  Scenario: Two simultaneous registrations for one address create one invitation and one mail
    Given "Org-A" owns the domain "a.example"
    When 10 identical registration requests for "ana@a.example" arrive at the same time
    Then exactly 1 invitation for "ana@a.example" exists and is pending
    And exactly 1 e-mail is delivered to "ana@a.example"
    And all 10 answers are the same
    # Execution design: concurrency-and-isolation.md, case C1.

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @concurrency @isolation
  Scenario: Two organizations allocating the same domain at the same time end with one owner
    When "Org-A" and "Org-B" are allocated "race.example" in 2 simultaneous requests
    Then exactly 1 of the requests succeeds and 1 answers 409 "DOMAIN_TAKEN"
    And "race.example" has exactly 1 owner in the database
    # Execution design: concurrency-and-isolation.md, case C2.

  @TEST_TBD-new-split-of-WW-92-AC1b @AC1 @out_of_scope @pending_afonso
  Scenario: An invitation and a domain registration for one address arrive at the same time
    Given "Org-A" owns the domain "a.example"
    When "carla.a" invites "ana@a.example" as "EMPLOYEE" while "ana@a.example" asks to register
    Then exactly 1 invitation for "ana@a.example" is pending
    And no person ever holds two memberships created from them
    # Execution design: concurrency-and-isolation.md, case C3.
