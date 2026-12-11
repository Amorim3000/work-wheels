# Independent test design for WW-13 (create client organizations and allocate vehicles), 2026-12-11.
# Designed from the requirements only (spec.md, contracts/*.md, data-model.md, product baseline BR2/BR17/BR23,
# ADR 0003/0011/0016, decision register XD-01..XD-22, WW-105 capacity contract) before any implementation exists.
# Not approved: it waits for the human approval of spec.md and plan.md (QA Manual §2.3). Design artefact only.
#
# The staged flow (XD-06) is a Reviewer decision whose AC rewording is Pending PO approval. Scenarios tagged @AC1..@AC6
# follow the staged wording; the literal Jira AC1 is kept as a separate @pending_po scenario.
# Oracles: BR23 with A = 0.75 (approved parameter) applied to the spec's numbers (C = 80, F = 50: +10 silent, +11
# warning, +30 warning, +31 refused), computed by hand: 0.75 x 80 = 60. Never derived from code.
# Fixtures: hubs, effective capacities and existing allocations are written through the repository (WW-105 and WW-23 are
# not on main yet); unallocated vehicles in non-AVAILABLE states too. Synthetic data only.
# Tags: @REQ_WW-13 on every scenario; @AC<n> Jira criterion; @BR23 the capacity rule on allocation (traceability row
# "BR23 on allocation"); @TEST_pending until QA creates the Tests (replace before import). @pending_po = official text
# kept while a PO decision is pending. @pending_contract = engineering proposal that needs developer agreement.
# @needs_<story> = cannot run until that story lands. @concurrency = Gherkin view; the proof is the integration test.
@REQ_WW-13
Feature: Create client organizations and allocate vehicles (WW-13)
  As a fleet manager (operator)
  I want to allocate a number of vehicles to an existing client organization
  So that a new client can start without manual database work, never beyond what its hubs can hold

  Background:
    Given I am signed in as a fleet manager

  # ---------------------------------------------------------------------------------------------------------------
  # AC1 (staged) - allocating k vehicles to an existing organization allocates exactly k eligible unallocated vehicles
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC1 @TEST_pending
  Scenario: Operator allocates k eligible vehicles to a client organization within its hub capacity
    Given the client organization "Acme" has hubs with total effective capacity 80 and 50 allocated vehicles
    And there are 20 eligible unallocated vehicles
    When I allocate 10 vehicles to "Acme"
    Then the response status is 200
    And the response has no warnings
    And exactly 10 vehicles that were unallocated now belong to "Acme"
    And "Acme" has 60 allocated vehicles
    And there are 10 eligible unallocated vehicles
    And the 10 allocated vehicles kept their state, their active flag and no current hub

  @REQ_WW-13 @AC1 @TEST_pending
  Scenario: The system picks the eligible vehicles itself in ascending id order
    # FR-006 (Reviewer decision): deterministic order, no manual choice.
    Given the client organization "Acme" has hubs with total effective capacity 80 and 0 allocated vehicles
    And the eligible unallocated vehicles "alloc-test-001" to "alloc-test-005" exist with ascending ids
    When I allocate 3 vehicles to "Acme"
    Then the response status is 200
    And the allocated vehicles are the 3 eligible vehicles with the lowest ids
    And the response lists exactly those 3 vehicle ids with allocatedCount 3 and allocatedVehiclesTotal 3

  @REQ_WW-13 @AC1 @TEST_pending
  Scenario: Allocating exactly the eligible supply leaves none
    Given the client organization "Acme" has hubs with total effective capacity 80 and 0 allocated vehicles
    And there are 2 eligible unallocated vehicles
    When I allocate 2 vehicles to "Acme"
    Then the response status is 200
    And there are 0 eligible unallocated vehicles

  @REQ_WW-13 @AC1 @TEST_pending
  Scenario Outline: Only AVAILABLE unallocated vehicles are eligible, whatever their active flag
    # FR-004 (Reviewer decision). Vehicles already allocated to another organization are never picked.
    Given the client organization "Acme" has hubs with total effective capacity 80 and 0 allocated vehicles
    And the unallocated vehicles "V1" AVAILABLE inactive, "V2" AVAILABLE active, "V3" MAINTENANCE, "V4" RETIRED and "V5" IN_USE
    And the vehicle "V6" is AVAILABLE and allocated to "Beta"
    When I allocate <k> vehicles to "Acme"
    Then the response status is <status>
    And the error code is "<code>"
    And "Acme" has <allocated> allocated vehicles
    And the vehicle "V1" is <V1 after>
    And the vehicles "V3, V4, V5" are unallocated
    And the vehicle "V6" still belongs to "Beta"

    Examples:
      | k | status | code                  | allocated | V1 after                         |
      | 2 | 200    | (none)                | 2         | allocated to "Acme" and inactive |
      | 3 | 409    | INSUFFICIENT_VEHICLES | 0         | unallocated                      |

  @REQ_WW-13 @AC1 @needs_WW-116 @pending_po @TEST_pending
  Scenario: A vehicle with an unresolved maintenance ticket is not eligible and not counted
    # FR-014, PO decision (PR #84, 2026-12-09): no transfer while a ticket is unresolved, blocking or not.
    # Applying it to pool vehicles (this scenario) is an engineering recommendation awaiting the PO.
    # Needs the maintenance tickets (WW-116) and the fleet.api.VehicleTicketGuard port implemented by maintenance.
    Given the client organization "Acme" has hubs with total effective capacity 80 and 0 allocated vehicles
    And the unallocated AVAILABLE vehicles "T1", "T2" and "T3"
    And the vehicle "T2" has an unresolved non-blocking maintenance ticket
    When I allocate 3 vehicles to "Acme"
    Then the response status is 409
    And the error code is "INSUFFICIENT_VEHICLES"
    And the response reports 2 available vehicles
    And the vehicle "T2" is unallocated and its ticket keeps no organization

  @REQ_WW-13 @AC1 @pending_po @TEST_pending
  Scenario: Creating an organization with a name and a vehicle count allocates that many unallocated vehicles (Jira AC1 verbatim)
    # Official Jira AC1. Under BR23 a new organization has no hubs (C = 0), so any positive count is refused; this
    # scenario is expected to FAIL against a BR23-compliant implementation (spec.md:50, README finding F-01).
    # Proposal XD-06 (Pending PO approval): staged flow; AC1 becomes "Allocating a vehicle count to an existing client
    # organization allocates that many eligible unallocated vehicles, if its hubs can hold them (BR23)" (scenarios above).
    # Kept so the PO sees the literal criterion is not satisfiable; delete or reword once the PO decides.
    Given there are 20 eligible unallocated vehicles
    When I create a client organization "Nova" with 3 vehicles
    Then the organization "Nova" exists with 3 allocated vehicles

  # ---------------------------------------------------------------------------------------------------------------
  # BR23 on allocation (FR-007): the allocation calls WW-105's check and maps its outcome
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario Outline: Allocation against hubs of total effective capacity 80 with 50 allocated vehicles
    Given the client organization "Acme" has hubs with total effective capacity 80 and 50 allocated vehicles
    And there are 40 eligible unallocated vehicles
    When I allocate <k> vehicles to "Acme"
    Then the response status is <status>
    And the response warnings are "<warnings>"
    And the error code is "<code>"
    And "Acme" has <F after> allocated vehicles
    And there are <eligible after> eligible unallocated vehicles

    Examples:
      | k  | F if accepted | status | warnings       | code                     | F after | eligible after |
      | 10 | 60            | 200    | (none)         | (none)                   | 60      | 30             |
      | 11 | 61            | 200    | HUB_MARGIN_LOW | (none)                   | 61      | 29             |
      | 30 | 80            | 200    | HUB_MARGIN_LOW | (none)                   | 80      | 10             |
      | 31 | 81            | 409    | (none)         | HUB_CAPACITY_BELOW_FLEET | 50      | 40             |

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario: The BR23 refusal reports the numbers it was computed from
    Given the client organization "Acme" has hubs with total effective capacity 80 and 50 allocated vehicles
    And there are 40 eligible unallocated vehicles
    When I allocate 31 vehicles to "Acme"
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"
    And the problem reports sumEffectiveCapacity 80, allocatedVehicles 50 and requested 31

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario: A new organization without hubs cannot receive vehicles
    Given the client organization "Nova" was just created and has no hubs and no vehicles
    And there are 20 eligible unallocated vehicles
    When I allocate 1 vehicles to "Nova"
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"
    And "Nova" has 0 allocated vehicles
    And there are 20 eligible unallocated vehicles

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario: An organization already below BR23 receives no further vehicles
    # Seeded state (synthetic-inventory-100): F = 12, C = 0. WW-13 adds no exception under either XD-04 option.
    Given the client organization "Seeded" has no hubs and 12 allocated vehicles
    And there are 20 eligible unallocated vehicles
    When I allocate 1 vehicles to "Seeded"
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"
    And "Seeded" has 12 allocated vehicles

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario: Every allocated vehicle counts in F, whatever its state or active flag
    # XD-02. 50 allocated = 37 AVAILABLE + 5 inactive + 3 MAINTENANCE + 3 IN_USE + 2 RETIRED (still allocated).
    Given the client organization "Acme" has hubs with total effective capacity 80
    And "Acme" has allocated vehicles: 37 AVAILABLE, 5 inactive AVAILABLE, 3 MAINTENANCE, 3 IN_USE, 2 RETIRED
    And there are 40 eligible unallocated vehicles
    When I allocate 31 vehicles to "Acme"
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario: The capacity used is the effective capacity, not the physical one
    # XD-03: hubs of physical 60 + 40 = 100 with client rule capacities 50 + 30 = 80.
    Given the client organization "Acme" has hubs "North" physical 60 rule 50 and "South" physical 40 rule 30
    And "Acme" has 50 allocated vehicles
    And there are 40 eligible unallocated vehicles
    When I allocate 31 vehicles to "Acme"
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario: When BR23 and the supply both fail, the capacity refusal is reported
    # Order of checks (contract): validation, organization, BR23, guard, supply. Engineering recommendation.
    Given the client organization "Nova" was just created and has no hubs and no vehicles
    And there are 2 eligible unallocated vehicles
    When I allocate 3 vehicles to "Nova"
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"

  # ---------------------------------------------------------------------------------------------------------------
  # AC2 - not enough eligible vehicles: nothing allocated, the available number is shown
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC2 @TEST_pending
  Scenario Outline: Allocation above the eligible vehicles is refused and shows the available number
    Given the client organization "Acme" has hubs with total effective capacity 80 and 0 allocated vehicles
    And there are <eligible> eligible unallocated vehicles
    When I allocate <k> vehicles to "Acme"
    Then the response status is 409
    And the error code is "INSUFFICIENT_VEHICLES"
    And the response reports <eligible> available vehicles
    And "Acme" has 0 allocated vehicles
    And there are <eligible> eligible unallocated vehicles
    And the hubs of "Acme" are unchanged

    Examples:
      | eligible | k |
      | 2        | 3 |
      | 0        | 1 |

  # ---------------------------------------------------------------------------------------------------------------
  # AC3 - the first client administrator (CLIENT_MANAGER) is invited through the existing invitation flow
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC3 @TEST_pending
  Scenario: Operator invites the first client manager of a new organization
    # Staged wording of AC3 is Pending PO approval (XD-06); the official text ("can be set up") is satisfied by it.
    # The identity provider is stubbed, as in ProvisioningIT.
    Given I create a client organization named "Nova"
    When I invite "rui.nova@example.test" as CLIENT_MANAGER of "Nova"
    Then the invitation is issued for the organization "Nova" and its "General" department
    And "Nova" has 0 allocated vehicles

  @REQ_WW-13 @AC3 @TEST_pending
  Scenario: An identity provider failure changes neither the organization nor its vehicles
    Given the client organization "Acme" has hubs with total effective capacity 80 and 10 allocated vehicles
    And the identity provider is unavailable
    When I invite "first.manager@example.test" as CLIENT_MANAGER of "Acme"
    Then the response status is 502
    And the error code is "IDENTITY_PROVIDER_UNAVAILABLE"
    And "Acme" has 10 allocated vehicles
    And the organization "Acme" is unchanged

  # ---------------------------------------------------------------------------------------------------------------
  # AC4 - invalid input saves nothing
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC4 @TEST_pending
  Scenario Outline: An invalid vehicle count is refused with a field error and nothing changes
    Given the client organization "Acme" has hubs with total effective capacity 80 and 10 allocated vehicles
    And there are 20 eligible unallocated vehicles
    When I send an allocation for "Acme" with vehicleCount <count>
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "vehicleCount"
    And "Acme" has 10 allocated vehicles
    And there are 20 eligible unallocated vehicles

    Examples:
      | count     |
      | (missing) |
      | 0         |
      | -1        |
      | 1.5       |
      | "x"       |
      | 10001     |

  @REQ_WW-13 @AC4 @TEST_pending
  Scenario Outline: Allocation to an unknown or non-client organization is not found
    Given there are 20 eligible unallocated vehicles
    When I allocate 1 vehicles to the organization <target>
    Then the response status is 404
    And the error code is "ORGANIZATION_NOT_FOUND"
    And there are 20 eligible unallocated vehicles

    Examples:
      | target                          |
      | with a random id                |
      | "Work Wheels" (the operator)    |

  @REQ_WW-13 @AC4 @TEST_pending
  Scenario Outline: Invalid organization creation saves nothing (existing validation, unchanged)
    # FR-012/FR-013: creation keeps today's codes (400 INVALID_REQUEST, 409 ORGANIZATION_EXISTS); README finding F-03.
    Given the client organization "Acme" exists
    When I create a client organization named "<name>"
    Then the response status is <status>
    And the error code is "<code>"
    And no organization named "<name>" was added

    Examples:
      | name        | status | code                |
      |             | 400    | INVALID_REQUEST     |
      | (spaces)    | 400    | INVALID_REQUEST     |
      | (121 chars) | 400    | INVALID_REQUEST     |
      | Acme        | 409    | ORGANIZATION_EXISTS |

  @REQ_WW-13 @AC4 @TEST_pending
  Scenario: Organization names are unique case-sensitively
    # FR-013 (Reviewer decision, RQ-7): "acme" and "Acme" are different names.
    Given the client organization "Acme" exists
    When I create a client organization named "acme"
    Then the response status is 201
    And the organization "acme" has a "General" department, no hubs and no vehicles

  @REQ_WW-13 @AC4 @pending_contract @TEST_pending
  Scenario: A repeated allocation with a stale expected count is refused
    # Optional double-submit guard (Engineering recommendation pending developer agreement). Drop if not agreed.
    Given the client organization "Acme" has hubs with total effective capacity 80 and 50 allocated vehicles
    And there are 20 eligible unallocated vehicles
    And I allocate 5 vehicles to "Acme" expecting 50 allocated vehicles
    When I allocate 5 vehicles to "Acme" expecting 50 allocated vehicles
    Then the response status is 409
    And the error code is "ALLOCATION_CHANGED"
    And the problem reports allocatedVehicles 55
    And "Acme" has 55 allocated vehicles

  # ---------------------------------------------------------------------------------------------------------------
  # AC5 - concurrent allocations never assign the same vehicle twice
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC5 @concurrency @TEST_pending
  Scenario: Two organizations competing for the same supply
    # Gherkin view; the deterministic proof is C-1 in concurrency-and-isolation.md.
    Given the client organizations "Acme" and "Beta" each have hubs with total effective capacity 80 and 0 allocated vehicles
    And there are 10 eligible unallocated vehicles
    When 6 vehicles are allocated to "Acme" and 6 to "Beta" at the same time
    Then exactly one allocation succeeds with 6 vehicles
    And the other is refused with code "INSUFFICIENT_VEHICLES" and 4 available vehicles
    And no vehicle belongs to both organizations
    And 6 vehicles are allocated in total

  @REQ_WW-13 @AC5 @concurrency @TEST_pending
  Scenario: Two allocations to the same organization never break BR23 together
    Given the client organization "Acme" has hubs with total effective capacity 80 and 50 allocated vehicles
    And there are 40 eligible unallocated vehicles
    When two allocations of 20 vehicles to "Acme" run at the same time
    Then exactly one succeeds with status 200
    And the other is refused with code "HUB_CAPACITY_BELOW_FLEET"
    And "Acme" has 70 allocated vehicles

  # ---------------------------------------------------------------------------------------------------------------
  # AC6 - users without operator rights cannot create, allocate or inspect other organizations
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC6 @TEST_pending
  Scenario Outline: Users without operator rights cannot create organizations or allocate vehicles
    Given the client organization "Acme" has hubs with total effective capacity 80 and 10 allocated vehicles
    And there are 20 eligible unallocated vehicles
    And I am signed in as <role>
    When I <operation>
    Then the response status is <status>
    And "Acme" has 10 allocated vehicles
    And there are 20 eligible unallocated vehicles
    And no organization named "Intruder" exists

    Examples:
      | role                            | operation                                  | status |
      | a client manager of "Acme"      | create a client organization "Intruder"    | 403    |
      | a client manager of "Acme"      | allocate 1 vehicles to "Acme"              | 403    |
      | an employee of "Acme"           | allocate 1 vehicles to "Acme"              | 403    |
      | a technician                    | allocate 1 vehicles to "Acme"              | 403    |
      | a technician                    | create a client organization "Intruder"    | 403    |
      | a platform admin only           | allocate 1 vehicles to "Acme"              | 403    |
      | a platform admin only           | create a client organization "Intruder"    | 403    |
      | an anonymous caller             | allocate 1 vehicles to "Acme"              | 401    |

  @REQ_WW-13 @AC6 @TEST_pending
  Scenario: A client manager sees neither other organizations nor unallocated vehicles
    Given the client organizations "Acme" and "Beta" exist
    And the vehicle "alloc-test-090" is unallocated
    And the vehicle "alloc-test-091" is allocated to "Beta"
    And I am signed in as a client manager of "Acme"
    When I list the organizations
    Then the response does not mention "Beta"
    When I list the vehicles
    Then the response does not mention "alloc-test-090"
    And the response does not mention "alloc-test-091"

  @REQ_WW-13 @AC6 @TEST_pending
  Scenario: The platform admin sees organization names to invite client managers, but no allocation data
    # FR-011 ADMIN read-only list is a Reviewer decision (RQ-6); AC6 rewording Pending PO approval (XD-06).
    Given the client organization "Acme" has hubs with total effective capacity 80 and 10 allocated vehicles
    And I am signed in as a platform admin only
    When I list the organizations
    Then the response status is 200
    And the organization "Acme" is listed with id, name, kind and default department only
    And the response carries no allocated vehicle count or vehicle id

  @REQ_WW-13 @AC6 @TEST_pending
  Scenario: Allocated vehicles become visible to their organization only
    Given the client organization "Acme" has hubs with total effective capacity 80 and 0 allocated vehicles
    And the client organization "Beta" exists
    And there are 3 eligible unallocated vehicles
    When I allocate 3 vehicles to "Acme"
    Then a client manager of "Acme" sees exactly those 3 vehicles in the inventory
    And a client manager of "Beta" sees none of them

  # ---------------------------------------------------------------------------------------------------------------
  # Pending PO decision XD-07 - the General department's quota after an allocation (needs WW-23's quota column)
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-13 @AC1 @pending_po @needs_WW-23 @TEST_pending
  Scenario: Allocation never changes a department quota
    # Current rule (spec Edge Cases, option (a)): WW-13 does not touch department quotas, so a new organization's
    # General quota stays 0 (created at F = 0) and its effective quota is min(0, 20) = 0.
    # Proposal (b), Pending PO approval (XD-07): allocation raises General's configured quota to the new F when it
    # still equals the old F (here 0 -> 20). If (b) is accepted, the expected quota becomes 20.
    Given the client organization "Nova" has hubs with total effective capacity 40 and 0 allocated vehicles
    And the "General" department of "Nova" has configured quota 0
    And there are 20 eligible unallocated vehicles
    When I allocate 20 vehicles to "Nova"
    Then the response status is 200
    And the "General" department of "Nova" has configured quota 0 and effective quota 0
