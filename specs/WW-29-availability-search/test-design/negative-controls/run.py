#!/usr/bin/env python3
"""Breaks one availability rule at a time and reports which tests notice (negative controls).

Run it in a disposable composed tree (see ../../composition/compose.sh), never in the working copy:
  run.py <composed tree> [M1 M7 ...]
Each violation is applied to production code, the WW-29 unit and PostgreSQL suites run, and the file is restored.
A control that SURVIVES means the suite would accept the broken rule. M0 changes nothing and must pass.
"""
import pathlib
import re
import subprocess
import sys

BOOKING = "src/main/java/pt/ua/workwheels/booking/"
SEARCH = BOOKING + "application/SearchAvailability.java"
SERVICE = BOOKING + "application/AvailabilityService.java"
JDBC = BOOKING + "adapter/persistence/JdbcBookingRepository.java"
SELECTOR = BOOKING + "domain/VehicleSelector.java"
INTERVAL = BOOKING + "domain/BookingInterval.java"
CONTROLLER = BOOKING + "adapter/web/AvailabilityController.java"

UNIT = ("AvailabilityTest,SearchDecisionTest,NextFreeStartTest,NearestHubsTest,AlternativesCompletionTest,"
        "SearchConnectionUseTest,AvailabilityPropertiesTest,AvailabilityPictTest")
POSTGRES = "AvailabilitySearchIT,AvailabilityApiIT,AvailabilityAgreementIT,AvailabilityPostgresIT"

CONTROLS = [
    ("M0", "no change", None, "", ""),
    ("M1", "search ignores the turnaround of the new request (BR22)", SEARCH,
     r"end\.plus\(rules\.turnaround\(\)\)", "end"),
    ("M2", "search ignores the department's bookings in the quota (BR2)", SEARCH,
     r"store\.overlappingQuotaIntervals\(\s*command\.organizationId\(\), departmentId, usage\)", "List.of()"),
    ("M3", "minimum battery is 0 in the search (BR4)", SEARCH, r"rules\.minBatteryPercent\(\)", "0"),
    ("M4", "list in reverse order (BR20)", SEARCH, r"assigned\.ranked\(\)\.stream\(\)",
     "assigned.ranked().reversed().stream()"),
    ("M5", "battery percentage never returned (AC1)", SEARCH, r"c\.batteryPercent\(\),", "null,"),
    ("M6", "an immediate start lists nothing (AC1)", SEARCH, r"\.toList\(\);\n        }\n        String reason",
     ".toList();\n            if (parsed.startsNow()) vehicles = List.of();\n        }\n        String reason"),
    ("M7", "a cancelled booking still blocks the vehicle (BR1)", JDBC,
     r"(AND status IN \('CONFIRMED', 'STARTED')(\)\s+AND blocked_until > \? AND start_at)",
     r"\1, 'CANCELLED'\2"),
    ("M15", "a vehicle counts as rested only after more than 60 minutes (BR20)", SELECTOR,
     r"compareTo\(BATTERY_PRIORITY_GAP\) < 0", "compareTo(BATTERY_PRIORITY_GAP) <= 0"),
    ("M16", "one rested vehicle changes the order of all (BR20 revision 1, revoked)", SELECTOR,
     r"= isBelowThreshold\((?:left|right)\);", "= candidates.stream().allMatch(VehicleSelector::isBelowThreshold);"),
    ("M17", "a start in less than five minutes is accepted", SEARCH,
     r"BookingRequestPolicy\.validateFutureLead\(startProbe, now\);", ""),
    ("M18", "this very instant, written out, is not immediate", SEARCH, r"parsed\.startsImmediatelyAt\(now\)",
     "parsed.startsNow()"),
    ("M19", "a start in less than five minutes is suggested", SERVICE,
     r"probeStart\.isBefore\(earliestStart\)", "false"),
    ("M14", "a trip that used no time still uses quota", JDBC, r" AND quota_end > start_at\n", "\n"),
    ("M8", "other hubs farthest first (RQ-12)", SERVICE, r"\.thenComparing\(h -> h\.id\(\)\.toString\(\)\)\)",
     ".thenComparing(h -> h.id().toString()).reversed())"),
    ("M9", "next free start ignores the quota (FR-014)", SERVICE,
     r"if \(!QuotaPolicy\.admits\(deptIntervals, usage, effectiveQuota\)\) \{", "if (false) {"),
    ("M10", "intervals closed on the right (BR1)", INTERVAL, r"other\.start\.isBefore\(end\)",
     "!other.start.isAfter(end)"),
    ("M11", "only bookings that start before the request overlap (BR1)", INTERVAL,
     r"other\.start\.isBefore\(end\)", "!other.start.isAfter(start)"),
    ("M12", "a reading is never stale (BR5)", SERVICE, r"!freshnessPolicy\.assess\(lt, now\)\.stale\(\)", "true"),
    ("M13", "another hub's vehicles are counted from the caller's hub only (FR-014)", SERVICE,
     r"hubVehicles\.candidates\(hub\.id\(\), type\)", "hubVehicles.candidates(requestedHub.id(), type).stream()"
     ".filter(v -> requestedHub.id().equals(v.currentHubId())).toList()"),
]


def run(tree, suites):
    out = subprocess.run(["./mvnw", "-o", "-B", "-ntp", "-Dspotless.check.skip=true", "-Dmaven.test.failure.ignore=true",
                          "-Dtest=" + suites[0], "-Dit.test=" + suites[1], "verify"],
                         cwd=tree, capture_output=True, text=True, timeout=1800).stdout
    if "COMPILATION ERROR" in out:
        return None
    totals = [tuple(map(int, t)) for t in re.findall(
        r"Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: \d+$", out, re.M)]
    if len(totals) != 2:
        raise SystemExit("unexpected Maven output:\n" + out[-3000:])
    failing = sorted(set(re.findall(r"^\[ERROR\]   (\w+)\.", out, re.M)))
    return [(n, f + e) for n, f, e in totals], failing


def main():
    tree = pathlib.Path(sys.argv[1]).resolve()
    backend = tree / "app/backend"
    if subprocess.run(["git", "status", "--porcelain", "--untracked-files=no"], cwd=tree, capture_output=True,
                      text=True).stdout.strip():
        raise SystemExit("the tree has local changes; use a fresh composition")
    wanted = set(sys.argv[2:])
    print("| # | Broken rule | Unit tests failing | PostgreSQL tests failing | Verdict | Test classes |")
    print("|---|---|---|---|---|---|", flush=True)
    for key, rule, name, pattern, replacement in CONTROLS:
        if wanted and key not in wanted:
            continue
        path = backend / name if name else None
        original = path.read_text() if path else None
        try:
            if path:
                broken, count = re.subn(pattern, replacement, original)
                if count < 1:
                    raise SystemExit(f"{key}: the rule was not found in {name}")
                path.write_text(broken)
            result = run(backend, (UNIT, POSTGRES))
        finally:
            if path:
                path.write_text(original)
        if result is None:
            print(f"| {key} | {rule} | - | - | DOES NOT COMPILE | |", flush=True)
            continue
        ((units, unit_failed), (its, it_failed)), failing = result
        verdict = ("passes" if not unit_failed + it_failed else "FAILS") if not path else (
            "detected" if unit_failed + it_failed else "SURVIVES")
        print(f"| {key} | {rule} | {unit_failed}/{units} | {it_failed}/{its} | {verdict} | {', '.join(failing)} |",
              flush=True)


if __name__ == "__main__":
    main()
