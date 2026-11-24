# TQS deliverables

This directory is reserved for the **PDF submissions and presentation** required by the TQS 2026/27 assignment (Product Specification and QA Manual per iteration tag).

The live source documentation and MkDocs configuration are in [`doc/`](../doc/). Do not claim a PDF or an iteration deliverable exists before it has been generated and committed.

## Delivered files

| File | Content | Source |
|---|---|---|
| [`TQS26-Product-Specification-v1.pdf`](TQS26-Product-Specification-v1.pdf) | Product specification v1 (Iteration I2), reviewed by the product owner on 2026-11-24 | `doc/content/requirements/product-specification.md` and `diagrams/*.mmd`, built with `cd doc/tools && npm install && node build-spec-pdf.mjs` (needs a Chromium) |
| `TQS26-Quality-Manual-v1.pdf` | Quality manual v1 (Iteration I2) with gap register, story review and AI review log as appendices | `doc/content/qa/*.md`, built with `doc/tools/build-qa-manual-pdf.sh` (needs Docker) |

The PDFs are regenerated, never edited by hand. Student numbers on the Quality Manual cover are still pending.
