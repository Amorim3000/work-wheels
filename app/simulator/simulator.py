"""Minimal synthetic fleet telemetry publisher; not a real hardware or booking adapter."""
import json
import os
import random
import time
from datetime import datetime, timezone

import paho.mqtt.client as mqtt

HOST = os.getenv("MQTT_HOST", "broker")
FLEET_COUNT = max(1, int(os.getenv("FLEET_COUNT", "3")))
INTERVAL_SECONDS = max(1, int(os.getenv("INTERVAL_SECONDS", "10")))

def main() -> None:
    client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2)
    while True:
        try:
            client.connect(HOST, 1883, keepalive=60)
            break
        except OSError as error:
            print(f"MQTT not ready: {error}", flush=True)
            time.sleep(2)
    client.loop_start()
    batteries = {i: 95 for i in range(1, FLEET_COUNT + 1)}
    while True:
        for vehicle_id in batteries:
            batteries[vehicle_id] = max(0, batteries[vehicle_id] - random.choice((0, 0, 1)))
            payload = {
                "schema_version": 1,
                "vehicle_id": f"bike-{vehicle_id:03d}",
                "observed_at": datetime.now(timezone.utc).isoformat(),
                "battery_percent": batteries[vehicle_id],
                "hub_id": "hub-001",
                "locked": True,
                "fault_codes": [],
            }
            client.publish(f"fleet/{payload['vehicle_id']}/telemetry", json.dumps(payload), qos=1)
        time.sleep(INTERVAL_SECONDS)

if __name__ == "__main__":
    main()
