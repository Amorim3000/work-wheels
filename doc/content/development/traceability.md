# Work Wheels: Jira and Xray test traceability

These are 15 revised User Stories based on Nuno Costa's original [PR #4](https://github.com/Amorim3000/work-wheels/pull/4). All Jira Tests are unexecuted for the final commit of PR #43 unless an Xray execution is linked in [WW-25 acceptance](../qa/ww-25-acceptance.md); the WW-67 execution of 2026-11-23 is not evidence for it. Each story has a Jira Test issue linked by Jira's Test link relationship.

| Story | Jira Story | Xray Test issue | Epic | Coverage |
| --- | --- | --- | --- | --- |
| [US01](../requirements/user-stories/us01.md) | [WW-13](https://work-wheels-tqs.atlassian.net/browse/WW-13) | [WW-36](https://work-wheels-tqs.atlassian.net/browse/WW-36) | [WW-12](https://work-wheels-tqs.atlassian.net/browse/WW-12) | Organization creation |
| [US02](../requirements/user-stories/us02.md) | [WW-22](https://work-wheels-tqs.atlassian.net/browse/WW-22) | [WW-37](https://work-wheels-tqs.atlassian.net/browse/WW-37) | [WW-12](https://work-wheels-tqs.atlassian.net/browse/WW-12) | Departments and permissions |
| [US03](../requirements/user-stories/us03.md) | [WW-23](https://work-wheels-tqs.atlassian.net/browse/WW-23) | [WW-38](https://work-wheels-tqs.atlassian.net/browse/WW-38) | [WW-12](https://work-wheels-tqs.atlassian.net/browse/WW-12) | Quota rules |
| [US04](../requirements/user-stories/us04.md) | [WW-24](https://work-wheels-tqs.atlassian.net/browse/WW-24) | [WW-39](https://work-wheels-tqs.atlassian.net/browse/WW-39) | [WW-12](https://work-wheels-tqs.atlassian.net/browse/WW-12) | Department usage |
| [US05](../requirements/user-stories/us05.md) | [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) | [WW-40](https://work-wheels-tqs.atlassian.net/browse/WW-40) | [WW-16](https://work-wheels-tqs.atlassian.net/browse/WW-16) | Vehicle registration; atomic Tests [WW-60](https://work-wheels-tqs.atlassian.net/browse/WW-60) (registration), [WW-61](https://work-wheels-tqs.atlassian.net/browse/WW-61) (uniqueness), [WW-62](https://work-wheels-tqs.atlassian.net/browse/WW-62) (edit), [WW-63](https://work-wheels-tqs.atlassian.net/browse/WW-63) (list), [WW-64](https://work-wheels-tqs.atlassian.net/browse/WW-64) (validation), [WW-65](https://work-wheels-tqs.atlassian.net/browse/WW-65) (reservation), [WW-66](https://work-wheels-tqs.atlassian.net/browse/WW-66) (tenant isolation), [WW-101](https://work-wheels-tqs.atlassian.net/browse/WW-101) (concurrent edit); mapping in [US05](../requirements/user-stories/us05.md) |
| [US06](../requirements/user-stories/us06.md) | [WW-26](https://work-wheels-tqs.atlassian.net/browse/WW-26) | [WW-41](https://work-wheels-tqs.atlassian.net/browse/WW-41) | [WW-16](https://work-wheels-tqs.atlassian.net/browse/WW-16) | Fleet lifecycle |
| [US07](../requirements/user-stories/us07.md) | [WW-27](https://work-wheels-tqs.atlassian.net/browse/WW-27) | [WW-42](https://work-wheels-tqs.atlassian.net/browse/WW-42) | [WW-16](https://work-wheels-tqs.atlassian.net/browse/WW-16) | Telemetry freshness |
| [US08](../requirements/user-stories/us08.md) | [WW-28](https://work-wheels-tqs.atlassian.net/browse/WW-28) | [WW-43](https://work-wheels-tqs.atlassian.net/browse/WW-43) | [WW-16](https://work-wheels-tqs.atlassian.net/browse/WW-16) | Fault detection |
| [US09](../requirements/user-stories/us09.md) | [WW-29](https://work-wheels-tqs.atlassian.net/browse/WW-29) | [WW-44](https://work-wheels-tqs.atlassian.net/browse/WW-44) | [WW-17](https://work-wheels-tqs.atlassian.net/browse/WW-17) | Availability search |
| [US10](../requirements/user-stories/us10.md) | [WW-30](https://work-wheels-tqs.atlassian.net/browse/WW-30) | [WW-45](https://work-wheels-tqs.atlassian.net/browse/WW-45) | [WW-17](https://work-wheels-tqs.atlassian.net/browse/WW-17) | Booking consistency |
| [US11](../requirements/user-stories/us11.md) | [WW-31](https://work-wheels-tqs.atlassian.net/browse/WW-31) | [WW-46](https://work-wheels-tqs.atlassian.net/browse/WW-46) | [WW-17](https://work-wheels-tqs.atlassian.net/browse/WW-17) | Cancellation and changes |
| [US12](../requirements/user-stories/us12.md) | [WW-32](https://work-wheels-tqs.atlassian.net/browse/WW-32) | [WW-47](https://work-wheels-tqs.atlassian.net/browse/WW-47) | [WW-18](https://work-wheels-tqs.atlassian.net/browse/WW-18) | Fault reporting |
| [US13](../requirements/user-stories/us13.md) | [WW-33](https://work-wheels-tqs.atlassian.net/browse/WW-33) | [WW-48](https://work-wheels-tqs.atlassian.net/browse/WW-48) | [WW-18](https://work-wheels-tqs.atlassian.net/browse/WW-18) | Relocation |
| [US14](../requirements/user-stories/us14.md) | [WW-34](https://work-wheels-tqs.atlassian.net/browse/WW-34) | [WW-49](https://work-wheels-tqs.atlassian.net/browse/WW-49) | [WW-18](https://work-wheels-tqs.atlassian.net/browse/WW-18) | Technician tickets |
| [US15](../requirements/user-stories/us15.md) | [WW-35](https://work-wheels-tqs.atlassian.net/browse/WW-35) | [WW-50](https://work-wheels-tqs.atlassian.net/browse/WW-50) | [WW-18](https://work-wheels-tqs.atlassian.net/browse/WW-18) | Ticket resolution |

The pre-existing [WW-15](https://work-wheels-tqs.atlassian.net/browse/WW-15) stays linked to [WW-13](https://work-wheels-tqs.atlassian.net/browse/WW-13). The additional WW-36 covers broader organization allocation cases.

## Quality changes

- Original 15 goals remain attributed to Nuno Costa (WW-20 / PR #4).
- Personas standardized to Inês Duarte (fleet), Rui Tavares (client manager), Marta Oliveira (employee), Carlos Mendes (technician).
- Jira Story descriptions and linked Test issues now cover validation, tenancy, concurrency, time windows, retries, errors and safe lifecycle transitions.
- GitHub issues #6–#20 remain tracking mirrors; the Jira project WW is the source of backlog truth.
- These issue-type Tests are acceptance test **specifications**, not proof of installed Xray native scripts or test execution.
- Xray Plans, Test Executions, JUnit import authentication and CI results require separate configuration and validation.
- The original PR #4 needs changes rather than being merged unchanged. Keep credit and pointers to its contribution.