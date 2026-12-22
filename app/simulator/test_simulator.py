import os
import unittest
from unittest import mock
from datetime import UTC, datetime

from simulator import Fleet, fleet_from_env

NOW = datetime(2026, 11, 19, 10, 0, 0, tzinfo=UTC)


class FleetTest(unittest.TestCase):
    def test_payload_matches_contract_v1(self):
        topic, payload = Fleet(count=1, seed=1).tick(NOW)[0]
        self.assertEqual(topic, "fleet/bike-001/telemetry")
        self.assertEqual(
            set(payload),
            {
                "schema_version",
                "vehicle_id",
                "observed_at",
                "battery_percent",
                "hub_id",
                "locked",
                "fault_codes",
                "position",
            },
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

    def test_recharge_keeps_every_battery_above_the_threshold_on_a_long_run(self):
        # WW-309: without a recharge, 3 vehicles reach 0 % after about 48 min and nothing can start "now".
        fleet = Fleet(count=3, seed=7, recharge_below=30)
        levels = [p["battery_percent"] for _ in range(2000) for _, p in fleet.tick(NOW)]
        self.assertGreater(min(levels), 30)
        self.assertIn(95, levels[3:])  # it really charged back up, not just stopped draining

    def test_low_battery_vehicle_is_never_recharged(self):
        # The WW-28 low-battery demo depends on the first vehicle staying low.
        fleet = Fleet(count=2, seed=7, low_battery_start=15, recharge_below=30)
        first = [fleet.tick(NOW)[0][1]["battery_percent"] for _ in range(200)]
        self.assertEqual(first, sorted(first, reverse=True))
        self.assertLessEqual(max(first), 15)

    def test_recharge_is_read_from_the_environment(self):
        with mock.patch.dict(os.environ, {"RECHARGE_BELOW": "30"}, clear=False):
            self.assertEqual(fleet_from_env().recharge_below, 30)
        with mock.patch.dict(os.environ, {"RECHARGE_BELOW": ""}, clear=False):
            self.assertIsNone(fleet_from_env().recharge_below)

    def test_low_battery_start_applies_to_first_vehicle_only(self):
        messages = Fleet(count=2, seed=1, low_battery_start=15).tick(NOW)
        self.assertLessEqual(messages[0][1]["battery_percent"], 15)
        self.assertGreater(messages[1][1]["battery_percent"], 90)

    def test_fault_starts_at_tick_and_persists_on_that_vehicle_only(self):
        fleet = Fleet(count=2, seed=1, fault_at=3, fault_code="E99")
        faults = [[p["fault_codes"] for _, p in fleet.tick(NOW)] for _ in range(4)]
        self.assertEqual(faults, [[[], []], [[], []], [["E99"], []], [["E99"], []]])

    def test_position_is_a_fix_near_the_hub_that_never_moves(self):
        fleet = Fleet(count=2, seed=1, hub_position=(40.6303, -8.6575))
        first = [p["position"] for _, p in fleet.tick(NOW)]
        self.assertEqual(
            first, [{"latitude": 40.6303, "longitude": -8.6575}, {"latitude": 40.6304, "longitude": -8.6575}]
        )
        for _ in range(5):
            self.assertEqual([p["position"] for _, p in fleet.tick(NOW)], first)

    def test_gps_off_omits_the_position_field(self):
        _, payload = Fleet(count=1, seed=1, gps=False).tick(NOW)[0]
        self.assertNotIn("position", payload)


if __name__ == "__main__":
    unittest.main()
