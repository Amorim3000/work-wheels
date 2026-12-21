#!/usr/bin/env python3
"""Strict 8-SLO evaluation and collection helper for Work Wheels (WW-131, FR06, AC09).

Reuses the existing QA-owned load scripts and backend tests without modifying thresholds:
- SLO1 Booking: POST /api/v1/bookings, 50 VUs x 5 min, p95 < 500 ms, tech errors < 1%, >= 1 genuine 201, body validated
- SLO2 Search: GET /api/v1/availability, 50 VUs x 5 min, p95 < 300 ms, >= 60 vehicles, >= 10,000 bookings,
  >= 3 orgs, >= 6 departments, >= 4 hubs (flags spec table /vehicles discrepancy for PO)
- SLO3 Telemetry: >= 100 vehicles, >= 10 msg/s for >= 5 min, p95 lag < 5 s, persisted updates & timestamps verified
- SLO4 Consistency: >= 200 concurrent contenders, >= 1 winner, explicit 0 overlaps & 0 quota overruns, invariants verified
- SLO5 Dashboards: >= 25 users, p95 < 800 ms, BOTH personal dashboard (/api/v1/me/mobility or /api/v1/me/trips)
  and client KPIs measured separately
- SLO6 Availability: >= 99% probes over >= 1800 s (30 min) on protected /actuator/health, missed intervals counted
- SLO7 Billing: >= 100 forced retries/timeouts, fault injection verified, explicit 0 duplicates, ledger verified
- SLO8 Journey: 1..3 screens ending in a confirmed booking (login/search alone never qualifies)

Strict fail-closed rules:
- Missing required metrics are NEVER defaulted to zero.
- Non-finite values (NaN/Inf), booleans in numeric fields, negative counts and inconsistent totals FAIL.
- Mode `exploratory` (default) allows partial SLO sets; `--strict` fails if any SLO is FAIL or if zero SLOs were evaluated.
- Mode `qualify` requires all 8 SLOs present and PASS (or justified N/A only where explicitly allowed); NOT_RUN,
  LOCAL_PASS and FAIL exit non-zero so an empty or partial JSON can never qualify a release.
"""

from __future__ import annotations

import argparse
import json
import math
import re
import sys
from datetime import datetime
from pathlib import Path

SHA_RE = re.compile(r"^[0-9a-f]{40}$")
VALID_STATUSES = {"PASS", "FAIL", "LOCAL_PASS", "NOT_RUN", "N/A"}

