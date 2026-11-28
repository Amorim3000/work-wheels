# Documentation tools

- `build-spec-pdf.mjs`, `build-qa-manual-pdf.sh`: build the dated checkpoint PDFs (archival; PDFs are never edited by hand).
- `product_baseline.py`: projects the approved Product Specification (Google Doc, the authority) into
  `doc/content/requirements/product-baseline.md`: all 29 FR, 26 BR, 8 SLO and the approved policy parameters with source
  revision and input SHA-256. One way, deterministic, no Google credentials in Git or CI.

  1. A document owner exports the Google Doc as Markdown (File > Download > Markdown) and notes its revision (Drive modified time).
  2. `python3 doc/tools/product_baseline.py export.md --revision <modifiedTime> --url <doc url>`
  3. Review the diff with the Product Owner / QA. A changed approved parameter is refused unless `--decision <PO change ref>` is given.
  4. `--check` re-generates to memory and fails on any difference. Tests: `make scripts-test`.
