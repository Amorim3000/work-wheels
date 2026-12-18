# WW-23 (configure quotas and rules of use). Copied from specs/WW-23-rules-of-use/test-design/WW-23.feature, the independent
# test design of 2026-12-11, without changing any scenario, example or expected value of the scenarios kept.
# Implementation went ahead on the developer's authorization with the QA Manual §2.3 approval of spec.md and plan.md
# still pending (see specs/WW-23-rules-of-use/handoff.md); these scenarios do not stand in for that approval.
#
# Oracles: Table 3.1 defaults; BR2 (F accepted, F + 1 refused); BR11; BR23 with the §3.2.4 example; XD-14 codes. Never
# derived from code. @pending_po scenarios run the provisional behaviour the spec documents (XD-07, RQ-08, RQ-05); they
# prove that behaviour, not the PO decision.
#
# Only the scenarios that can run now are here: the CI quality gate refuses skipped tests, so nothing is tagged @wip.
# These stay in the test design (not executed) until their dependency exists:
#   - Scenario: A department created later starts with quota F and does not follow the fleet afterwards (WW-22: runs in the integrated stack, see WW-22 PR #110)
#   - Scenario: A rule change applies only to bookings accepted after it (WW-29/WW-30 booking)
#   - Scenario: A member never sees or gets a vehicle of a type not allowed for the department (Jira AC3) (WW-29/WW-30 booking)
#   - Scenario: A quota lowered below current use is saved and existing bookings are untouched (WW-29/WW-30 booking)
# Fixtures: allocation (WW-13), deallocation (WW-91) and parked vehicles have no product operation yet, so they are rows
# written through the repository (as in hubs.feature). Synthetic data only.
@REQ_WW-23
Feature: Configure quotas and rules of use (WW-23)
  As a client manager
  I want to set department quotas, rules of use, vehicle-type restrictions and hub rule capacities
  So that my organization shares its vehicles the way it decides, within the operator's limits

  Background:
    Given the client organizations "Client A" and "Client B" exist
    And "Client A" has the departments "General" and "Administration"
    And I am signed in as a client manager of "Client A"

  # ---------------------------------------------------------------------------------------------------------------
  # AC1 - quota between 0 and the allocated vehicles F; above F refused
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-23 @AC1 @TEST_WW-38
  Scenario Outline: A quota between 0 and the allocated vehicles is stored, above is refused
    Given "Client A" has 3 allocated vehicles
    And the department "Administration" has configured quota 2
    When I set the quota of "Administration" to <quota>
    Then the response status is <status>
    And the error code is "<code>"
    And the department "Administration" has configured quota <stored>

    Examples:
      | quota | status | code                   | stored |
      | 0     | 200    | (none)                 | 0      |
      | 3     | 200    | (none)                 | 3      |
      | 4     | 409    | QUOTA_ABOVE_ALLOCATION | 2      |

  @REQ_WW-23 @AC1 @TEST_WW-38
  Scenario: The refusal names the allocated vehicle count
    Given "Client A" has 3 allocated vehicles
    When I set the quota of "Administration" to 4
    Then the response status is 409
    And the error code is "QUOTA_ABOVE_ALLOCATION"
    And the error detail mentions 3 allocated vehicles

  @REQ_WW-23 @AC1 @TEST_WW-38
  Scenario Outline: A malformed quota is a field error and changes nothing
    Given "Client A" has 3 allocated vehicles
    And the department "Administration" has configured quota 2
    When I send a quota of <quota> for "Administration"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "quota"
    And the department "Administration" has configured quota 2

    Examples:
      | quota     |
      | -1        |
      | 1.5       |
      | "x"       |
      | (missing) |

  @REQ_WW-23 @AC1 @TEST_WW-38
  Scenario: Every allocated vehicle counts in F, whatever its state or active flag
    # XD-02: F = 3 = 1 AVAILABLE + 1 MAINTENANCE + 1 RETIRED (still allocated, XD-12 PO decision), one of them inactive.
    Given "Client A" has allocated vehicles: 1 AVAILABLE inactive, 1 MAINTENANCE, 1 RETIRED
    When I set the quota of "Administration" to 3
    Then the response status is 200
    And the department "Administration" has configured quota 3

  @REQ_WW-23 @AC1 @TEST_WW-38
  Scenario: The sum of department quotas may exceed the allocated vehicles
    # XD-07 (Reviewer decision): each department is limited separately.
    Given "Client A" has 10 allocated vehicles
    And "Client A" also has the department "Cardiology"
    When I set the quota of "General", "Administration" and "Cardiology" to 10 each
    Then every response status is 200
    And each of the three departments has configured quota 10

  @REQ_WW-23 @AC1 @TEST_WW-38
  Scenario: The quota read returns configured, allocated and effective values
    Given "Client A" has 10 allocated vehicles
    And the department "Administration" has configured quota 8
    When I read the quota of "Administration"
    Then the response status is 200
    And the quota is configured 8, allocated vehicles 10 and effective 8

  @REQ_WW-23 @AC1 @pending_po @TEST_WW-38
  Scenario Outline: The quota applied never exceeds the allocated vehicles, and the configured value is kept
    # Official BR2: "quota at most the organization's allocated vehicles". XD-07 (Pending PO approval) proposes the
    # mechanism: keep the configured value and apply effective = min(configured, F), recovering by itself when F rises.
    # F changes are written by fixture (deallocation exists only through WW-91's removal confirmation, XD-12).
    Given "Client A" has 10 allocated vehicles
    And the department "Administration" has configured quota 8
    When the allocated vehicles of "Client A" become <F>
    And I read the quota of "Administration"
    Then the quota is configured 8, allocated vehicles <F> and effective <effective>

    Examples:
      | F | effective |
      | 6 | 6         |
      | 8 | 8         |
      | 9 | 8         |

  @REQ_WW-23 @AC1 @pending_po @TEST_WW-38
  Scenario: A new organization's General department starts with quota 0
    # FR-003 initial value = F at department creation (Reviewer decision, XD-07). Consequence Pending PO approval
    # (XD-07): General is created when F = 0, so nobody can book after an allocation until the quota is raised.
    # Option (b) (raise General with the fleet while it still equals the old F) would change the last line to 10.
    Given I am signed in as a fleet manager
    And I create a client organization named "Clinica Norte"
    And "Clinica Norte" receives 10 allocated vehicles
    When a client manager of "Clinica Norte" reads the quota of its "General" department
    Then the quota is configured 0, allocated vehicles 10 and effective 0

  # ---------------------------------------------------------------------------------------------------------------
  # AC2 - rules of use: defaults, change within limits, new values apply to new bookings only
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-23 @AC2 @TEST_WW-188
  Scenario: A client organization starts with the Table 3.1 defaults
    When I read the rules of "Client A"
    Then the response status is 200
    And the rules are maximum duration 120 minutes, minimum battery 20 percent, turnaround 10 minutes and no-show 15 minutes
    And the deposit is 1000 cents in "EUR"

  @REQ_WW-23 @AC2 @TEST_WW-188
  Scenario: Changing a rule stores it, returns it in the rules query and increases the version
    Given the rules of "Client A" are at version v
    When I change the maximum duration of "Client A" to 90 minutes with version v
    Then the response status is 200
    And the rules are maximum duration 90 minutes, minimum battery 20 percent, turnaround 10 minutes and no-show 15 minutes
    And the rules version is greater than v
    And the published rules for "Client A" have maximum duration 90 minutes and the same version

  @REQ_WW-23 @AC2 @TEST_WW-188
  Scenario Outline: Technical domain of the four rules (until the PO sets product limits)
    # FR-007 technical domain (Engineering recommendation): whole minutes, max duration >= 1, turnaround >= 0,
    # no-show >= 1, minimum battery 0..100. Not product limits (XD-21).
    When I change the <rule> of "Client A" to <value> with the current version
    Then the response status is <status>
    And the error code is "<code>"
    And the <rule> of "Client A" is <stored>

    Examples:
      | rule             | value | status | code              | stored |
      | maximum duration | 1     | 200    | (none)            | 1      |
      | maximum duration | 0     | 422    | VALIDATION_FAILED | 120    |
      | maximum duration | 1.5   | 422    | VALIDATION_FAILED | 120    |
      | minimum battery  | 0     | 200    | (none)            | 0      |
      | minimum battery  | 100   | 200    | (none)            | 100    |
      | minimum battery  | -1    | 422    | VALIDATION_FAILED | 20     |
      | minimum battery  | 101   | 422    | VALIDATION_FAILED | 20     |
      | turnaround       | 0     | 200    | (none)            | 0      |
      | turnaround       | -1    | 422    | VALIDATION_FAILED | 10     |
      | no-show          | 1     | 200    | (none)            | 1      |
      | no-show          | 0     | 422    | VALIDATION_FAILED | 15     |

  @REQ_WW-23 @AC2 @TEST_WW-188
  Scenario: A rules change is all or nothing
    # FR-009: one invalid field refuses the whole change.
    When I change the rules of "Client A" to maximum duration 90, minimum battery 101, turnaround 10 and no-show 15 with the current version
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "minBatteryPercent"
    And the rules are maximum duration 120 minutes, minimum battery 20 percent, turnaround 10 minutes and no-show 15 minutes

  @REQ_WW-23 @AC2 @TEST_WW-188
  Scenario: A rules change with a stale version is refused and the other change is kept
    Given the rules of "Client A" are at version v
    And I change the maximum duration of "Client A" to 90 minutes with version v
    When I change the maximum duration of "Client A" to 60 minutes with version v
    Then the response status is 409
    And the error code is "USE_RULES_VERSION_CONFLICT"
    And the maximum duration of "Client A" is 90

  @REQ_WW-23 @AC2 @pending_po @TEST_WW-188
  Scenario: The deposit is not changed by a rules change
    # FR-006: deposit stays at the official EUR 10, not editable in this story (Reviewer decision, listed for PO
    # confirmation in WW-153, RQ-05). What the API does with a depositAmountCents field in the body is not specified
    # (README finding F-06); this scenario asserts only that the stored deposit does not change.
    When I change the rules of "Client A" to maximum duration 90, minimum battery 20, turnaround 10 and no-show 15 with the current version and depositAmountCents 2000
    Then the deposit is 1000 cents in "EUR"

  # ---------------------------------------------------------------------------------------------------------------
  # AC3 - a vehicle type not allowed for a department is never seen or given
  # ---------------------------------------------------------------------------------------------------------------
  # The PO removed department vehicle-type restrictions from the MVP (RQ-08). These scenarios check only that the
  # configuration is stored and validated, so they report to WW-244 (AT-US03-RQ08), a Test deliberately not linked to
  # WW-23 or WW-189: their result is never a PASS of WW-23 AC3. Move them back to WW-189 if RQ-08 returns to scope.

  @REQ_WW-23 @AC3 @pending_po @TEST_WW-244
  Scenario Outline: Department restrictions resolve to the allowed vehicle types (pairwise department x configuration)
    # Deny-list representation, RQ-08: Reviewer decision listed for PO confirmation; Pending PO approval because it
    # changes Jira AC3 (removal of the "Q10" reference). Official part: per department, FR-C1, N9, BR4.
    Given the department "<department>" restricts "<restricted>"
    When I read the vehicle types of "<department>"
    Then the response status is 200
    And the restricted types are "<restricted>" and the allowed types are "<allowed>"

    Examples:
      | department     | restricted               | allowed                  |
      | Administration | (none)                   | ELECTRIC_BIKE, CARGO_BIKE |
      | Administration | CARGO_BIKE               | ELECTRIC_BIKE            |
      | Administration | ELECTRIC_BIKE, CARGO_BIKE | (none)                   |
      | General        | (none)                   | ELECTRIC_BIKE, CARGO_BIKE |
      | General        | ELECTRIC_BIKE            | CARGO_BIKE               |
      | General        | ELECTRIC_BIKE, CARGO_BIKE | (none)                   |

  @REQ_WW-23 @AC3 @TEST_WW-244
  Scenario: A restriction on one department does not affect another
    When I restrict "CARGO_BIKE" for "Administration"
    Then the allowed types of "Administration" are "ELECTRIC_BIKE"
    And the allowed types of "General" are "ELECTRIC_BIKE, CARGO_BIKE"

  @REQ_WW-23 @AC3 @TEST_WW-244
  Scenario: An unknown vehicle type is refused and the restrictions are unchanged
    Given the department "Administration" restricts "CARGO_BIKE"
    When I set the restricted types of "Administration" to "CARGO_BIKE, HOVERBOARD"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the restricted types of "Administration" are "CARGO_BIKE"

  @REQ_WW-23 @AC3 @TEST_WW-244
  Scenario: Setting the same restrictions again returns the current state
    Given the department "Administration" restricts "CARGO_BIKE"
    When I set the restricted types of "Administration" to "CARGO_BIKE"
    Then the response status is 200
    And the restricted types are "CARGO_BIKE" and the allowed types are "ELECTRIC_BIKE"

  # ---------------------------------------------------------------------------------------------------------------
  # AC4 - hub rule capacity: within physical capacity, not below occupancy, BR23 refusal and margin warning
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-23 @AC4 @TEST_WW-190
  Scenario Outline: Rule capacity at most the physical capacity
    Given "Client A" has a hub "North" with physical capacity 5 and no rule capacity
    And "Client A" has 0 allocated vehicles
    When I set the rule capacity of the hub "North" to <rule>
    Then the response status is <status>
    And the error code is "<code>"
    And the hub "North" has rule capacity <stored> and effective capacity <effective>

    Examples:
      | rule | status | code                         | stored | effective |
      | 5    | 200    | (none)                       | 5      | 5         |
      | 6    | 409    | RULE_CAPACITY_ABOVE_PHYSICAL | none   | 5         |
      | -1   | 422    | VALIDATION_FAILED            | none   | 5         |

  @REQ_WW-23 @AC4 @TEST_WW-190
  Scenario Outline: Rule capacity never below the vehicles parked at the hub (BR11)
    # The hub "South" keeps BR23 out of the way: C stays >= 40 >= F = 5.
    Given "Client A" has a hub "North" with physical capacity 10 and no rule capacity
    And "Client A" has a hub "South" with physical capacity 40 and no rule capacity
    And "Client A" has 5 vehicles parked at "North"
    When I set the rule capacity of the hub "North" to <rule>
    Then the response status is <status>
    And the error code is "<code>"
    And the hub "North" has rule capacity <stored>

    Examples:
      | rule | status | code                         | stored |
      | 5    | 200    | (none)                       | 5      |
      | 4    | 409    | HUB_CAPACITY_BELOW_OCCUPANCY | none   |
      | 0    | 409    | HUB_CAPACITY_BELOW_OCCUPANCY | none   |

  @REQ_WW-23 @AC4 @TEST_WW-190
  Scenario Outline: Rule capacity change against 60 allocated vehicles (Product Specification §3.2.4)
    # Start: "North" 50 + "South" 40 = 90 places (no rule), 60 allocated, none parked.
    Given "Client A" has a hub "North" with physical capacity 50 and no rule capacity
    And "Client A" has a hub "South" with physical capacity 40 and no rule capacity
    And "Client A" has 60 allocated vehicles at no hub
    When I set the rule capacity of the hub "South" to <rule>
    Then the response status is <status>
    And the response warnings are "<warnings>"
    And the error code is "<code>"
    And the hub "South" has rule capacity <stored>
    And the sum of effective capacities of "Client A" is <sum after>

    Examples:
      | rule | sum | status | warnings       | code                     | stored | sum after |
      | 30   | 80  | 200    | (none)         | (none)                   | 30     | 80        |
      | 29   | 79  | 200    | HUB_MARGIN_LOW | (none)                   | 29     | 79        |
      | 20   | 70  | 200    | HUB_MARGIN_LOW | (none)                   | 20     | 70        |
      | 10   | 60  | 200    | HUB_MARGIN_LOW | (none)                   | 10     | 60        |
      | 9    | 59  | 409    | (none)         | HUB_CAPACITY_BELOW_FLEET | none   | 90        |

  @REQ_WW-23 @AC4 @TEST_WW-190
  Scenario Outline: Rule capacity 0 only for an empty hub, and only if BR23 still holds
    # FR-014, XD-03.
    Given "Client A" has a hub "North" with physical capacity 20 and no rule capacity
    And "Client A" has a hub "South" with physical capacity <south> and no rule capacity
    And "Client A" has <F> allocated vehicles of which <parked> are parked at "North"
    When I set the rule capacity of the hub "North" to 0
    Then the response status is <status>
    And the error code is "<code>"
    And the hub "North" has effective capacity <effective>

    Examples:
      | south | F  | parked | status | code                         | effective |
      | 40    | 30 | 0      | 200    | (none)                       | 0         |
      | 40    | 30 | 1      | 409    | HUB_CAPACITY_BELOW_OCCUPANCY | 20        |
      | 20    | 30 | 0      | 409    | HUB_CAPACITY_BELOW_FLEET     | 20        |

  @REQ_WW-23 @AC4 @TEST_WW-190
  Scenario: Clearing the rule capacity makes the effective capacity the physical one, still warning if the margin is low
    # C goes from 50 + 15 = 65 to 50 + 20 = 70; 0.75 x 70 = 52.5 < 60, so the warning stays.
    Given "Client A" has a hub "North" with physical capacity 50 and no rule capacity
    And "Client A" has a hub "South" with physical capacity 20 and rule capacity 15
    And "Client A" has 60 allocated vehicles at no hub
    When I clear the rule capacity of the hub "South"
    Then the response status is 200
    And the response warnings are "HUB_MARGIN_LOW"
    And the hub "South" has rule capacity none and effective capacity 20

  # ---------------------------------------------------------------------------------------------------------------
  # AC5 - a quota lowered below current use is saved; existing bookings are kept
  # ---------------------------------------------------------------------------------------------------------------

  # ---------------------------------------------------------------------------------------------------------------
  # AC6 - only the organization's client manager changes (and reads) its values
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-23 @AC6 @TEST_WW-192
  Scenario Outline: Callers other than the organization's client manager are refused and nothing changes
    Given "Client A" has 3 allocated vehicles
    And the department "Administration" has configured quota 2
    And "Client A" has a hub "North" with physical capacity 10 and no rule capacity
    And I am signed in as <caller>
    When I <operation> of "Client A"
    Then the response status is <status>
    And the response does not mention "Client A"
    And the values of "Client A" are unchanged

    Examples:
      | caller                          | operation                                             | status |
      | a client manager of "Client B"  | set the quota of "Administration" to 1                | 404    |
      | a client manager of "Client B"  | change the maximum duration to 90 minutes             | 404    |
      | a client manager of "Client B"  | restrict "CARGO_BIKE" for "Administration"            | 404    |
      | a client manager of "Client B"  | set the rule capacity of the hub "North" to 5         | 404    |
      | a client manager of "Client B"  | read the rules                                        | 404    |
      | an employee of "Client A"       | set the quota of "Administration" to 1                | 403    |
      | an employee of "Client A"       | read the rules                                        | 403    |
      | an operator technician                    | change the maximum duration to 90 minutes             | 403    |
      | a fleet manager                 | set the rule capacity of the hub "North" to 5         | 403    |
      | a fleet manager                 | set the quota of "Administration" to 1                | 403    |
      | a platform admin only           | change the maximum duration to 90 minutes             | 403    |
      | an anonymous caller             | read the rules                                        | 401    |

  @REQ_WW-23 @AC6 @TEST_WW-192
  Scenario Outline: Another organization's ids give the same not found as random ids
    Given I am signed in as a client manager of "Client B"
    When I <operation> using the id of "Client A"'s <resource>
    Then the response status is 404
    And the response equals, apart from "instance", the response for the same operation on a random id

    Examples:
      | operation                    | resource                  |
      | read the rules               | organization              |
      | read the quota               | department "Administration" |
      | read the vehicle types       | department "Administration" |
      | set the rule capacity to 5   | hub "North"               |