THRESHOLDS = {
    "SLO1": {"p95_ms": 500.0, "tech_error_rate": 0.01, "min_vus": 50, "min_duration_s": 300},
    "SLO2": {
        "p95_ms": 300.0,
        "min_vus": 50,
        "min_duration_s": 300,
        "min_vehicles": 60,
        "min_bookings": 10000,
        "min_organizations": 3,
        "min_departments": 6,
        "min_hubs": 4,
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

PERSONAL_DASHBOARD_ROUTES = {"/api/v1/me/mobility", "/api/v1/me/trips"}
CLIENT_KPI_ROUTES = {"/api/v1/business-kpis"}
PROTECTED_HEALTH_ENDPOINTS = {"/actuator/health", "internal-health-probe"}


def _verdict(status: str, reason: str, details: dict | None = None) -> dict:
    return {"status": status, "reason": reason, "details": details or {}}


def _parse_int(data: dict, key: str, *, allow_zero: bool = True) -> tuple[int | None, str | None]:
    if key not in data or data[key] is None:
        return None, f"missing required field '{key}'"
    val = data[key]
    if isinstance(val, bool) or not isinstance(val, int):
        return None, f"field '{key}' must be an integer (got {type(val).__name__})"
    if val < 0 or (not allow_zero and val == 0):
        op = ">= 0" if allow_zero else "> 0"
        return None, f"field '{key}' must be {op} (got {val})"
    return val, None


def _parse_num(data: dict, key: str, *, allow_zero: bool = True) -> tuple[float | None, str | None]:
    if key not in data or data[key] is None:
        return None, f"missing required field '{key}'"
    val = data[key]
    if isinstance(val, bool) or not isinstance(val, (int, float)):
        return None, f"field '{key}' must be a finite number (got {type(val).__name__})"
    fval = float(val)
    if not math.isfinite(fval):
        return None, f"field '{key}' must be finite (got {val!r})"
    if fval < 0.0 or (not allow_zero and fval == 0.0):
        op = ">= 0" if allow_zero else "> 0"
        return None, f"field '{key}' must be {op} (got {val})"
    return fval, None


def _parse_bool_true(data: dict, key: str) -> str | None:
    if key not in data or data[key] is None:
        return f"missing required boolean field '{key}'"
    if not isinstance(data[key], bool):
        return f"field '{key}' must be a boolean (got {type(data[key]).__name__})"
    if data[key] is not True:
        return f"field '{key}' is false (verification failed or unconfirmed)"
    return None


def _parse_iso_ts(val: object) -> bool:
    if not isinstance(val, str) or not val.strip():
        return False
    try:
        datetime.fromisoformat(val)
        return True
    except ValueError:
        return False


def _validate_exit_code(data: dict, *, required: bool = True) -> str | None:
    if "exit_code" not in data or data["exit_code"] is None:
        return "missing required field 'exit_code'" if required else None
    code = data["exit_code"]
    if isinstance(code, bool) or not isinstance(code, int):
        return f"field 'exit_code' must be an integer (got {type(code).__name__})"
    if code == 108:
        return "k6 aborted (exit 108): endpoint absent or setup failed"
    if code != 0:
        return f"generator exited with non-zero code {code}"
    return None


def _env_value(data: dict, default_env: str = "unspecified") -> str:
    env = data.get("environment", default_env)
    return env if isinstance(env, str) and env.strip() else "unspecified"


def _maybe_na(data: dict) -> dict | None:
    if data.get("status") == "N/A":
        reason = data.get("reason")
        if isinstance(reason, str) and reason.strip():
            return _verdict("N/A", reason.strip(), {"environment": _env_value(data)})
        return _verdict("FAIL", "N/A status requires an explicit non-empty reason")
    return None


def evaluate_slo1(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO1 measurement provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO1 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na
    if data.get("exit_code") == 108:
        return _verdict("FAIL", "k6 aborted (exit 108): booking endpoint absent or setup failed")

    errors: list[str] = []
    created, err = _parse_int(data, "created_201")
    if err:
        errors.append(err)
    refusals, err = _parse_int(data, "business_refusals")
    if err:
        errors.append(err)
    tech_errors, err = _parse_int(data, "technical_errors")
    if err:
        errors.append(err)
    total, err = _parse_int(data, "total_requests", allow_zero=False)
    if err:
        errors.append(err)
    p95, err = _parse_num(data, "p95_ms")
    if err:
        errors.append(err)
    vus, err = _parse_int(data, "vus", allow_zero=False)
    if err:
        errors.append(err)
    duration_s, err = _parse_num(data, "duration_s", allow_zero=False)
    if err:
        errors.append(err)
    err = _parse_bool_true(data, "body_validation_passed")
    if err:
        errors.append(err)
    err = _validate_exit_code(data, required=True)
    if err:
        errors.append(err)
    if errors:
        return _verdict("FAIL", "; ".join(errors), {"environment": _env_value(data, default_env)})

    assert created is not None and refusals is not None and tech_errors is not None
    assert total is not None and p95 is not None and vus is not None and duration_s is not None

    if total != created + refusals + tech_errors:
        return _verdict(
            "FAIL",
            f"inconsistent denominator: total_requests ({total}) != created_201 ({created}) + "
            f"business_refusals ({refusals}) + technical_errors ({tech_errors})",
        )
    error_rate = tech_errors / total
    created_ratio = created / total
    refusal_ratio = refusals / total
    env = _env_value(data, default_env)
    details = {
        "p95_ms": p95,
        "tech_error_rate": round(error_rate, 6),
        "created_ratio": round(created_ratio, 6),
        "refusal_ratio": round(refusal_ratio, 6),
        "created_201": created,
        "business_refusals": refusals,
        "technical_errors": tech_errors,
        "total_requests": total,
        "vus": vus,
        "duration_s": duration_s,
        "environment": env,
    }
    if vus < THRESHOLDS["SLO1"]["min_vus"]:
        return _verdict("FAIL", f"vus {vus} < 50 required", details)
    if duration_s < THRESHOLDS["SLO1"]["min_duration_s"]:
        return _verdict("FAIL", f"duration {duration_s}s < 300s (5 min) required", details)
    if created < 1:
        return _verdict(
            "FAIL",
            "zero genuine 201 booking creations (business refusals alone do not prove SLO1)",
            details,
        )
    if p95 >= THRESHOLDS["SLO1"]["p95_ms"]:
        return _verdict("FAIL", f"booking p95 {p95} ms >= 500 ms threshold", details)
    if error_rate >= THRESHOLDS["SLO1"]["tech_error_rate"]:
        return _verdict("FAIL", f"technical error rate {error_rate:.4%} >= 1% threshold", details)
    if env != "reference":
        return _verdict("LOCAL_PASS", f"met SLO1 thresholds on non-reference environment ({env})", details)
    return _verdict("PASS", "booking p95 < 500 ms and technical errors < 1% (50 VUs x 5 min)", details)


def evaluate_slo2(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO2 measurement provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO2 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na
    if data.get("exit_code") == 108:
        return _verdict("FAIL", "k6 aborted (exit 108): availability endpoint absent")

    route = data.get("route")
    route_note = (
        "Confirmed by PO on 2026-12-21: SLO2 measures GET /api/v1/availability "
        "(300 ms p95 threshold unchanged; Product Spec Google Doc sync owned by PO)"
    )
    if route != "/api/v1/availability":
        return _verdict(
            "FAIL",
            f"invalid route {route!r}: SLO2 must measure GET /api/v1/availability",
            {"route": route, "route_note": route_note},
        )

    errors: list[str] = []
    samples, err = _parse_int(data, "samples", allow_zero=False)
    if err:
        errors.append(err)
    vehicles, err = _parse_int(data, "vehicles")
    if err:
        errors.append(err)
    bookings, err = _parse_int(data, "bookings")
    if err:
        errors.append(err)
    organizations, err = _parse_int(data, "organizations")
    if err:
        errors.append(err)
    departments, err = _parse_int(data, "departments")
    if err:
        errors.append(err)
    hubs, err = _parse_int(data, "hubs")
    if err:
        errors.append(err)
    vus, err = _parse_int(data, "vus", allow_zero=False)
    if err:
        errors.append(err)
    duration_s, err = _parse_num(data, "duration_s", allow_zero=False)
    if err:
        errors.append(err)
    p95, err = _parse_num(data, "p95_ms")
    if err:
        errors.append(err)
    err = _validate_exit_code(data, required=True)
    if err:
        errors.append(err)
    if errors:
        return _verdict("FAIL", "; ".join(errors), {"route": route, "route_note": route_note})

    assert samples is not None and vehicles is not None and bookings is not None
    assert organizations is not None and departments is not None and hubs is not None
    assert vus is not None and duration_s is not None and p95 is not None
    env = _env_value(data, default_env)
    details = {
        "route": route,
        "route_note": route_note,
        "vehicles": vehicles,
        "bookings": bookings,
        "organizations": organizations,
        "departments": departments,
        "hubs": hubs,
        "vus": vus,
        "duration_s": duration_s,
        "samples": samples,
        "p95_ms": p95,
        "environment": env,
    }
    t = THRESHOLDS["SLO2"]
    if vus < t["min_vus"]:
        return _verdict("FAIL", f"vus {vus} < 50 required", details)
    if duration_s < t["min_duration_s"]:
        return _verdict("FAIL", f"duration {duration_s}s < 300s required", details)
    if vehicles < t["min_vehicles"] or bookings < t["min_bookings"]:
        return _verdict(
            "FAIL",
            f"wrong dataset ({vehicles} vehicles, {bookings} bookings; requires >=60 and >=10000)",
            details,
        )
    if organizations < t["min_organizations"] or departments < t["min_departments"] or hubs < t["min_hubs"]:
        return _verdict(
            "FAIL",
            f"wrong topology (orgs={organizations}, depts={departments}, hubs={hubs}; "
            "requires >=3 orgs, >=6 depts, >=4 hubs)",
            details,
        )
    if p95 >= t["p95_ms"]:
        return _verdict("FAIL", f"search p95 {p95} ms >= 300 ms threshold", details)
    if env != "reference":
        return _verdict("LOCAL_PASS", f"met SLO2 thresholds on non-reference environment ({env})", details)
    return _verdict("PASS", "search p95 < 300 ms on reference dataset (50 VUs x 5 min)", details)


def evaluate_slo3(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO3 telemetry lag measurement provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO3 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na

    errors: list[str] = []
    persisted, err = _parse_int(data, "persisted_updates", allow_zero=False)
    if err:
        errors.append(err)
    vehicles, err = _parse_int(data, "vehicles")
    if err:
        errors.append(err)
    rate, err = _parse_num(data, "msg_per_s")
    if err:
        errors.append(err)
    duration_s, err = _parse_num(data, "duration_s", allow_zero=False)
    if err:
        errors.append(err)
    p95_s, err = _parse_num(data, "p95_s")
    if err:
        errors.append(err)
    err = _parse_bool_true(data, "timestamps_verified")
    if err:
        errors.append(err)
    if errors:
        return _verdict("FAIL", "; ".join(errors))

    assert persisted is not None and vehicles is not None and rate is not None
    assert duration_s is not None and p95_s is not None
    env = _env_value(data, default_env)
    details = {
        "p95_s": p95_s,
        "vehicles": vehicles,
        "msg_per_s": rate,
        "duration_s": duration_s,
        "persisted_updates": persisted,
        "environment": env,
    }
    t = THRESHOLDS["SLO3"]
    if vehicles < t["min_vehicles"] or rate < t["min_msg_per_s"]:
        return _verdict("FAIL", "workload below required 100 vehicles and 10 msg/s", details)
    if duration_s < t["min_duration_s"]:
        return _verdict("FAIL", f"observation window {duration_s}s < 300s required", details)
    if p95_s >= t["p95_s"]:
        return _verdict("FAIL", f"telemetry lag p95 {p95_s}s >= 5s threshold", details)
    if env != "reference":
        return _verdict("LOCAL_PASS", f"met SLO3 thresholds on non-reference environment ({env})", details)
    return _verdict("PASS", "telemetry lag p95 < 5s over sustained window", details)


def evaluate_slo4(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO4 concurrency test result provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO4 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na

    errors: list[str] = []
    contenders, err = _parse_int(data, "contenders")
    if err:
        errors.append(err)
    overlaps, err = _parse_int(data, "overlaps")
    if err:
        errors.append(err)
    quota_overruns, err = _parse_int(data, "quota_overruns")
    if err:
        errors.append(err)
    winners, err = _parse_int(data, "winners")
    if err:
        errors.append(err)
    err = _parse_bool_true(data, "invariants_verified")
    if err:
        errors.append(err)
    if errors:
        return _verdict("FAIL", "; ".join(errors))

    assert contenders is not None and overlaps is not None
    assert quota_overruns is not None and winners is not None
    details = {
        "contenders": contenders,
        "overlaps": overlaps,
        "quota_overruns": quota_overruns,
        "winners": winners,
        "source": data.get("source", "BookingConcurrencyIT"),
        "environment": _env_value(data, default_env),
    }
    if contenders < THRESHOLDS["SLO4"]["min_contenders"]:
        return _verdict("FAIL", f"contenders {contenders} < 200 required", details)
    if winners < 1:
        return _verdict("FAIL", "eligible scenario produced zero winners", details)
    if overlaps > 0 or quota_overruns > 0:
        return _verdict(
            "FAIL",
            f"consistency violation (overlaps={overlaps}, quota_overruns={quota_overruns})",
            details,
        )
    return _verdict(
        "PASS",
        "zero overlaps and zero quota overruns across >=200 concurrent contenders",
        details,
    )


def evaluate_slo5(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO5 dashboard/KPI measurement provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO5 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na

    # Propagate generator failure immediately so a failed or aborted k6 run never appears as NOT_RUN or PASS.
    if "exit_code" in data and data["exit_code"] is not None:
        exit_err = _validate_exit_code(data, required=True)
        if exit_err:
            return _verdict("FAIL", exit_err, {"environment": _env_value(data, default_env)})

    personal = data.get("personal_dashboard")
    kpis = data.get("client_kpis")
    if not isinstance(personal, dict) and not isinstance(kpis, dict):
        return _verdict(
            "NOT_RUN",
            "neither personal dashboard (GET /api/v1/me/mobility) nor client KPIs (GET /api/v1/business-kpis) measured",
        )
    if not isinstance(personal, dict):
        return _verdict(
            "NOT_RUN",
            "personal dashboard (WW-89: GET /api/v1/me/mobility) not measured; "
            "client KPIs alone cannot establish SLO5",
            {"client_kpis": kpis},
        )
    if not isinstance(kpis, dict):
        return _verdict(
            "NOT_RUN",
            "client KPIs (WW-90: GET /api/v1/business-kpis) not measured; "
            "personal dashboard alone cannot establish SLO5",
            {"personal_dashboard": personal},
        )

    errors: list[str] = []
    users, err = _parse_int(data, "users", allow_zero=False)
    if err:
        errors.append(err)
    err = _validate_exit_code(data, required=True)
    if err:
        errors.append(err)
    p_samples, err = _parse_int(personal, "samples", allow_zero=False)
    if err:
        errors.append(f"personal_dashboard.{err}")
    p_p95, err = _parse_num(personal, "p95_ms")
    if err:
        errors.append(f"personal_dashboard.{err}")
    if personal.get("route") not in PERSONAL_DASHBOARD_ROUTES:
        errors.append(f"personal_dashboard.route must be one of {sorted(PERSONAL_DASHBOARD_ROUTES)}")
    k_samples, err = _parse_int(kpis, "samples", allow_zero=False)
    if err:
        errors.append(f"client_kpis.{err}")
    k_p95, err = _parse_num(kpis, "p95_ms")
    if err:
        errors.append(f"client_kpis.{err}")
    if kpis.get("route") not in CLIENT_KPI_ROUTES:
        errors.append(f"client_kpis.route must be one of {sorted(CLIENT_KPI_ROUTES)}")
    if errors:
        return _verdict("FAIL", "; ".join(errors))

    assert users is not None and p_samples is not None and p_p95 is not None
    assert k_samples is not None and k_p95 is not None
    env = _env_value(data, default_env)
    details = {
        "users": users,
        "personal_dashboard": personal,
        "client_kpis": kpis,
        "environment": env,
    }
    if users < THRESHOLDS["SLO5"]["min_users"]:
        return _verdict("FAIL", f"users {users} < 25 required", details)
    if p_p95 >= THRESHOLDS["SLO5"]["p95_ms"]:
        return _verdict("FAIL", f"personal dashboard p95 {p_p95} ms >= 800 ms", details)
    if k_p95 >= THRESHOLDS["SLO5"]["p95_ms"]:
        return _verdict("FAIL", f"client KPIs p95 {k_p95} ms >= 800 ms", details)
    if env != "reference":
        return _verdict("LOCAL_PASS", f"met SLO5 thresholds on non-reference environment ({env})", details)
    return _verdict("PASS", "personal dashboard and client KPIs p95 < 800 ms with >=25 users", details)


def evaluate_slo6(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO6 availability probe window provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO6 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na

    endpoint = data.get("endpoint")
    if endpoint not in PROTECTED_HEALTH_ENDPOINTS:
        return _verdict(
            "FAIL",
            f"endpoint {endpoint!r} is not an authorized protected health probe ({sorted(PROTECTED_HEALTH_ENDPOINTS)})",
        )
    errors: list[str] = []
    total, err = _parse_int(data, "total_probes", allow_zero=False)
    if err:
        errors.append(err)
    ok, err = _parse_int(data, "ok_probes")
    if err:
        errors.append(err)
    expected_intervals, err = _parse_int(data, "expected_intervals", allow_zero=False)
    if err:
        errors.append(err)
    missed_intervals, err = _parse_int(data, "missed_intervals")
    if err:
        errors.append(err)
    window_s, err = _parse_num(data, "window_s", allow_zero=False)
    if err:
        errors.append(err)
    if errors:
        return _verdict("FAIL", "; ".join(errors))

    assert total is not None and ok is not None and expected_intervals is not None
    assert missed_intervals is not None and window_s is not None
    if ok > total:
        return _verdict("FAIL", f"ok_probes ({ok}) exceeds total_probes ({total})")
    if total + missed_intervals < expected_intervals:
        return _verdict(
            "FAIL",
            f"inconsistent probe counts: total_probes ({total}) + missed_intervals ({missed_intervals}) "
            f"< expected_intervals ({expected_intervals})",
        )
    probe_ratio = ok / total
    window_ratio = ok / expected_intervals
    env = _env_value(data, default_env)
    details = {
        "endpoint": endpoint,
        "total_probes": total,
        "ok_probes": ok,
        "expected_intervals": expected_intervals,
        "missed_intervals": missed_intervals,
        "probe_success_ratio": round(probe_ratio, 6),
        "window_success_ratio": round(window_ratio, 6),
        "window_s": window_s,
        "environment": env,
    }
    if window_s < THRESHOLDS["SLO6"]["min_window_s"]:
        return _verdict("FAIL", f"probe window {window_s}s < 1800s (30 min) required", details)
    if probe_ratio < THRESHOLDS["SLO6"]["min_success_ratio"] or window_ratio < THRESHOLDS["SLO6"]["min_success_ratio"]:
        return _verdict(
            "FAIL",
            f"availability below 99% (probe={probe_ratio:.4%}, window={window_ratio:.4%})",
            details,
        )
    if env not in {"reference", "deployed"}:
        return _verdict("LOCAL_PASS", f"availability >= 99% on non-deployed environment ({env})", details)
    return _verdict("PASS", "availability >= 99% over >= 30 min window", details)


def evaluate_slo7(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO7 billing idempotency result provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO7 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na

    errors: list[str] = []
    retries, err = _parse_int(data, "retries")
    if err:
        errors.append(err)
    duplicates, err = _parse_int(data, "duplicates")
    if err:
        errors.append(err)
    err = _parse_bool_true(data, "fault_injection_verified")
    if err:
        errors.append(err)
    err = _parse_bool_true(data, "ledger_verified")
    if err:
        errors.append(err)
    if errors:
        return _verdict("FAIL", "; ".join(errors))

    assert retries is not None and duplicates is not None
    details = {
        "retries": retries,
        "duplicates": duplicates,
        "source": data.get("source", "PaymentDuplicationIT"),
        "overtime_status": data.get(
            "overtime_status",
            "covered by OvertimeDuplicationIT on main (WW-118 #181 merged)",
        ),
        "environment": _env_value(data, default_env),
    }
    if retries < THRESHOLDS["SLO7"]["min_retries"]:
        return _verdict("FAIL", f"retries {retries} < 100 required", details)
    if duplicates > 0:
        return _verdict("FAIL", f"{duplicates} duplicate ledger entries detected", details)
    return _verdict(
        "PASS",
        "zero duplicate ledger entries across >=100 forced retries/timeouts",
        details,
    )


def evaluate_slo8(data: dict | None, *, default_env: str = "unspecified") -> dict:
    if data is None:
        return _verdict("NOT_RUN", "no SLO8 journey screen count provided")
    if not isinstance(data, dict):
        return _verdict("FAIL", "SLO8 payload must be an object")
    na = _maybe_na(data)
    if na:
        return na

    errors: list[str] = []
    screens = data.get("screens")
    if not isinstance(screens, list) or len(screens) == 0 or not all(isinstance(s, str) and s.strip() for s in screens):
        errors.append("field 'screens' must be a non-empty list of screen identifiers")
    err = _parse_bool_true(data, "booking_confirmed")
    if err:
        errors.append(err)
    booking_ref = data.get("booking_id") or data.get("vehicle_assigned")
    if not isinstance(booking_ref, str) or not booking_ref.strip():
        errors.append("missing confirmation reference ('booking_id' or 'vehicle_assigned')")
    if errors:
        return _verdict("FAIL", "; ".join(errors))

    assert isinstance(screens, list)
    env = _env_value(data, default_env)
    details = {
        "screens": screens,
        "screen_count": len(screens),
        "booking_ref": booking_ref,
        "environment": env,
    }
    if len(screens) > THRESHOLDS["SLO8"]["max_screens"]:
        return _verdict("FAIL", f"booking journey took {len(screens)} screens (> 3 maximum)", details)
    if env != "deployed":
        return _verdict("LOCAL_PASS", f"<=3 screens verified on {env} (deployed origin still pending)", details)
    return _verdict("PASS", "<=3 screens to confirmed booking verified on deployed candidate", details)


def evaluate_all(payload: dict, *, mode: str = "exploratory") -> dict:
    if not isinstance(payload, dict):
        raise TypeError("input payload must be a JSON object")
    default_env = _env_value(payload, "unspecified")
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
    results = {name: fn(payload.get(name), default_env=default_env) for name, fn in evaluators.items()}

    source_sha = payload.get("source_sha", "unknown")
    executed_at = payload.get("executed_at")
    identity_errors: list[str] = []
    if mode == "qualify":
        if not isinstance(source_sha, str) or not SHA_RE.match(source_sha):
            identity_errors.append("source_sha must be a 40-hex commit SHA")
        if not _parse_iso_ts(executed_at):
            identity_errors.append("executed_at must be an ISO-8601 timestamp")
        if default_env not in {"reference", "deployed"}:
            identity_errors.append(
                f"environment must be 'reference' or 'deployed' for qualification (got {default_env!r})"
            )

    evaluated_count = sum(1 for v in results.values() if v["status"] != "NOT_RUN")
    has_fail = any(v["status"] == "FAIL" for v in results.values())
    all_qualified = not identity_errors and all(v["status"] == "PASS" for v in results.values())
    return {
        "schema_version": 2,
        "mode": mode,
        "source_sha": source_sha,
        "environment": default_env,
        "executed_at": executed_at,
        "identity_errors": identity_errors,
        "evaluated_count": evaluated_count,
        "qualified": all_qualified,
        "has_failure": has_fail,
        "seed_note": (
            "SyntheticDataset seeds 1 operator (Work Wheels) + 2 client orgs (Hospital da Ria, Universidade de Aveiro). "
            "Use app/deploy/prepare-load-fixture.py to provision a 3rd client org without reusing tokens."
        ),
        "slos": results,
    }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", required=True, type=Path, help="JSON file holding raw SLO measurements")
    parser.add_argument("--out", type=Path, help="Optional output JSON report path")
    parser.add_argument(
        "--mode",
        choices=("exploratory", "qualify"),
        default="exploratory",
        help="exploratory allows partial runs; qualify requires all 8 SLOs PASS with valid identity",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Exit 1 on any FAIL or when zero SLOs were evaluated (always enforced in qualify mode)",
    )
    args = parser.parse_args(argv)
    payload = json.loads(args.input.read_text(encoding="utf-8"))
    report = evaluate_all(payload, mode=args.mode)
    rendered = json.dumps(report, indent=2, sort_keys=True) + "\n"
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(rendered, encoding="utf-8")
    else:
        print(rendered, end="")

    if args.mode == "qualify":
        return 0 if report["qualified"] else 1
    if args.strict and (report["has_failure"] or report["evaluated_count"] == 0):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
