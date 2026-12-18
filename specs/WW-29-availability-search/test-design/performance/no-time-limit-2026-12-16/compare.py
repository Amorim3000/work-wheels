#!/usr/bin/env python3
"""Compares two backend jars in alternating rounds on the rehearsal dataset, plus the most expensive search allowed.

  compare.py <out> <rounds> <duration> <name>=<jar> <name>=<jar>

The extra organization has one hub where all 20 start times fail and ten other hubs, all examined and all full.
Loads: `mix` (SLO2 design), `empty` (only searches with alternatives, 1 to 3 s between them), `extreme-1` (one user, no
pause) and `extreme-50` (50 users, 1 to 3 s between searches, all of them the most expensive search).
A local rehearsal like rehearse.py, which it reuses; it is not the SLO2 measurement (WW-84).
"""
import datetime as dt
import json
import os
import pathlib
import random
import sys
import tempfile
import threading
import time
import uuid

ROOT = pathlib.Path(__file__).resolve().parents[5]
sys.path.insert(0, str(ROOT / "app/load/local"))
import rehearse as r  # noqa: E402

DAY = 24 * 60


def extreme(data):
    rng = random.Random(7)
    new = lambda: str(uuid.UUID(int=rng.getrandbits(128), version=4))
    org, department, hubs = new(), new(), [new() for _ in range(11)]
    sql = [f"INSERT INTO organization (id, name, kind) VALUES ('{org}', 'Extreme', 'CLIENT');",
           "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES"
           f" ('{department}', '{org}', 'Extreme', true, 500);",
           "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes,"
           f" no_show_minutes, version, updated_at) VALUES ('{org}', 120, 20, 10, 15, 0, now());",
           "INSERT INTO account (subject) VALUES ('extreme');",
           "INSERT INTO membership (subject, role, organization_id, department_id) VALUES"
           f" ('extreme', 'EMPLOYEE', '{org}', '{department}');"]
    for h, hub in enumerate(hubs):
        sql.append("INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                   f" VALUES ('{hub}', '{org}', 'Extreme {h}', 'Synthetic', {41 + h * 0.005}, -8.65, 50, 0);")
        for v in range(5):
            vehicle = new()
            sql.append("INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active, current_hub_id)"
                       f" VALUES ('{vehicle}', 'EXT-{h}-{v}', 'CARGO_BIKE', 'AVAILABLE', '{org}', 0, true, '{hub}');")
            for slot in range(32):  # two days back to back; a search of 60 minutes never fits between two bookings
                start = 20 * DAY + v * 18 + slot * 90
                sql.append(
                    "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                    " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min,"
                    " min_battery_pct, no_show_min, deposit_cents, deposit_currency, created_at, status_changed_at) VALUES"
                    f" ('{new()}', '{org}', '{department}', 'synthetic', '{hub}', '{vehicle}', 'CARGO_BIKE', 'CONFIRMED',"
                    f" '{data.at(start)}', '{data.at(start + 80)}', '{data.at(start + 80)}', '{data.at(start + 90)}',"
                    f" '{data.at(start + 15)}', 0, 120, 20, 15, 0, 'EUR', now(), NULL);")
    for v in range(10):  # the quota never exceeds the number of vehicles; these, of another type, leave room in it
        sql.append("INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active, current_hub_id)"
                   f" VALUES ('{new()}', 'EXT-R-{v}', 'ELECTRIC_BIKE', 'AVAILABLE', '{org}', 0, true, '{hubs[0]}');")
    # kind "quota": the script then checks the structure and the empty list, not a next start (there is none in 20).
    request = {"kind": "quota", "hubId": hubs[0], "type": "CARGO_BIKE", "start": data.at(20 * DAY + 300),
               "durationMinutes": 60, "expected": {"vehicles": []}}
    return "BEGIN;" + "\n".join(sql) + "COMMIT; ANALYZE;", {"subject": "extreme", "department": 0}, request


def one_round(jar, out, duration):
    out.mkdir(parents=True)
    base = dt.datetime.now(dt.timezone.utc).replace(minute=0, second=0, microsecond=0)
    data, stop, rows = r.Dataset(base), threading.Event(), {}
    with tempfile.TemporaryDirectory(prefix="ww29-") as temporary:
        work = pathlib.Path(temporary)
        stack = r.Stack(jar, work, work / "backend.log")
        try:
            stack.start()
            stack.psql(data.sql())
            sql, user, request = extreme(data)
            stack.psql(sql)
            users = [{**u, "token": stack.identity.token(u["subject"]), "requests": data.requests(u)} for u in data.users]
            special = {**user, "token": stack.identity.token("extreme"), "requests": [request]}
            threading.Thread(target=r.telemetry_writer, args=(stack, stop), daemon=True).start()
            time.sleep(16)
            stack.search(special, request)
            statements, _ = r.plans(stack, special, request)
            answer = stack.search(special, request)
            rows["extreme statements"] = sum(int(line.split("|")[0]) for line in statements.splitlines() if line)
            assert answer["reason"] == "NO_VEHICLE_AVAILABLE", answer
            assert answer["alternatives"] == {"nextFreeStart": None, "otherHubs": []}, answer
            loads = {"mix": (users, {}), "empty": (users, {"ONLY": "empty"}),
                     "extreme-1": ([special], {"ONLY": "quota", "VUS": 1, "THINK": 0}),
                     "extreme-50": ([special], {"ONLY": "quota"})}
            for name, (who, extra) in loads.items():
                (work / "workload.json").write_text(json.dumps({"users": who}))
                r.k6(stack, out, name, work, {"DURATION": duration, "WARM_UP": "20s", **extra})
                metrics = json.loads((out / f"{name}.json").read_text())["metrics"]
                times = metrics["http_req_duration{name:search}"]
                rows[name] = {"load average": round(os.getloadavg()[0], 1), "requests": times["count"],
                              "med": round(times["med"]), "p95": round(times["p(95)"]), "p99": round(times["p(99)"]),
                              "correct": metrics["search_correct"]["value"]}
                if name in ("mix", "empty"):
                    rows[name]["no next start"] = metrics["alternatives_missing"]["value"]
                if name == "mix":
                    empty = metrics["http_req_duration{kind:empty}"]
                    rows[name]["p95 of empty"] = round(empty["p(95)"])
            rows["backend errors"] = (work / "backend.log").read_text().count(" ERROR ")
        finally:
            stop.set()
            stack.stop()
    return rows


def main():
    out, rounds, duration = pathlib.Path(sys.argv[1]), int(sys.argv[2]), sys.argv[3]
    jars = [argument.split("=", 1) for argument in sys.argv[4:]]
    results = []
    for number in range(rounds):
        for name, jar in jars if number % 2 == 0 else reversed(jars):
            rows = one_round(pathlib.Path(jar).resolve(), out / f"{number + 1}-{name}", duration)
            results.append({"round": number + 1, "version": name, **rows})
            print(json.dumps(results[-1]), flush=True)
            (out / "summary.json").write_text(json.dumps(results, indent=1) + "\n")


if __name__ == "__main__":
    main()
