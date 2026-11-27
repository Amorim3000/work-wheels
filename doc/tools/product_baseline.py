#!/usr/bin/env python3
"""Deterministic one-way projection of the approved Product Specification (Google Doc export) into Markdown.

Input : the document exported as text/markdown by an owner (no Google credentials are used or stored in Git).
Output: doc/content/requirements/product-baseline.md: FR, BR, SLO and policy-parameter tables with provenance.
Fails (exit 1) instead of repairing: missing or duplicate IDs, wrong counts, malformed rows, or an approved parameter
that differs from the previous baseline without --decision <reference>.
"""

import argparse
import hashlib
import re
import sys
from pathlib import Path

GENERATOR_VERSION = "1"
FR_RE = re.compile(r"^FR-[A-Z]\d+$")
BR_RE = re.compile(r"^BR(\d+)$")
SLO_RE = re.compile(r"^SLO(\d+)$")
PARAM_ID_RE = re.compile(r"\((BR\d+)\)\s*$")
EXPECTED = {"FR": 29, "BR": 26, "SLO": 8}
# The 29 original requirement ids (Product Specification section 2.4). Changing the set needs an owner-approved edit here.
FR_IDS = frozenset(
    [
        "FR-C1",
        "FR-C2",
        "FR-C3",
        "FR-C4",
        "FR-C5",
        "FR-M1",
        "FR-M2",
        "FR-M3",
        "FR-O1",
        "FR-O2",
        "FR-O3",
        "FR-O4",
        "FR-O5",
        "FR-O6",
        "FR-O7",
        "FR-O8",
        "FR-P1",
        "FR-P2",
        "FR-T1",
        "FR-T2",
        "FR-T3",
        "FR-T4",
        "FR-U1",
        "FR-U2",
        "FR-U3",
        "FR-U4",
        "FR-U5",
        "FR-U6",
        "FR-U7",
    ]
)


class BaselineError(Exception):
    pass


def clean(cell: str) -> str:
    return re.sub(r"\s+", " ", cell.replace("\\*", "").replace("\\_", "_").replace("\\", "").strip())


def rows(text: str):
    for line in text.splitlines():
        if line.startswith("|") and not re.match(r"^\|[\s:|-]+\|?$", line):
            yield [clean(c) for c in re.split(r"(?<!\\)\|", line.strip())[1:-1]]


def table_cell(text: str) -> str:
    return text.replace("|", "\\|")


def parse(text: str) -> dict:
    found = {"FR": {}, "BR": {}, "SLO": {}}
    params = {}
    for cells in rows(text):
        if not cells:
            continue
        ident = cells[0]
        for kind, rx in (("FR", FR_RE), ("BR", BR_RE), ("SLO", SLO_RE)):
            if rx.match(ident):
                if len(cells) < {"FR": 4, "BR": 3, "SLO": 4}[kind] or not all(cells[:2]):
                    raise BaselineError(f"malformed {kind} row {ident}: {cells}")
                if ident in found[kind]:
                    raise BaselineError(f"duplicate {ident}")
                found[kind][ident] = cells
        m = PARAM_ID_RE.search(ident)
        if m and len(cells) >= 3:
            params[ident] = cells[1:3]
    for kind, n in EXPECTED.items():
        if len(found[kind]) != n:
            raise BaselineError(f"expected {n} {kind} identifiers, found {len(found[kind])}")
    if set(found["FR"]) != FR_IDS:
        raise BaselineError(
            f"FR ids differ from the approved set: missing {sorted(FR_IDS - set(found['FR']))}, "
            f"unexpected {sorted(set(found['FR']) - FR_IDS)}"
        )
    for kind, rx, upto in (("BR", BR_RE, 26), ("SLO", SLO_RE, 8)):
        want = {f"{kind}{i}" for i in range(1, upto + 1)}
        if set(found[kind]) != want:
            raise BaselineError(f"{kind} ids not {kind}1..{kind}{upto}: missing {sorted(want - set(found[kind]))}")
    if not params:
        raise BaselineError("policy parameter table (Table 3.1) not found")
    return {**found, "PARAM": params}


def natural(ident: str):
    return [int(p) if p.isdigit() else p for p in re.split(r"(\d+)", ident)]


