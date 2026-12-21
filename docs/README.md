# TQS deliverables

This directory is reserved for the **PDF submissions and presentation** required by the TQS 2026/27 assignment (Product Specification and QA Manual per iteration tag).

The live source documentation and MkDocs configuration are in [`doc/`](../doc/). Do not claim a PDF or an iteration deliverable exists before it has been generated and committed.

## Delivered files

| File | Content | Source |
|---|---|---|
| [`TQS26-Product-Specification-v2.pdf`](TQS26-Product-Specification-v2.pdf) | Product specification v2 (updated 2026-12-20, includes Appendix C.4 I4/I5 decisions; 52 pages, A4) | Native PDF export from the [official Google Doc](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (rev 31). Editorial note: TOC stops at Appendix B; footer still reads I3 27 Nov — flagged for owner review. |
| [`TQS26-Product-Specification-v1.pdf`](TQS26-Product-Specification-v1.pdf) | Product specification v1 (Iteration I2, historical), reviewed by the product owner on 2026-11-24 | `doc/content/requirements/product-specification.md` and `diagrams/*.mmd` |
| [`TQS26-Quality-Manual-v1.pdf`](TQS26-Quality-Manual-v1.pdf) | Quality manual v1 (Iteration I2, historical) with gap register, story review and AI review log as appendices | `doc/content/qa/*.md`, built with `doc/tools/build-qa-manual-pdf.sh` |
| [`evidence/final/README.md`](evidence/final/README.md) | Final delivery evidence index, [34-practice compliance matrix](evidence/final/compliance-matrix.md) and [demo script](evidence/final/demo-script.md) | Generated / maintained in `WW-131` |

> **QA Manual v2 (`docs/TQS26-Quality-Manual-v2.pdf`)** is delivered by open [PR #176](https://github.com/Amorim3000/work-wheels/pull/176). On 2026-12-21 its PDF SHA-256 (`7309ee717d37a9fa80410a5a798d493fc722cb9b7e9e87d90838fa0babd839e8`) matched the live Google Doc (`1pk6avKXwXixY2oFsnq31O88akmcvGH-KMkrFohSYmrk`, 19 Dec) exactly; it is intentionally not duplicated in `WW-131` to avoid binary conflicts.

The PDFs are regenerated, never edited by hand. Student numbers on the report covers are still pending owner confirmation.
