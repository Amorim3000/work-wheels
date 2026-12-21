#!/usr/bin/env python3
"""Deterministic, sanitised evidence index generator for Work Wheels (WW-131, FR09, AC12).

Reads a JSON input describing CI, delivery, security, Sonar, testing, performance, observability and
recovery evidence records and renders a deterministic Markdown table. Never emits secret values,
never turns missing mandatory artifacts into N/A, and distinguishes PASS, FAIL, NOT_RUN, LOCAL_PASS
and justified N/A.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

VALID_STATUSES = {"PASS", "FAIL", "NOT_RUN", "LOCAL_PASS", "N/A"}
REDACT_SUBSTRINGS = ("token", "secret", "password", "authorization", "bearer ")


def _sanitise(value: object) -> str:
    text = str(value if value is not None else "").replace("\n", " ").replace("|", "\\|").strip()
    lower = text.lower()
    if any(tok in lower for tok in REDACT_SUBSTRINGS):
        return "[REDACTED]"
    return text or "—"


def render_markdown(data: dict) -> str:
    source_sha = _sanitise(data.get("source_sha", "unknown"))
    generated_for = _sanitise(data.get("generated_for", "final-delivery"))
    records = list(data.get("records", []))
    # Deterministic ordering: group, practice, id.
    records.sort(key=lambda r: (str(r.get("group", "")), str(r.get("practice", "")), str(r.get("id", ""))))

    for rec in records:
        status = rec.get("status")
        if status not in VALID_STATUSES:
            raise ValueError(f"invalid status {status!r} for record {rec.get('id')!r}")
        if status == "N/A" and not str(rec.get("reason", "")).strip():
            raise ValueError(f"N/A record {rec.get('id')!r} requires an explicit reason")
        if rec.get("mandatory") and status == "N/A":
            raise ValueError(f"mandatory record {rec.get('id')!r} cannot be marked N/A")
        if rec.get("mandatory") and status == "PASS":
            rev = str(rec.get("revision", "")).strip()
            link = str(rec.get("link", "")).strip()
            if not rev:
                raise ValueError(f"mandatory PASS record {rec.get('id')!r} requires a non-empty revision/SHA")
            if not link:
                raise ValueError(f"mandatory PASS record {rec.get('id')!r} requires a non-empty evidence link")

    lines = [
        f"# Work Wheels — Generated Evidence Index ({generated_for})",
        "",
        f"- **Source SHA:** `{source_sha}`",
        f"- **Records:** {len(records)}",
        "- **Rule:** `LOCAL_PASS` and `NOT_RUN` never substitute deployed reference-environment proof.",
        "",
        "| Group | Practice | Objective | Observation | Status | Reason | Revision | Run/Attempt | Timestamp | Environment | Link |",
        "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |",
    ]
    for rec in records:
        link = rec.get("link", "")
        link_cell = f"[evidence]({_sanitise(link)})" if link else "—"
        lines.append(
            "| "
            + " | ".join(
                [
                    _sanitise(rec.get("group")),
                    _sanitise(rec.get("practice")),
                    _sanitise(rec.get("objective")),
                    _sanitise(rec.get("observation")),
                    _sanitise(rec.get("status")),
                    _sanitise(rec.get("reason")),
                    _sanitise(rec.get("revision")),
                    _sanitise(rec.get("run")),
                    _sanitise(rec.get("timestamp")),
                    _sanitise(rec.get("environment")),
                    link_cell,
                ]
            )
            + " |"
        )
    lines.append("")
    return "\n".join(lines)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path, help="Input JSON evidence manifest")
    parser.add_argument("--out", required=True, type=Path, help="Output Markdown file")
    parser.add_argument("--fail-on-error", action="store_true", help="Exit 1 if any record has status FAIL")
    args = parser.parse_args(argv)
    data = json.loads(args.input.read_text(encoding="utf-8"))
    md = render_markdown(data)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(md, encoding="utf-8")
    if args.fail_on_error and any(r.get("status") == "FAIL" for r in data.get("records", [])):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
