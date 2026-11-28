import unittest
from datetime import UTC, datetime

from simulator import Fleet

NOW = datetime(2026, 11, 19, 10, 0, 0, tzinfo=UTC)


class FleetTest(unittest.TestCase):
    def test_payload_matches_contract_v1(self):
        topic, payload = Fleet(count=1, seed=1).tick(NOW)[0]
        self.assertEqual(topic, "fleet/bike-001/telemetry")
        self.assertEqual(
            set(payload),
            {"schema_version", "vehicle_id", "observed_at", "battery_percent", "hub_id", "locked", "fault_codes"},
        )
        self.assertEqual(payload["schema_version"], 1)
        self.assertEqual(payload["vehicle_id"], "bike-001")
        self.assertEqual(payload["observed_at"], "2026-11-19T10:00:00+00:00")
        self.assertIsInstance(payload["battery_percent"], int)
        self.assertTrue(0 <= payload["battery_percent"] <= 100)
        self.assertEqual(payload["fault_codes"], [])

    def test_same_seed_same_sequence(self):
        a, b = Fleet(count=3, seed=7), Fleet(count=3, seed=7)
        self.assertEqual([a.tick(NOW) for _ in range(20)], [b.tick(NOW) for _ in range(20)])

    def test_fleet_count_and_ids(self):
        self.assertEqual(
            [t for t, _ in Fleet(count=3, seed=1).tick(NOW)], [f"fleet/bike-00{i}/telemetry" for i in (1, 2, 3)]
        )

    def test_battery_never_increases_and_stops_at_zero(self):
        fleet = Fleet(count=1, seed=3, start_battery=2)
        levels = [fleet.tick(NOW)[0][1]["battery_percent"] for _ in range(50)]
        self.assertEqual(levels, sorted(levels, reverse=True))
        self.assertEqual(levels[-1], 0)

    def test_low_battery_start_applies_to_first_vehicle_only(self):
        messages = Fleet(count=2, seed=1, low_battery_start=15).tick(NOW)
        self.assertLessEqual(messages[0][1]["battery_percent"], 15)
        self.assertGreater(messages[1][1]["battery_percent"], 90)

    def test_fault_starts_at_tick_and_persists_on_that_vehicle_only(self):
        fleet = Fleet(count=2, seed=1, fault_at=3, fault_code="E99")
        faults = [[p["fault_codes"] for _, p in fleet.tick(NOW)] for _ in range(4)]
        self.assertEqual(faults, [[[], []], [[], []], [["E99"], []], [["E99"], []]])


if __name__ == "__main__":
    unittest.main()
