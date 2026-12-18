#!/usr/bin/env python3
"""Local rehearsal of SLO2 on a synthetic dataset of the size the SLO names (60 vehicles, 10 000 bookings).

  rehearse.py --jar <backend jar> --out <results directory> [--duration 2m] [--warm-up 30s]

Starts a disposable PostgreSQL container and the given backend jar, signs its own short-lived tokens with a key made for
the run, loads the seeded dataset, runs k6 (the mix, then only searches that need alternatives), and stores the plans of
the statements the application really executed (auto_explain) and the number of statements per request.
It is NOT the SLO2 measurement: the load generator, the database and the application share one machine. WW-84 owns that.
"""

import argparse
import base64
import datetime as dt
import functools
import hashlib
import http.server
import json
import pathlib
import random
import re
import secrets
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa

SEED = 29_2026
VEHICLES, BOOKINGS = 60, 10_000
K6 = "grafana/k6:2.3.0"
POSTGRES = "postgres:18-alpine"
TURNAROUND = 10
HERE = pathlib.Path(__file__).resolve().parent
ISSUER = "http://rehearsal.invalid/"
AUDIENCE = "work-wheels-api"


def run(*command, **kwargs):
    return subprocess.run(command, check=True, text=True, capture_output=True, **kwargs).stdout


