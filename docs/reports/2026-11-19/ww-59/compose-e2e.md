# WW-59 + WW-25 real Docker Compose run (integration branch, 2026-11-19)
Stack: db, broker, simulator (SIM_FAULT_AT=4), backend, frontend, real Authentik 2026.8.5. Output of app/scripts/demo-telemetry.sh:

== waiting for backend
{
    "groups": [
        "liveness",
        "readiness"
    ],
    "status": "UP"
}
== real Authentik token for ines.duarte (fleet manager)
== registering bike-001 (201 created, 409 already registered)
201
== waiting for simulator messages to be applied
== latest telemetry row
 identifier | battery_percent | hub_id  | locked | fault_codes |          observed_at          |          received_at          
------------+-----------------+---------+--------+-------------+-------------------------------+-------------------------------
 bike-001   |              89 | hub-001 | t      | {E42}       | 2026-11-19 23:00:34.356998+00 | 2026-11-19 23:00:34.359208+00
(1 row)

== vehicle as seen through the fleet API (state shows MAINTENANCE once a fault was applied)
[{'id': '5a698c53-6789-4ead-95c3-2f43b354fbf8', 'identifier': 'bike-001', 'type': 'ELECTRIC_BIKE', 'state': 'MAINTENANCE', 'attributes': {'model': 'Demo-E1'}, 'organizationId': None, 'version': 1}]
== backend log lines
backend-1  | 2026-11-19T22:58:53.230Z  INFO 1 --- [work-wheels] [           main] o.f.core.internal.command.DbMigrate      : Migrating schema "public" to version "2 - telemetry state"
backend-1  | 2026-11-19T22:58:55.379Z  INFO 1 --- [work-wheels] [-wheels-backend] p.u.w.t.a.mqtt.MqttTelemetryConsumer     : MQTT connected to tcp://broker:1883
backend-1  | 2026-11-19T22:58:55.382Z  INFO 1 --- [work-wheels] [-wheels-backend] p.u.w.t.a.mqtt.MqttTelemetryConsumer     : MQTT subscribed to fleet/+/telemetry (QoS 1)
backend-1  | 2026-11-19T23:00:34.374Z  INFO 1 --- [work-wheels] [-wheels-backend] p.u.w.t.application.TelemetryService     : Telemetry applied vehicle=bike-001 battery=89% hub=hub-001 locked=true faults=[E42] observedAt=2026-11-19T23:00:34.356998Z
backend-1  | 2026-11-19T23:00:34.385Z  INFO 1 --- [work-wheels] [-wheels-backend] p.u.w.t.application.TelemetryService     : Vehicle bike-001 marked under maintenance by fault codes [E42]
== counters (authenticated): http://localhost:8080/actuator/metrics/telemetry.messages?tag=result:applied
{"availableTags":[],"measurements":[{"statistic":"COUNT","value":1.0}],"name":"telemetry.messages"}

## docker compose ps
wwi2-authentik-db-1 Up 3 minutes (healthy)
wwi2-authentik-server-1 Up 2 minutes (healthy)
wwi2-authentik-worker-1 Up About a minute (healthy)
wwi2-backend-1 Up About a minute (health: starting)
wwi2-broker-1 Up 3 minutes (healthy)
wwi2-db-1 Up 3 minutes (healthy)
wwi2-frontend-1 Up About a minute
wwi2-simulator-1 Up 3 minutes

## counters
Telemetry applied log lines: 1
