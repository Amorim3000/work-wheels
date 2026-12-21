#!/usr/bin/env python3
"""Unified 8-SLO evaluation and collection helper for Work Wheels (WW-131, FR06, AC09).

Reuses the existing QA-owned load scripts and backend tests without modifying thresholds:
- SLO1 Booking: POST /api/v1/bookings, p95 < 500 ms, technical errors < 1%, >= 1 genuine 201 creation, 50 VUs x 5 min
- SLO2 Search: p95 < 300 ms, 50 VUs, >= 60 vehicles & >= 10,000 bookings (notes /availability vs spec /vehicles)
- SLO3 Telemetry: p95 lag < 5 s, >= 100 vehicles, >= 10 msg/s for >= 5 min
- SLO4 Consistency: 200 concurrent contenders, 0 overlaps, 0 quota overruns, >= 1 winner
- SLO5 Dashboards: p95 < 800 ms, 25 users, personal dashboard and client KPI tracked separately
- SLO6 Availability: >= 99% successful /actuator/health probes over >= 30 min window
- SLO7 Billing: 0 duplicate ledger entries after >= 100 forced retries/timeouts
- SLO8 Journey: <= 3 screens to confirmed booking (isolated CI vs deployed candidate)

Note on synthetic seed: SyntheticDataset seeds 3 organizations = 1 operator (Work Wheels) + 2 client orgs
(Hospital da Ria, Universidade de Aveiro). `k6-booking-flow.js` expects MIN_ORGS=3 bearer tokens unless overridden
or backed by a 3-client fixture; this gap is reported explicitly and never bypassed by reusing one token.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

THRESHOLDS = {
    "SLO1": {"p95_ms": 500.0, "tech_error_rate": 0.01, "min_vus": 50, "min_duration_s": 300},
    "SLO2": {
        "p95_ms": 300.0,
        "min_vus": 50,
        "min_vehicles": 60,
        "min_bookings": 10000,
    },
    "SLO3": {
        "p95_s": 5.0,
        "min_vehicles": 100,
        "min_msg_per_s": 10.0,
        "min_duration_s": 300,
    },
    "SLO4": {"min_contenders": 200},
    "SLO5": {"p95_ms": 800.0, "min_users": 25},
    "SLO6": {"min_success_ratio": 0.99, "min_window_s": 1800},
    "SLO7": {"min_retries": 100},
    "SLO8": {"max_screens": 3},
}


def _verdict(status: str, reason: str, details: dict | None = None) -> dict:
    return {"status": status, "reason": reason, "details": details or {}}


def evaluate_slo1(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO1 measurement provided")
    if data.get("exit_code", 0) == 108:
        return _verdict("FAIL", "k6 aborted (exit 108): booking endpoint absent or setup failed")
    created = int(data.get("created_201", 0))
    refusals = int(data.get("business_refusals", 0))
    tech_errors = int(data.get("technical_errors", 0))
    total = int(data.get("total_requests", created + refusals + tech_errors))
    p95 = data.get("p95_ms")
    if total <= 0:
        return _verdict("FAIL", "no booking samples recorded")
    if created <= 0:
        return _verdict(
            "FAIL",
            "zero genuine 201 booking creations (business refusals alone do not prove SLO1)",
            {"created_201": created, "business_refusals": refusals},
        )
    if p95 is None:
        return _verdict("FAIL", "missing p95 latency metric")
    error_rate = tech_errors / total
    details = {
        "p95_ms": p95,
        "tech_error_rate": round(error_rate, 6),
        "created_201": created,
        "business_refusals": refusals,
        "technical_errors": tech_errors,
        "total_requests": total,
        "environment": data.get("environment", "unspecified"),
    }
    if p95 >= THRESHOLDS["SLO1"]["p95_ms"]:
        return _verdict("FAIL", f"booking p95 {p95} ms >= 500 ms threshold", details)
    if error_rate >= THRESHOLDS["SLO1"]["tech_error_rate"]:
        return _verdict("FAIL", f"technical error rate {error_rate:.4%} >= 1% threshold", details)
    if data.get("exit_code", 0) != 0:
        return _verdict("FAIL", f"k6 exited with code {data.get('exit_code')}", details)
    env = data.get("environment", "unspecified")
    if env != "reference":
        return _verdict("LOCAL_PASS", f"met SLO1 thresholds on non-reference environment ({env})", details)
    return _verdict("PASS", "booking p95 < 500 ms and technical errors < 1%", details)


def evaluate_slo2(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO2 measurement provided")
    if data.get("exit_code", 0) == 108:
        return _verdict("FAIL", "k6 aborted (exit 108): availability endpoint absent")
    samples = int(data.get("samples", 0))
    vehicles = int(data.get("vehicles", 0))
    bookings = int(data.get("bookings", 0))
    p95 = data.get("p95_ms")
    route = data.get("route", "/api/v1/availability")
    details = {
        "route": route,
        "route_note": "WW-29 exposes GET /api/v1/availability; Product Spec §4.2 table still mentions /vehicles (PO reconciliation pending)",
        "vehicles": vehicles,
        "bookings": bookings,
        "samples": samples,
        "p95_ms": p95,
        "environment": data.get("environment", "unspecified"),
    }
    if route == "/api/v1/vehicles":
        return _verdict("FAIL", "inventory endpoint /api/v1/vehicles cannot substitute availability search", details)
    if samples <= 0:
        return _verdict("FAIL", "no search samples recorded", details)
    if vehicles < THRESHOLDS["SLO2"]["min_vehicles"] or bookings < THRESHOLDS["SLO2"]["min_bookings"]:
        return _verdict(
            "FAIL",
            f"wrong dataset ({vehicles} vehicles, {bookings} bookings; requires >=60 vehicles and >=10000 bookings)",
            details,
        )
    if p95 is None or p95 >= THRESHOLDS["SLO2"]["p95_ms"]:
        return _verdict("FAIL", f"search p95 {p95} ms >= 300 ms threshold", details)
    if data.get("exit_code", 0) != 0:
        return _verdict("FAIL", f"k6 exited with code {data.get('exit_code')}", details)
    env = data.get("environment", "unspecified")
    if env != "reference":
        return _verdict("LOCAL_PASS", f"met SLO2 thresholds on non-reference environment ({env})", details)
    return _verdict("PASS", "search p95 < 300 ms on reference dataset", details)


def evaluate_slo3(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO3 telemetry lag measurement provided")
    samples = int(data.get("samples", 0))
    vehicles = int(data.get("vehicles", 0))
    rate = float(data.get("msg_per_s", 0.0))
    duration_s = float(data.get("duration_s", 0.0))
    p95_s = data.get("p95_s")
    if samples <= 0:
        return _verdict("FAIL", "no persisted telemetry_lag_seconds samples recorded")
    details = {
        "p95_s": p95_s,
        "vehicles": vehicles,
        "msg_per_s": rate,
        "duration_s": duration_s,
        "samples": samples,
    }
    if vehicles < THRESHOLDS["SLO3"]["min_vehicles"] or rate < THRESHOLDS["SLO3"]["min_msg_per_s"]:
        return _verdict("FAIL", "workload below required 100 vehicles and 10 msg/s", details)
    if duration_s < THRESHOLDS["SLO3"]["min_duration_s"]:
        return _verdict("NOT_RUN", f"observation window {duration_s}s < 300s required", details)
    if p95_s is None or p95_s >= THRESHOLDS["SLO3"]["p95_s"]:
        return _verdict("FAIL", f"telemetry lag p95 {p95_s}s >= 5s threshold", details)
    return _verdict("PASS", "telemetry lag p95 < 5s over sustained window", details)


def evaluate_slo4(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO4 concurrency test result provided")
    contenders = int(data.get("contenders", 0))
    overlaps = int(data.get("overlaps", 0))
    quota_overruns = int(data.get("quota_overruns", 0))
    winners = int(data.get("winners", 0))
    details = {
        "contenders": contenders,
        "overlaps": overlaps,
        "quota_overruns": quota_overruns,
        "winners": winners,
        "source": data.get("source", "BookingConcurrencyIT"),
    }
    if contenders < THRESHOLDS["SLO4"]["min_contenders"]:
        return _verdict("FAIL", f"contenders {contenders} < 200 required", details)
    if winners < 1:
        return _verdict("FAIL", "eligible scenario produced zero winners", details)
    if overlaps > 0 or quota_overruns > 0:
        return _verdict(
            "FAIL", f"consistency violation (overlaps={overlaps}, quota_overruns={quota_overruns})", details
        )
    return _verdict("PASS", "zero overlaps and zero quota overruns across >=200 concurrent contenders", details)


def evaluate_slo5(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO5 dashboard/KPI measurement provided")
    personal = data.get("personal_dashboard")
    kpis = data.get("client_kpis")
    users = int(data.get("users", 0))
    details = {"users": users, "personal_dashboard": personal, "client_kpis": kpis}
    if not personal or personal.get("samples", 0) <= 0:
        return _verdict(
            "NOT_RUN", "personal dashboard (WW-89) not measured; client KPIs alone cannot establish SLO5", details
        )
    if not kpis or kpis.get("samples", 0) <= 0:
        return _verdict("NOT_RUN", "client KPIs (WW-90) not measured", details)
    if users < THRESHOLDS["SLO5"]["min_users"]:
        return _verdict("FAIL", f"users {users} < 25 required", details)
    p95_personal = personal.get("p95_ms")
    p95_kpis = kpis.get("p95_ms")
    if p95_personal is None or p95_personal >= THRESHOLDS["SLO5"]["p95_ms"]:
        return _verdict("FAIL", f"personal dashboard p95 {p95_personal} ms >= 800 ms", details)
    if p95_kpis is None or p95_kpis >= THRESHOLDS["SLO5"]["p95_ms"]:
        return _verdict("FAIL", f"client KPIs p95 {p95_kpis} ms >= 800 ms", details)
    return _verdict("PASS", "personal dashboard and client KPIs p95 < 800 ms with >=25 users", details)


def evaluate_slo6(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO6 availability probe window provided")
    total = int(data.get("total_probes", 0))
    ok = int(data.get("ok_probes", 0))
    window_s = float(data.get("window_s", 0.0))
    if total <= 0:
        return _verdict("FAIL", "no availability probes recorded")
    ratio = ok / total
    details = {"total_probes": total, "ok_probes": ok, "success_ratio": round(ratio, 6), "window_s": window_s}
    if window_s < THRESHOLDS["SLO6"]["min_window_s"]:
        return _verdict("NOT_RUN", f"probe window {window_s}s < 1800s (30 min) required", details)
    if ratio < THRESHOLDS["SLO6"]["min_success_ratio"]:
        return _verdict("FAIL", f"availability {ratio:.4%} < 99% threshold", details)
    return _verdict("PASS", "availability >= 99% over >= 30 min window", details)


def evaluate_slo7(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO7 billing idempotency result provided")
    retries = int(data.get("retries", 0))
    duplicates = int(data.get("duplicates", 0))
    details = {
        "retries": retries,
        "duplicates": duplicates,
        "source": data.get("source", "PaymentDuplicationIT"),
        "overtime_status": data.get("overtime_status", "NOT_RUN (WW-118 PR #181 pending merge)"),
    }
    if retries < THRESHOLDS["SLO7"]["min_retries"]:
        return _verdict("FAIL", f"retries {retries} < 100 required", details)
    if duplicates > 0:
        return _verdict("FAIL", f"{duplicates} duplicate ledger entries detected", details)
    return _verdict("PASS", "zero duplicate ledger entries across >=100 forced retries/timeouts", details)


def evaluate_slo8(data: dict | None) -> dict:
    if not data:
        return _verdict("NOT_RUN", "no SLO8 journey screen count provided")
    screens = data.get("screens")
    env = data.get("environment", "isolated-ci")
    details = {
        "screens": screens,
        "screen_count": len(screens) if isinstance(screens, list) else screens,
        "environment": env,
    }
    count = len(screens) if isinstance(screens, list) else int(screens or 0)
    if count <= 0:
        return _verdict("FAIL", "no screens recorded in booking journey", details)
    if count > THRESHOLDS["SLO8"]["max_screens"]:
        return _verdict("FAIL", f"booking journey took {count} screens (> 3 maximum)", details)
    if env != "deployed":
        return _verdict("LOCAL_PASS", f"<=3 screens verified on {env} (deployed origin still pending)", details)
    return _verdict("PASS", "<=3 screens verified on deployed candidate", details)


def evaluate_all(payload: dict) -> dict:
    evaluators = {
        "SLO1": evaluate_slo1,
        "SLO2": evaluate_slo2,
        "SLO3": evaluate_slo3,
        "SLO4": evaluate_slo4,
        "SLO5": evaluate_slo5,
        "SLO6": evaluate_slo6,
        "SLO7": evaluate_slo7,
        "SLO8": evaluate_slo8,
    }
    results = {name: fn(payload.get(name)) for name, fn in evaluators.items()}
    return {
        "schema_version": 1,
        "source_sha": payload.get("source_sha", "unknown"),
        "environment": payload.get("environment", "unspecified"),
        "seed_note": (
            "SyntheticDataset seeds 1 operator (Work Wheels) + 2 client orgs (Hospital da Ria, Universidade de Aveiro). "
            "Do not reuse one token to satisfy k6-booking-flow MIN_ORGS=3."
        ),
        "slos": results,
    }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", required=True, type=Path, help="JSON file holding raw SLO measurements")
    parser.add_argument("--out", type=Path, help="Optional output JSON report path")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero if any SLO is FAIL")
    args = parser.parse_args(argv)
    payload = json.loads(args.input.read_text(encoding="utf-8"))
    report = evaluate_all(payload)
    rendered = json.dumps(report, indent=2, sort_keys=True) + "\n"
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(rendered, encoding="utf-8")
    else:
        print(rendered, end="")
    if args.strict and any(v["status"] == "FAIL" for v in report["slos"].values()):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