# ---- dataset ---------------------------------------------------------------------------------------------------------
class Dataset:
    """Every value comes from the seed; times are minutes after `base`, so the content hash does not depend on today."""

    def __init__(self, base):
        self.base = base
        self.rng = random.Random(SEED)
        self.rows = {
            k: []
            for k in (
                "organization",
                "department",
                "hub",
                "use_rules",
                "account",
                "membership",
                "vehicle",
                "vehicle_telemetry_state",
                "booking",
            )
        }
        self.bookings = []  # vehicle index, department index, status, start, end
        self.departments, self.hubs, self.vehicles, self.users = [], [], [], []
        self.build()

    def id(self):
        return str(uuid.UUID(int=self.rng.getrandbits(128), version=4))

    def build(self):
        rng = self.rng
        # Four hubs for three organizations, 15 vehicles each: the first organization has two.
        hub_owners = [0, 0, 1, 2]
        orgs = [self.id() for _ in range(3)]
        for i, org in enumerate(orgs):
            for k in range(2):
                # The second department of each organization is the one that runs into its quota.
                self.departments.append({"id": self.id(), "org": i, "quota": 60 if k == 0 else 1})
        for h, owner in enumerate(hub_owners):
            self.hubs.append({"id": self.id(), "org": owner, "lat": 40.63 + h * 0.005})
        for v in range(VEHICLES):
            hub = v // 15
            self.vehicles.append(
                {
                    "id": self.id(),
                    "name": f"LOAD-{v:03d}",
                    "hub": hub,
                    "org": hub_owners[hub],
                    "type": "CARGO_BIKE" if v % 5 == 0 else "ELECTRIC_BIKE",
                    "reading": "fresh" if v % 10 < 7 else "stale" if v % 10 < 9 else "never",
                }
            )
        for u in range(50):
            department = u % 6
            self.users.append({"subject": f"load-{u:02d}", "department": department})

        def book(vehicle, start, end, status="CONFIRMED", department=None):
            org = self.vehicles[vehicle]["org"]
            if department is None:
                department = org * 2  # the department with room, so that only the planned window exhausts a quota
            self.bookings.append((vehicle, department, status, start, end))

        day = 24 * 60
        # Window A (day 20): every cargo bike of the first hub is taken back to back, so a search there needs alternatives.
        for vehicle in [v for v in range(15) if v % 5 == 0]:
            for slot in range(12):
                book(vehicle, 20 * day + slot * 90, 20 * day + slot * 90 + 80)
        # Window B (day 22): one vehicle keeps the small department of each organization at its quota of 1 all day.
        for org, vehicle in enumerate((1, 31, 46)):
            for slot in range(16):
                book(vehicle, 22 * day + slot * 90, 22 * day + slot * 90 + 80, department=org * 2 + 1)
        # Ordinary future use, about one booking per vehicle and day, never in the two windows.
        while len(self.bookings) < BOOKINGS // 5:
            vehicle = rng.randrange(VEHICLES)
            start = rng.randrange(1, 30) * day + rng.randrange(0, 22 * 60)
            length = rng.randrange(15, 121, 5)
            if start // day in (20, 21, 22) or not self.free(vehicle, start, start + length):
                continue
            book(vehicle, start, start + length)
        # History: three vehicles with 1 000 bookings each, the rest spread; these rows must not cost the search anything.
        history = [v for v in (2, 17, 33) for _ in range(1000)]
        history += [rng.randrange(VEHICLES) for _ in range(BOOKINGS - len(self.bookings) - len(history))]
        position = {}
        for vehicle in history:
            end = position.get(vehicle, -60) - rng.randrange(20, 200)
            start = end - rng.randrange(15, 121, 5)
            position[vehicle] = start - TURNAROUND
            status = rng.choices(("STARTED", "CANCELLED", "RELEASED"), (6, 3, 1))[0]
            book(vehicle, start, end, status)
        assert len(self.bookings) == BOOKINGS
        self.org_ids = orgs

    def free(self, vehicle, start, end, turnaround=TURNAROUND):
        return not any(
            v == vehicle and s in ("CONFIRMED", "STARTED") and start < e + TURNAROUND and b < end + turnaround
            for v, _, s, b, e in self.bookings
            if b > -200
        )

    def digest(self):
        content = json.dumps([self.org_ids, self.departments, self.hubs, self.vehicles, self.bookings])
        return hashlib.sha256(content.encode()).hexdigest()

    def at(self, minute):
        return (self.base + dt.timedelta(minutes=minute)).strftime("%Y-%m-%dT%H:%M:%SZ")

    def sql(self):
        out = ["BEGIN;"]

        def insert(table, columns, rows):
            for i in range(0, len(rows), 1000):
                values = ",\n".join(
                    "(" + ",".join("NULL" if c is None else "'" + str(c) + "'" for c in r) + ")"
                    for r in rows[i : i + 1000]
                )
                out.append(f"INSERT INTO {table} ({columns}) VALUES\n{values};")

        insert(
            "organization",
            "id, name, kind",
            [(o, f"Load organization {i}", "CLIENT") for i, o in enumerate(self.org_ids)],
        )
        insert(
            "department",
            "id, organization_id, name, is_default, quota",
            [
                (d["id"], self.org_ids[d["org"]], f"Department {i}", i % 2 == 0, d["quota"])
                for i, d in enumerate(self.departments)
            ],
        )
        insert(
            "hub",
            "id, organization_id, name, location, latitude, longitude, physical_capacity, version",
            [
                (h["id"], self.org_ids[h["org"]], f"Load hub {i}", "Synthetic", h["lat"], -8.65, 50, 0)
                for i, h in enumerate(self.hubs)
            ],
        )
        insert(
            "use_rules",
            "organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes,"
            " no_show_minutes, version, updated_at",
            [(o, 120, 20, TURNAROUND, 15, 0, self.at(0)) for o in self.org_ids],
        )
        insert("account", "subject", [(u["subject"],) for u in self.users])
        insert(
            "membership",
            "subject, role, organization_id, department_id",
            [
                (u["subject"], "EMPLOYEE", self.org_ids[u["department"] // 2], self.departments[u["department"]]["id"])
                for u in self.users
            ],
        )
        insert(
            "vehicle",
            "id, identifier, type, state, organization_id, version, active, current_hub_id",
            [
                (v["id"], v["name"], v["type"], "AVAILABLE", self.org_ids[v["org"]], 0, True, self.hubs[v["hub"]]["id"])
                for v in self.vehicles
            ],
        )
        insert(
            "vehicle_telemetry_state",
            "vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at",
            [
                (v["id"], 40 + i, "any", False, "{}", self.at(-60), self.at(-60))
                for i, v in enumerate(self.vehicles)
                if v["reading"] != "never"
            ],
        )
        rng = random.Random(SEED + 1)
        rows = []
        for vehicle, department, status, start, end in self.bookings:
            v = self.vehicles[vehicle]
            rows.append(
                (
                    str(uuid.UUID(int=rng.getrandbits(128), version=4)),
                    self.org_ids[v["org"]],
                    self.departments[department]["id"],
                    "synthetic",
                    self.hubs[v["hub"]]["id"],
                    v["id"],
                    v["type"],
                    status,
                    "USER" if status == "CANCELLED" else None,
                    self.at(start),
                    self.at(end),
                    self.at(end),
                    self.at(end + TURNAROUND),
                    self.at(start + 15),
                    0,
                    120,
                    20,
                    15,
                    0,
                    "EUR",
                    self.at(start - 60),
                    None if status == "CONFIRMED" else self.at(start),
                )
            )
        insert(
            "booking",
            "id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type, status, cancel_reason,"
            " start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min,"
            " min_battery_pct, no_show_min, deposit_cents, deposit_currency, created_at, status_changed_at",
            rows,
        )
        out.append("COMMIT; ANALYZE;")
        return "\n".join(out)

    # The expected answers, from the dataset and the published rules only.
    def expected(self, hub, kind, start, minutes):
        return sorted(
            v["name"]
            for i, v in enumerate(self.vehicles)
            if v["hub"] == hub and v["type"] == kind and self.free(i, start, start + minutes)
        )

    def requests(self, user):
        rng = random.Random(f"{SEED}-{user['subject']}")
        org = user["department"] // 2
        small = user["department"] % 2 == 1
        own = [i for i, h in enumerate(self.hubs) if h["org"] == org]
        foreign = [i for i, h in enumerate(self.hubs) if h["org"] != org]
        day, result = 24 * 60, []

        def add(kind, hub, vehicle_type, start, minutes, **expected):
            result.append(
                {
                    "kind": kind,
                    "hubId": self.hubs[hub]["id"],
                    "type": vehicle_type,
                    "start": start if start == "now" else self.at(start),
                    "durationMinutes": minutes,
                    "expected": expected,
                }
            )

        while sum(r["kind"] == "found" for r in result) < 12:
            hub, minutes = rng.choice(own), rng.randrange(15, 121, 5)
            start = rng.choice([d for d in range(1, 30) if d not in (20, 21, 22)]) * day + rng.randrange(0, 22 * 60)
            kind = rng.choices(("ELECTRIC_BIKE", "CARGO_BIKE"), (9, 1))[0]
            vehicles = self.expected(hub, kind, start, minutes)
            if vehicles:
                add("found", hub, kind, start, minutes, vehicles=vehicles)
        for _ in range(2):
            add("now", rng.choice(own), "ELECTRIC_BIKE", "now", rng.randrange(15, 60, 5))
            add("invalid", rng.choice(own), "ELECTRIC_BIKE", 2 * day, 121, code="MAX_DURATION")
            add("foreign", rng.choice(foreign), "ELECTRIC_BIKE", 2 * day, 60)
        if org == 0:
            for _ in range(3):
                start = 20 * day + rng.randrange(0, 600)
                following = next(m for m in range(start + 1, 22 * day) if self.expected(0, "CARGO_BIKE", m, 60))
                add("empty", 0, "CARGO_BIKE", start, 60, vehicles=[], nextFreeStart=self.at(following))
        if small:
            start = 22 * day + rng.randrange(0, 1000)
            add("quota", own[0], "ELECTRIC_BIKE", start, 60, vehicles=[])
        return result


# ---- identity --------------------------------------------------------------------------------------------------------
b64 = lambda data: base64.urlsafe_b64encode(data).rstrip(b"=").decode()


class Identity:
    def __init__(self):
        self.key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        numbers = self.key.public_key().public_numbers()
        as_bytes = lambda n: n.to_bytes((n.bit_length() + 7) // 8, "big")
        self.jwks = json.dumps(
            {
                "keys": [
                    {
                        "kty": "RSA",
                        "use": "sig",
                        "alg": "RS256",
                        "kid": "rehearsal",
                        "n": b64(as_bytes(numbers.n)),
                        "e": b64(as_bytes(numbers.e)),
                    }
                ]
            }
        )

    def token(self, subject):
        now = int(time.time())
        parts = [
            b64(json.dumps(p).encode())
            for p in (
                {"alg": "RS256", "typ": "JWT", "kid": "rehearsal"},
                {
                    "iss": ISSUER,
                    "sub": subject,
                    "aud": AUDIENCE,
                    "iat": now,
                    "exp": now + 7200,
                    "groups": ["work-wheels-employee"],
                    "scope": "openid profile email",
                },
            )
        ]
        signature = self.key.sign(".".join(parts).encode(), padding.PKCS1v15(), hashes.SHA256())
        return ".".join([*parts, b64(signature)])


# ---- the run ---------------------------------------------------------------------------------------------------------
class Stack:
    def __init__(self, jar, work, log):
        self.name = "ww29-rehearsal-" + secrets.token_hex(3)
        self.password = secrets.token_hex(12)
        self.identity = Identity()
        self.backend = None
        self.jar, self.work, self.log = jar, work, log

    def psql(self, sql, role="postgres"):
        return run(
            "docker",
            "exec",
            "-i",
            self.name,
            "psql",
            "-U",
            role,
            "-d",
            "workwheels",
            "-v",
            "ON_ERROR_STOP=1",
            "-qAt",
            input=sql,
        )

    def start(self):
        (self.work / "jwks").mkdir()
        (self.work / "jwks/jwks.json").write_text(self.identity.jwks)
        handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(self.work / "jwks"))
        handler.log_message = lambda *a: None
        self.jwks = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=self.jwks.serve_forever, daemon=True).start()
        run(
            "docker",
            "run",
            "-d",
            "--rm",
            "--name",
            self.name,
            "-e",
            "POSTGRES_PASSWORD=" + self.password,
            "-e",
            "POSTGRES_DB=workwheels",
            "-p",
            "127.0.0.1::5432",
            POSTGRES,
            "postgres",
            "-c",
            "shared_preload_libraries=auto_explain,pg_stat_statements",
        )
        for _ in range(60):
            # The image restarts once after initialization: ask over TCP, which only the final server answers.
            if (
                subprocess.run(
                    ["docker", "exec", self.name, "pg_isready", "-h", "127.0.0.1", "-q"], check=False
                ).returncode
                == 0
            ):
                break
            time.sleep(1)
        self.psql(f"""
            CREATE EXTENSION pg_stat_statements;
            CREATE ROLE ww_app LOGIN NOSUPERUSER NOBYPASSRLS PASSWORD '{self.password}';
            GRANT USAGE ON SCHEMA public TO ww_app;
            ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ww_app;
            ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO ww_app;""")
        port = run("docker", "port", self.name, "5432").strip().splitlines()[0].rsplit(":", 1)[1]
        self.url = "http://127.0.0.1:18129"
        environment = {
            "PATH": "/usr/bin:/bin",
            "SERVER_PORT": "18129",
            "SERVER_ADDRESS": "127.0.0.1",
            "DB_URL": f"jdbc:postgresql://127.0.0.1:{port}/workwheels",
            "DB_USER": "ww_app",
            "DB_PASSWORD": self.password,
            "DB_MIGRATION_USER": "postgres",
            "DB_MIGRATION_PASSWORD": self.password,
            "MQTT_ENABLED": "false",
            "OIDC_ISSUER_URI": ISSUER,
            "OIDC_AUDIENCE": AUDIENCE,
            "WW_ENVIRONMENT": "rehearsal",
            "OIDC_JWK_SET_URI": f"http://127.0.0.1:{self.jwks.server_port}/jwks.json",
        }
        java = shutil.which("java")
        self.log_file = self.log.open("w")
        self.backend = subprocess.Popen(
            [java, "-Xmx768m", "-jar", str(self.jar)],
            env=environment,
            cwd=self.work,
            stdout=self.log_file,
            stderr=subprocess.STDOUT,
        )
        for _ in range(120):
            try:
                urllib.request.urlopen(self.url + "/actuator/health/liveness", timeout=2)
                return
            except urllib.error.HTTPError as error:
                if error.code in (401, 403, 404):
                    return
            except OSError:
                pass
            if self.backend.poll() is not None:
                break
            time.sleep(1)
        raise SystemExit(f"the backend did not start; see {self.log}")

    def stop(self):
        if self.backend:
            self.backend.terminate()
            self.backend.wait(20)
        subprocess.run(["docker", "rm", "-f", self.name], capture_output=True, check=False)

    def search(self, user, request):
        query = urllib.parse.urlencode({k: request[k] for k in ("hubId", "type", "start", "durationMinutes")})
        call = urllib.request.Request(
            f"{self.url}/api/v1/availability?{query}", headers={"Authorization": "Bearer " + user["token"]}
        )
        with urllib.request.urlopen(call, timeout=30) as response:
            return json.load(response)


def telemetry_writer(stack, stop):
    """Fresh vehicles keep reporting; without this every reading would be stale after 50 seconds."""
    while not stop.wait(15):
        stack.psql(
            "UPDATE vehicle_telemetry_state SET observed_at = now(), received_at = now() WHERE vehicle_id IN"
            " (SELECT id FROM vehicle WHERE (right(identifier, 1))::int < 7)"
        )


def k6(stack, out, name, work, extra):
    command = [
        "docker",
        "run",
        "--rm",
        "--network",
        "host",
        "-u",
        "0",
        "-v",
        f"{HERE.parent}:/load:ro",
        "-v",
        f"{work}:/data",
        "-e",
        "BASE_URL=" + stack.url,
        "-e",
        "DATA=/data/workload.json",
    ]
    for key, value in extra.items():
        command += ["-e", f"{key}={value}"]
    result = subprocess.run(
        [*command, K6, "run", "--quiet", "--summary-export", f"/data/{name}.json", "/load/k6-availability.js"],
        text=True,
        capture_output=True,
        check=False,
    )
    (out / f"{name}.txt").write_text(re.sub(r"\x1b\[[0-9;]*m", "", result.stdout + result.stderr))
    shutil.copy(work / f"{name}.json", out / f"{name}.json")
    return result.returncode


def plans(stack, user, request):
    """The plans PostgreSQL used for one real request (auto_explain), and its statements grouped by text."""
    stack.psql(
        "ALTER SYSTEM SET auto_explain.log_min_duration = 0; ALTER SYSTEM SET auto_explain.log_analyze = on;"
        "ALTER SYSTEM SET auto_explain.log_buffers = on; ALTER SYSTEM SET auto_explain.log_timing = off;"
    )
    stack.psql("SELECT pg_reload_conf(), pg_stat_statements_reset()")
    time.sleep(1)
    since = dt.datetime.now(dt.UTC).isoformat()
    stack.search(user, request)
    time.sleep(1)
    statements = stack.psql(
        "SELECT calls, rows, regexp_replace(query, '\\s+', ' ', 'g') FROM pg_stat_statements s"
        " JOIN pg_roles r ON r.oid = s.userid WHERE rolname = 'ww_app' ORDER BY calls DESC, query"
    )
    log = subprocess.run(["docker", "logs", "--since", since, stack.name], capture_output=True, text=True, check=False)
    stack.psql("ALTER SYSTEM SET auto_explain.log_min_duration = -1")
    stack.psql("SELECT pg_reload_conf()")
    return statements, log.stdout + log.stderr


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--jar", required=True, type=pathlib.Path)
    parser.add_argument("--out", required=True, type=pathlib.Path)
    parser.add_argument("--duration", default="2m")
    parser.add_argument("--warm-up", default="30s")
    options = parser.parse_args()
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))  # so that the container and the backend are always removed
    options.out.mkdir(parents=True, exist_ok=True)
    base = dt.datetime.now(dt.UTC).replace(minute=0, second=0, microsecond=0)
    data = Dataset(base)
    print("dataset", len(data.vehicles), "vehicles", len(data.bookings), "bookings sha256", data.digest(), flush=True)
    stop = threading.Event()
    with tempfile.TemporaryDirectory(prefix="ww29-") as temporary:
        work = pathlib.Path(temporary)
        stack = Stack(options.jar.resolve(), work, work / "backend.log")
        try:
            stack.start()
            stack.psql(data.sql())
            fingerprint = "SELECT md5(string_agg(t::text || xmin::text, '|' ORDER BY id)) FROM booking t"
            before = stack.psql(fingerprint)
            users = [
                {**u, "token": stack.identity.token(u["subject"]), "requests": data.requests(u)} for u in data.users
            ]
            (work / "workload.json").write_text(json.dumps({"users": users}))
            threading.Thread(target=telemetry_writer, args=(stack, stop), daemon=True).start()
            time.sleep(16)
            user = next(u for u in users if any(r["kind"] == "empty" for r in u["requests"]))
            for kind in ("found", "now", "empty"):
                request = next(r for r in user["requests"] if r["kind"] == kind)
                stack.search(user, request)
                statements, log = plans(stack, user, request)
                (options.out / f"statements-{kind}.txt").write_text(statements)
                (options.out / f"plans-{kind}.txt").write_text(log)
                print(
                    kind,
                    "statements per request:",
                    sum(int(l.split("|")[0]) for l in statements.splitlines() if l),
                    flush=True,
                )
            runs = {"mix": {}, "empty-only": {"ONLY": "empty", "THINK": "0"}}
            codes = {
                name: k6(
                    stack,
                    options.out,
                    "k6-" + name,
                    work,
                    {"DURATION": options.duration, "WARM_UP": options.warm_up, **extra},
                )
                for name, extra in runs.items()
            }
            unchanged = stack.psql(fingerprint) == before
            errors = (work / "backend.log").read_text().count(" ERROR ")
            summary = {
                "datasetSha256": data.digest(),
                "vehicles": VEHICLES,
                "bookings": BOOKINGS,
                "seed": SEED,
                "k6ExitCodes": codes,
                "bookingRowsUnchanged": unchanged,
                "backendErrors": errors,
                "images": [K6, POSTGRES],
                "jarSha256": hashlib.sha256(options.jar.read_bytes()).hexdigest(),
            }
            (options.out / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
            print(json.dumps(summary, indent=2))
            return 0 if unchanged and not any(codes.values()) else 1
        finally:
            stop.set()
            if (work / "backend.log").exists():
                shutil.copy(work / "backend.log", options.out / "backend.log")
            stack.stop()


if __name__ == "__main__":
    sys.exit(main())
