# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30 @isolation
Feature: Users never see or book another organization's hubs, vehicles or bookings (AC8, WW-115)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Jira WW-30 AC8, WW-115; Product Spec BR17 (tenant-owned data only within the caller's organization; automatic safety
  # net returns nothing when a filter is forgotten), §5.2 ("inaccessible tenant-owned resources must not disclose existence"), ADR 0016
  # (404 for unknown or other-organization ids, never leaks; row-level security ENABLE + FORCE; tests with a non-superuser role).
  # "No data disclosure" is tested as: same status, same body (apart from the request path), no names or ids of the other organization
  # anywhere in body or headers, and no difference between "belongs to another organization" and "does not exist".
  # Fixture "F30-B": Org A "Hospital da Ria" (hub "Outpatient Clinic", employees "marta" and "joao" of Rehabilitation, "ana" of Pediatrics)
  # and Org B "Câmara de Vale Verde" (hub "North Depot", employee "rui.vv" of Operations); every org has vehicles and bookings.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And organization "Câmara de Vale Verde" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 5 with employees "marta" and "joao"
    And department "Pediatrics" of "Hospital da Ria" has a quota of 5 with employee "ana"
    And department "Operations" of "Câmara de Vale Verde" has a quota of 5 with employee "rui.vv"
    And hub "Outpatient Clinic" belongs to "Hospital da Ria" and hub "North Depot" belongs to "Câmara de Vale Verde"
    And an active vehicle "WW-TEST-3701" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3702" of type "ELECTRIC_BIKE" allocated to "Câmara de Vale Verde" is "AVAILABLE" at hub "North Depot" with battery 80
    And I am signed in as employee "marta"

  @TEST_WW-115 @AC8 @SCN_AC8_01 @critical
  Scenario: Booking at a hub of another organization is a 404 with no data of that organization
    When I book type "ELECTRIC_BIKE" at hub "North Depot" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the response status is 404
    And the error code is "HUB_NOT_FOUND"
    And the response does not mention "North Depot"
    And the response does not mention "Câmara de Vale Verde"
    And the response does not mention "WW-TEST-3702"
    And no booking was created in either organization

  @TEST_WW-115 @AC8 @SCN_AC8_02 @critical
  Scenario: A hub of another organization is indistinguishable from a hub that does not exist
    When I book type "ELECTRIC_BIKE" at hub "North Depot" starting "2026-12-15T10:00:00Z" for 60 minutes
    And I book type "ELECTRIC_BIKE" at a hub id that does not exist starting "2026-12-15T10:00:00Z" for 60 minutes
    Then both responses have the same status, the same headers (apart from date and request id) and the same body apart from "instance"
    And both responses took a comparable time to answer (within a factor of 5 over 20 repetitions, no timing oracle)

  @TEST_WW-115 @AC8 @SCN_AC8_03 @critical
  Scenario: The other organization's vehicle is never assigned, even when it is the only vehicle and sits at my hub
    Given an active vehicle "WW-TEST-3703" of type "ELECTRIC_BIKE" allocated to "Câmara de Vale Verde" is "AVAILABLE" at hub "Outpatient Clinic" with battery 100
    And vehicle "WW-TEST-3701" is deactivated
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"
    And the response does not mention "WW-TEST-3703"

  @TEST_WW-115 @AC8 @SCN_AC8_04 @critical
  Scenario: A destination hub of another organization is refused the same way
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes with destination hub "North Depot"
    Then the response status is 404
    And the error code is "HUB_NOT_FOUND"
    And no booking was created

  @TEST_WW-115 @AC8 @SCN_AC8_05 @critical
  Scenario: My bookings list never contains another user's or another organization's booking
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3701" from "2026-12-15T08:00:00Z" to "2026-12-15T09:00:00Z"
    And a confirmed booking of "ana" of department "Pediatrics" on vehicle "WW-TEST-3701" from "2026-12-15T11:00:00Z" to "2026-12-15T12:00:00Z"
    And a confirmed booking of "rui.vv" of department "Operations" on vehicle "WW-TEST-3702" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "marta" of department "Rehabilitation" on vehicle "WW-TEST-3701" from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I list my bookings
    Then my bookings are exactly the one of "marta" from "2026-12-15T14:00:00Z"
    And the total of my bookings is 1
    When I list my bookings with limit 200 and offset 0
    Then my bookings are exactly the one of "marta" from "2026-12-15T14:00:00Z"

  @TEST_WW-115 @AC8 @SCN_AC8_06 @critical
  Scenario Outline: Reading a booking that is not mine is a 404 identical to an unknown id
    Given a confirmed booking of "<owner>" of department "<department>" on vehicle "<vehicle>" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I read that booking by its id
    And I read a booking id that does not exist
    Then both responses have status 404 and code "BOOKING_NOT_FOUND"
    And both responses have the same body apart from "instance"
    And the response does not mention "<owner>"

    Examples:
      | owner  | department     | vehicle      |
      | joao   | Rehabilitation | WW-TEST-3701 |
      | ana    | Pediatrics     | WW-TEST-3701 |
      | rui.vv | Operations     | WW-TEST-3702 |

  @TEST_WW-115 @AC8 @SCN_AC8_07 @critical
  Scenario: The booker of another organization gets the same isolation in the other direction
    Given I am signed in as employee "rui.vv"
    And a confirmed booking of "marta" of department "Rehabilitation" on vehicle "WW-TEST-3701" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T12:00:00Z" for 60 minutes
    Then the response status is 404
    And the error code is "HUB_NOT_FOUND"
    When I list my bookings
    Then my bookings are empty

  @TEST_WW-115 @AC8 @SCN_AC8_08 @critical
  Scenario: One organization's load and quota do not change another organization's outcome (tenant independence)
    Given department "Operations" of "Câmara de Vale Verde" holds its full quota and vehicle "WW-TEST-3702" is fully booked for "2026-12-15"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3701"

  @TEST_WW-115 @AC8 @SCN_AC8_09 @contract_proposal @pending_po
  Scenario Outline: Roles and sessions that must not reach the booking resources, with no data in the answer
    # Official: BR17 (only operator roles cross organizations). That client managers, fleet managers and technicians have NO access to
    # the booking resources of this story is the proposed contract (EMPLOYEE only), so @pending_po. ALT: managers may read their own org.
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3701" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And I am signed in as <caller>
    When I <operation>
    Then the response status is <status>
    And the response does not mention "joao"

    Examples:
      | caller                                           | operation                          | status |
      | nobody (no session)                              | list my bookings                   | 401    |
      | nobody (no session)                              | read that booking by its id        | 401    |
      | a client manager of "Hospital da Ria"            | list my bookings                   | 403    |
      | a client manager of "Hospital da Ria"            | read that booking by its id        | 403    |
      | a fleet manager                                  | read that booking by its id        | 403    |
      | a technician                                     | list my bookings                   | 403    |

  @TEST_WW-115 @AC8 @SCN_AC8_10 @contract_proposal @pending_po
  Scenario: The list cannot be widened by parameters
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3701" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I list bookings with the parameter "mine=false"
    Then the response status is 422
    And the response does not mention "joao"
    When I list bookings with the parameters "limit=100000&offset=0"
    Then the response contains none of the bookings of "joao", "ana" or "rui.vv"
    # ALT: the PO may accept "mine=false" as another organization-scoped view for managers (a different story).

  @TEST_WW-115 @AC8 @SCN_AC8_11 @db_level @critical
  Scenario: A forgotten filter returns nothing: row-level security on the booking table, tested as the application role
    # ADR 0016: ENABLE + FORCE row-level security with a non-superuser, non-BYPASSRLS role; "future tenant tables need their own policy
    # and a two-organization test". The booking table name is bound at implementation.
    Given bookings of "Hospital da Ria" and bookings of "Câmara de Vale Verde" are committed
    And the connection role is not a superuser and does not bypass row-level security
    When a query without any organization filter selects all bookings in the scope of "Hospital da Ria"
    Then only the bookings of "Hospital da Ria" are returned
    When the same query runs with no tenant scope at all
    Then no booking is returned
    When an insert of a booking carrying the organization of "Câmara de Vale Verde" runs in the scope of "Hospital da Ria"
    Then the insert is refused by the policy
    When an update of a booking of "Câmara de Vale Verde" runs in the scope of "Hospital da Ria"
    Then no row is updated
    And the scope of a pooled connection does not leak to the next transaction

  @TEST_WW-115 @AC8 @SCN_AC8_12 @concurrency @critical
  Scenario: Interleaved sessions of two organizations never see each other's rows
    Given 50 employees of "Hospital da Ria" and 50 employees of "Câmara de Vale Verde" each book and list their own bookings 20 times concurrently
    Then every list contains only bookings of that employee
    And no response contains an identifier of the other organization (hub, vehicle, booking, person)
    # Guards against a thread-local tenant context that survives on a pooled thread or connection.

  @TEST_WW-115 @AC8 @SCN_AC8_13 @critical
  Scenario: Another user of my own organization and department cannot read or learn about my booking either
    Given a confirmed booking of "marta" of department "Rehabilitation" on vehicle "WW-TEST-3701" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And I am signed in as employee "joao"
    When I read the booking of "marta" by its id
    Then the response status is 404
    And the error code is "BOOKING_NOT_FOUND"
    When I list my bookings
    Then my bookings are empty
    # Jira: "Users never see ... another organization's ... bookings" and "listing my bookings never returns ... another user's".
