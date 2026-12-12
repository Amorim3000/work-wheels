@REQ_WW-24
Feature: Department usage against quota
  As a client manager
  I want to see each department's usage next to its quota
  So that I know where capacity is short

  # Booking does not exist, so only what holds without it runs here. The scenarios of the acceptance criteria
  # (counts, full quota, isolation of figures) stay in specs/WW-24-department-usage/test-design/ until WW-30.

  Background:
    Given the client organizations "Usage Org" and "Usage B" exist

  @TEST_pending
  Scenario: Without a booking source nothing is shown as zero
    Given I am signed in as a client manager of "Usage Org"
    When I ask for the department usage
    Then the response status is 200
    And both usage sections are unavailable without numbers

  @TEST_pending
  Scenario Outline: Only a client manager may ask
    Given I am signed in as <caller>
    When I ask for the department usage
    Then the response status is <status>

    Examples:
      | caller                   | status |
      | a platform admin only    | 403    |
      | an operator technician   | 403    |
      | an employee of "Usage B" | 403    |
      | an anonymous caller      | 401    |
