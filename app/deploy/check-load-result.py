#!/usr/bin/env python3
"""Final gate step for .github/workflows/load-test.yml (WW-131, B1).

Preserves artifacts uploaded by earlier steps while ensuring the workflow job fails
whenever an executed k6 run returned a non-zero exit code, failed to produce an SLO
report, or produced any SLO with status FAIL. Unmeasured SLOs (NOT_RUN) stay visible
in slo-report.json without hiding real failures.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path


def check_load_result(exit_code: int, report_path: Path) -> tuple[bool, list[str]]:
    reasons: list[str] = []
    if exit_code != 0:
        reasons.append(f"k6 exited with non-zero code {exit_code}")

    if not report_path.is_file():
        reasons.append(f"SLO report missing: {report_path} (k6 aborted or produced no summary)")
        return False, reasons

    try:
        report = json.loads(report_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        reasons.append(f"SLO report unreadable or invalid JSON: {exc}")
        return False, reasons

    slos = report.get("slos")
    if not isinstance(slos, dict):
        reasons.append("SLO report is missing a valid 'slos' mapping")
        return False, reasons

    failed_slos = [
        f"{name} ({entry.get('reason', 'FAIL')})"
        for name, entry in sorted(slos.items())
        if isinstance(entry, dict) and entry.get("status") == "FAIL"
    ]
    if report.get("has_failure") or failed_slos:
        reasons.append("evaluated SLO(s) failed: " + "; ".join(failed_slos or ["has_failure=true"]))

    return len(reasons) == 0, reasons


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--exit-code", required=True, type=int, help="Exit code returned by k6")
    parser.add_argument("--report", required=True, type=Path, help="Path to slo-report.json")
    args = parser.parse_args(argv)

    ok, reasons = check_load_result(args.exit_code, args.report)
    if not ok:
        for reason in reasons:
            print(f"::error::{reason}", file=sys.stderr)
        return 1
    print("load test gate passed (k6 exit_code=0 and zero failing SLOs; NOT_RUN entries remain visible in report)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
