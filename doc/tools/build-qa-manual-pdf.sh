#!/usr/bin/env bash
# Builds docs/TQS26-Quality-Manual-v1.pdf from the MkDocs sources (needs docker; no local LaTeX).
# Usage: doc/tools/build-qa-manual-pdf.sh   (run from the repository root)
set -euo pipefail
OUT=docs/TQS26-Quality-Manual-v1.pdf
TMP=$(mktemp -d)
python3 -I - "$TMP/manual.md" <<'PY'
import re, sys
q = "doc/content/qa/"
parts = [("quality-manual.md", None), ("gap-register.md", "Appendix A. "), ("story-review.md", "Appendix B. "), ("ai-log.md", "Appendix C. ")]
out = []
for name, prefix in parts:
    s = open(q + name, encoding="utf-8").read()
    if prefix:
        s = re.sub(r"^# ", "# " + prefix, s, count=1, flags=re.M)
    else:
        s = re.sub(r"^# .*\n", "", s, count=1)
    s = re.sub(r'^!!! \w+ "(.*)"\n((?:    .*\n?)+)', lambda m: "> **" + m.group(1) + ".** " + re.sub(r"^    ", "", m.group(2), flags=re.M).strip() + "\n", s, flags=re.M)
    s = re.sub(r"\[([^\]]+)\]\((?!https?://)[^)]*\)", r"\1", s)  # relative links do not survive in a PDF
    s = re.sub(r"^#", "##", s, flags=re.M) if prefix else s
    for a, b in (("\u2265", ">="), ("\u2264", "<="), ("\u2713", "ok"), ("\u2717", "x"), ("\u21b7", "skipped")):  # glyphs missing in the default LaTeX fonts
        s = s.replace(a, b)
    out.append(s)
head = '---\ntitle: "Work Wheels: quality manual v1"\nsubtitle: "TQS 2026/27, Iteration I2"\nauthor: "Afonso, Nuno Costa, Francisco Correia"\ndate: "2026-11-19"\n---\n\n'
open(sys.argv[1], "w", encoding="utf-8").write(head + "\n\n".join(out))
PY
docker run --rm -u "$(id -u):$(id -g)" -v "$TMP":/in -v "$PWD/docs":/out pandoc/latex:3.6 \
  /in/manual.md -o /out/TQS26-Quality-Manual-v1.pdf --pdf-engine=xelatex --toc --toc-depth=2 \
  -V geometry:a4paper,landscape,margin=1.6cm -V fontsize=10pt -V colorlinks=true
echo "wrote $OUT"
