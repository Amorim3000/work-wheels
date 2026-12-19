# Specification Quality Checklist: WW-88 — End a trip at a hub

**Purpose**: validate completeness and quality of the package before planning review
**Created**: 2026-12-13 · **Status**: Draft / Pending independent approval (ticked by the author, not an approval)
**Feature**: [spec.md](../spec.md)

## Content quality

- [x] No implementation detail in the requirement text beyond the contracts the sources already name
- [x] Focused on user value and rules
- [x] Written for reviewers who are not implementers (plain summary first)
- [x] All mandatory sections present

## Requirement completeness

- [x] Every Jira AC (AC1–AC6) has a Given/When/Then scenario; added scenarios are marked
- [x] Requirements testable and unambiguous, except the items listed as pending
- [x] Success criteria measurable
- [x] Edge cases and concurrency identified
- [x] Scope and exclusions explicit; dependencies and assumptions listed
- [ ] No open clarification markers: **not met on purpose**, the pending decisions are named with owners (spec "Pending decisions")

## Feature readiness

- [x] Each FR has an origin row
- [x] Hub rule reused from WW-105; no second capacity mechanism; no exceptional capacity
- [x] Lock order stated with named locks and its difference from the XD-17 text
- [x] Hand-off to WW-118 and reads for WW-24/89/90 defined
- [ ] Cross-story contracts agreed: **not met**, names follow the sibling specs' texts (WW-30, WW-87) but none is agreed with Francisco, Nuno or the WW-87 developer (review-questions)
- [ ] Independent approval: **not met**, none requested
- [ ] Test oracles approved: **not met**. Independent test design exists (`test-design/`, designed only); oracles need approval (see `test-design/README.md`)

## Notes

Self-check run by the author: relative links resolve inside `specs/WW-88-end-use/`; no link to local-only files; Jira keys listed in `traceability.md`; FR/BR ids exist in the Product Specification (UC4, N2, N4 and US19 are in the Google Doc, not in `product-baseline.md`).
