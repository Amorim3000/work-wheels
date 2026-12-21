#!/usr/bin/env python3
"""Adapter converting raw k6 `--summary-export` JSON into normalized `slo-runner.py` input (WW-131).

Never fabricates missing metrics: if the raw k6 summary lacks explicit counters (for example plain
`app/load/k6-booking-flow.js` without `booking_created_201`), those fields are omitted so
`slo-runner.py` fails closed instead of guessing.
"""

from __future__ import annotations

import argparse
import json
import sys
from datetime import UTC, datetime
from pathlib import Path


def _metric(metrics: dict, name: str) -> dict | None:
    val = metrics.get(name)
    return val if isinstance(val, dict) else None


def _value(metrics: dict, name: str, field: str):
    m = _metric(metrics, name)
    if not m:
        return None
    values = m.get("values")
    if isinstance(values, dict) and field in values:
        return values[field]
    if field in m:
        return m[field]
    return None


def _int_or_none(val) -> int | None:
    if isinstance(val, bool) or val is None:
        return None
    if isinstance(val, int):
        return val
    if isinstance(val, float) and val.is_integer():
        return int(val)
    return None


def adapt(
    summary: dict,
    *,
    scenario: str,
    source_sha: str,
    origin: str,
    environment: str,
    vus: int,
    duration_s: float,
    exit_code: int,
    raw_summary_path: str,
    dataset: dict | None = None,
    executed_at: str | None = None,
) -> dict:
    metrics = summary.get("metrics")
    if not isinstance(metrics, dict):
        raise ValueError("k6 summary JSON is missing a 'metrics' object")

    ts = executed_at or datetime.now(UTC).isoformat().replace("+00:00", "Z")
    out: dict = {
        "source_sha": source_sha,
        "origin": origin,
        "environment": environment,
        "executed_at": ts,
        "raw_summary": raw_summary_path,
        "scenario": scenario,
    }

    if scenario in {"slo1-booking", "booking-flow"}:
        entry: dict = {
            "environment": environment,
            "vus": vus,
            "duration_s": duration_s,
            "exit_code": exit_code,
        }
        p95 = _value(metrics, "http_req_duration{name:book}", "p(95)")
        if p95 is not None:
            entry["p95_ms"] = p95
        created = _int_or_none(_value(metrics, "booking_created_201", "count"))
        refused = _int_or_none(_value(metrics, "booking_business_refused", "count"))
        tech_err = _int_or_none(_value(metrics, "booking_technical_errors", "count"))
        if created is not None:
            entry["created_201"] = created
        if refused is not None:
            entry["business_refusals"] = refused
        if tech_err is not None:
            entry["technical_errors"] = tech_err
        book_reqs = _int_or_none(_value(metrics, "http_reqs{name:book}", "count"))
        if book_reqs is not None:
            entry["total_requests"] = book_reqs
        body_rate = _value(metrics, "booking_body_valid", "rate")
        if isinstance(body_rate, (int, float)) and not isinstance(body_rate, bool):
            entry["body_validation_passed"] = body_rate == 1.0
        out["SLO1"] = entry

    elif scenario == "availability":
        ds = dataset or {}
        entry = {
            "route": "/api/v1/availability",
            "environment": environment,
            "vus": vus,
            "duration_s": duration_s,
            "exit_code": exit_code,
        }
        p95 = _value(metrics, "http_req_duration{name:search}", "p(95)")
        if p95 is not None:
            entry["p95_ms"] = p95
        samples = _int_or_none(_value(metrics, "http_reqs{name:search}", "count"))
        if samples is not None:
            entry["samples"] = samples
        for key in ("vehicles", "bookings", "organizations", "departments", "hubs"):
            if key in ds:
                entry[key] = ds[key]
        out["SLO2"] = entry

    elif scenario == "dashboards":
        entry = {"environment": environment, "users": vus}
        fleet_p95 = _value(metrics, "http_req_duration{name:fleet}", "p(95)")
        fleet_count = _int_or_none(_value(metrics, "http_reqs{name:fleet}", "count"))
        if fleet_p95 is not None and fleet_count is not None:
            entry["client_kpis"] = {"samples": fleet_count, "p95_ms": fleet_p95}
        # Only populate personal_dashboard when the summary actually contains /api/v1/me/* samples.
        me_p95 = _value(metrics, "http_req_duration{name:mobility}", "p(95)")
        me_count = _int_or_none(_value(metrics, "http_reqs{name:mobility}", "count"))
        if me_p95 is not None and me_count is not None:
            entry["personal_dashboard"] = {
                "route": "/api/v1/me/mobility",
                "samples": me_count,
                "p95_ms": me_p95,
            }
        out["SLO5"] = entry

    else:
        raise ValueError(f"unsupported scenario: {scenario!r}")

    return out


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--summary", required=True, type=Path, help="Raw k6 summary JSON")
    parser.add_argument(
        "--scenario",
        required=True,
        choices=("slo1-booking", "booking-flow", "availability", "dashboards"),
    )
    parser.add_argument("--sha", required=True, help="40-hex commit SHA")
    parser.add_argument("--origin", required=True, help="Target origin URL")
    parser.add_argument("--environment", required=True, help="local, staging, or reference")
    parser.add_argument("--vus", required=True, type=int)
    parser.add_argument("--duration-s", required=True, type=float)
    parser.add_argument("--exit-code", required=True, type=int)
    parser.add_argument("--dataset-json", type=Path, help="Optional dataset counts JSON")
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)

    summary = json.loads(args.summary.read_text(encoding="utf-8"))
    dataset = json.loads(args.dataset_json.read_text(encoding="utf-8")) if args.dataset_json else None
    normalized = adapt(
        summary,
        scenario=args.scenario,
        source_sha=args.sha,
        origin=args.origin,
        environment=args.environment,
        vus=args.vus,
        duration_s=args.duration_s,
        exit_code=args.exit_code,
        raw_summary_path=str(args.summary),
        dataset=dataset,
    )
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(normalized, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