def render(data: dict, *, title: str, url: str, revision: str, sha: str, decisions: list[str]) -> str:
    out = [
        "# Product baseline (generated)",
        "",
        '!!! warning "Generated file: do not edit"',
        (
            "    Regenerate with `python3 doc/tools/product_baseline.py` (see `doc/tools/README.md`). "
            "The Product Specification Google Doc is the authority; this page is an index of its stable identifiers."
        ),
        "",
        "| Provenance | Value |",
        "| --- | --- |",
        f"| Source | [{table_cell(title)}]({url}) |",
        f"| Source revision (Drive modifiedTime) | `{revision}` |",
        f"| Input SHA-256 | `{sha}` |",
        f"| Generator version | {GENERATOR_VERSION} |",
        f"| Approved change references | {', '.join(decisions) if decisions else 'none'} |",
        "| Review status | First baseline: pending Product Owner / QA review |",
        "",
        f"## Functional requirements ({len(data['FR'])})",
        "",
        "| ID | Requirement | Tag | Priority |",
        "| --- | --- | --- | --- |",
    ]
    for i in sorted(data["FR"], key=natural):
        c = data["FR"][i]
        out.append(f"| {i} | " + " | ".join(table_cell(x) for x in c[1:4]) + " |")
    out += [
        "",
        f"## Business rules ({len(data['BR'])})",
        "",
        "| ID | Rule | Boundary and examples |",
        "| --- | --- | --- |",
    ]
    for i in sorted(data["BR"], key=natural):
        c = data["BR"][i]
        out.append(f"| {i} | " + " | ".join(table_cell(x) for x in c[1:3]) + " |")
    out += [
        "",
        f"## Service level objectives ({len(data['SLO'])})",
        "",
        "| ID | Objective | Target | Load profile |",
        "| --- | --- | --- | --- |",
    ]
    for i in sorted(data["SLO"], key=natural):
        c = data["SLO"][i]
        out.append(f"| {i} | " + " | ".join(table_cell(x) for x in c[1:4]) + " |")
    out += [
        "",
        "## Approved policy parameters",
        "",
        "| Parameter (rule) | Approved default | Scope / boundary |",
        "| --- | --- | --- |",
    ]
    for k in sorted(data["PARAM"], key=natural):
        out.append(f"| {table_cell(k)} | " + " | ".join(table_cell(x) for x in data["PARAM"][k]) + " |")
    return "\n".join(out) + "\n"


def previous_params(path: Path) -> dict:
    if not path.exists():
        return {}
    prev = {}
    in_params = False
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("## "):
            in_params = line.startswith("## Approved policy parameters")
        elif in_params and line.startswith("| ") and not line.startswith(("| Parameter", "| ---")):
            cells = [c.strip() for c in re.split(r"(?<!\\)\|", line)[1:-1]]
            prev[cells[0].replace("\\|", "|")] = [c.replace("\\|", "|") for c in cells[1:3]]
    return prev


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("export", type=Path, help="exported Product Specification (markdown/text)")
    ap.add_argument("--revision", required=True, help="source revision, e.g. Drive modifiedTime")
    ap.add_argument("--url", required=True)
    ap.add_argument("--title", default="Work Wheels: product specification report")
    ap.add_argument("--decision", action="append", default=[], help="approved change reference for a changed parameter")
    ap.add_argument("-o", "--output", type=Path, default=Path("doc/content/requirements/product-baseline.md"))
    ap.add_argument("--check", action="store_true", help="fail if the output file differs from the regenerated text")
    a = ap.parse_args(argv)
    try:
        raw = a.export.read_bytes()
        data = parse(raw.decode("utf-8"))
        changed = {k for k, v in previous_params(a.output).items() if data["PARAM"].get(k) != v}
        if changed and not a.decision:
            raise BaselineError(f"approved parameters changed or removed without --decision: {sorted(changed)}")
        text = render(
            data,
            title=a.title,
            url=a.url,
            revision=a.revision,
            sha=hashlib.sha256(raw).hexdigest(),
            decisions=a.decision,
        )
    except (BaselineError, UnicodeDecodeError, OSError) as e:
        print(f"product_baseline: {e}", file=sys.stderr)
        return 1
    if a.check:
        if not a.output.exists() or a.output.read_text(encoding="utf-8") != text:
            print("product_baseline: output differs from regenerated text", file=sys.stderr)
            return 1
        return 0
    a.output.write_text(text, encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
