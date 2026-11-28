---
name: qa-review
description: Review a change against Gherkin acceptance criteria, domain boundaries, failure-path coverage and secrets. Use when asked to review a PR or diff of Work Wheels.
---

# QA Review

## Purpose
Perform code review and compliance checks against system architectural guidelines and Gherkin feature definitions.

## Steps
1. Verify alignment between Gherkin feature files in `specs/` and acceptance tests.
2. Ensure domain code is isolated from framework annotations (`org.springframework.*`, `jakarta.persistence.*`).
3. Check for adequate test coverage on failure paths and edge cases.
4. Confirm no hardcoded secrets or sensitive environmental variables exist.
