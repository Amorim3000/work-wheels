"""Synthetic fleet telemetry publisher: contract v1 on fleet/{vehicle_id}/telemetry, QoS 1.

Standalone on purpose (ADR 0006): it knows only the broker and the message contract, never the backend.
Not a real hardware or booking adapter.
"""

import json
import os
import random
import time
from datetime import UTC, datetime

SCHEMA_VERSION = 1


class Fleet:
    """Deterministic for a given seed: same seed, same battery curve and fault timing.

    recharge_below: when a battery would fall to this level or lower, the vehicle is recharged to start_battery, so a
    long-running demo never runs out of usable vehicles (WW-309). None keeps the old drain-to-zero curve. The
    low-battery vehicle (low_battery_start) is never recharged, so the WW-28 low-battery demo still works.
    """

    def __init__(
        self,
        count=3,
        seed=None,
        start_battery=95,
        low_battery_start=None,
        fault_at=None,
        fault_code="E42",
        fault_vehicle="bike-001",
        hub_position=(40.6303, -8.6575),
        gps=True,
        recharge_below=None,
    ):
        self.rng = random.Random(seed)
        self.ids = [f"bike-{i:03d}" for i in range(1, count + 1)]
        self.start_battery = start_battery
        self.batteries = {vehicle: start_battery for vehicle in self.ids}
        self.never_recharged = set()
        if low_battery_start is not None:
            self.batteries[self.ids[0]] = low_battery_start
            self.never_recharged.add(self.ids[0])
        self.recharge_below = recharge_below
        self.fault_at = fault_at
        self.fault_code = fault_code
        self.fault_vehicle = fault_vehicle
        self.ticks = 0
        # Parked and locked at the hub, a few metres apart: the position never changes (WW-28, R-4).
        self.positions = {
            vehicle: {
                "latitude": round(hub_position[0] + 0.0001 * i, 6),
                "longitude": round(hub_position[1], 6),
            }
            for i, vehicle in enumerate(self.ids)
        }
        self.gps = gps

    def tick(self, now):
        """One message per vehicle. A fault, once started, persists on that vehicle."""
        self.ticks += 1
        messages = []
        for vehicle in self.ids:
            self.batteries[vehicle] = max(0, self.batteries[vehicle] - self.rng.choice((0, 0, 1)))
            if (
                self.recharge_below is not None
                and vehicle not in self.never_recharged
                and self.batteries[vehicle] <= self.recharge_below
            ):
                self.batteries[vehicle] = self.start_battery
            faulty = self.fault_at is not None and vehicle == self.fault_vehicle and self.ticks >= self.fault_at
            payload = {
                "schema_version": SCHEMA_VERSION,
                "vehicle_id": vehicle,
                "observed_at": now.astimezone(UTC).isoformat(),
                "battery_percent": self.batteries[vehicle],
                "hub_id": "hub-001",
                "locked": True,
                "fault_codes": [self.fault_code] if faulty else [],
            }
            if self.gps:
                payload["position"] = dict(self.positions[vehicle])
            messages.append((f"fleet/{vehicle}/telemetry", payload))
        return messages


def _optional_int(name):
    value = os.getenv(name)
    return int(value) if value else None


def fleet_from_env():
    return Fleet(
        count=max(1, int(os.getenv("FLEET_COUNT", "3"))),
        seed=_optional_int("SEED"),
        start_battery=min(100, max(0, int(os.getenv("START_BATTERY", "95")))),
        low_battery_start=_optional_int("LOW_BATTERY_START"),
        fault_at=_optional_int("FAULT_AT"),
        fault_code=os.getenv("FAULT_CODE", "E42"),
        fault_vehicle=os.getenv("FAULT_VEHICLE", "bike-001"),
        hub_position=(float(os.getenv("HUB_LATITUDE", "40.6303")), float(os.getenv("HUB_LONGITUDE", "-8.6575"))),
        gps=os.getenv("GPS", "1") != "0",
        recharge_below=_optional_int("RECHARGE_BELOW"),
    )


def main():
    import paho.mqtt.client as mqtt

    host = os.getenv("MQTT_HOST", "broker")
    interval = max(1, int(os.getenv("INTERVAL_SECONDS", "10")))
    fleet = fleet_from_env()
    client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2)
    if os.getenv("MQTT_USERNAME"):  # the deployment broker requires credentials; the local one is anonymous
        client.username_pw_set(os.environ["MQTT_USERNAME"], os.getenv("MQTT_PASSWORD", ""))
    while True:
        try:
            client.connect(host, int(os.getenv("MQTT_PORT", "1883")), keepalive=60)
            break
        except OSError as error:
            print(f"MQTT not ready: {error}", flush=True)
            time.sleep(2)
    client.loop_start()
    while True:
        for topic, payload in fleet.tick(datetime.now(UTC)):
            client.publish(topic, json.dumps(payload), qos=1)
            print(f"published {topic} battery={payload['battery_percent']} faults={payload['fault_codes']}", flush=True)
        time.sleep(interval)


if __name__ == "__main__":
    main()
