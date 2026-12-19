@REQ_WW-24
Feature: Department usage against quota
  As a client manager
  I want to see each department's usage next to its quota
  So that I know where capacity is short

  # Completed trips (WW-88) now feed the historical section; nothing feeds the current one yet. The scenarios of the acceptance criteria
  # (counts, full quota, isolation of figures) are still in specs/WW-24-department-usage/test-design/.

  Background:
    Given the client organizations "Usage Org" and "Usage B" exist

  @TEST_WW-225
  Scenario: A section without a source is unavailable, never zero
    Given I am signed in as a client manager of "Usage Org"
    When I ask for the department usage
    Then the response status is 200
    And the current usage is unavailable without numbers
    And the historical usage is available and lists no department

  @TEST_WW-226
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
