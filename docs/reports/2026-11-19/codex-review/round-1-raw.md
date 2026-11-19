1. **Severity: medium — CONFIRMED**  
   **File:** [MqttTelemetryConsumer.java:152](app/backend/src/main/java/pt/ua/workwheels/telemetry/adapter/mqtt/MqttTelemetryConsumer.java:152)  
   **Evidence:** The handler catches processing failures and returns: `catch (RuntimeException failure) { ... log.error(...) }`. The ingestion bean wraps the operation in a transaction at [TelemetryConfiguration.java:46](app/backend/src/main/java/pt/ua/workwheels/telemetry/config/TelemetryConfiguration.java:46), while maintenance runs after the telemetry upsert at [TelemetryService.java:53](app/backend/src/main/java/pt/ua/workwheels/telemetry/application/TelemetryService.java:53).  
   **Consequence:** If marking a vehicle for maintenance fails, the transaction rolls back, but the callback returns normally and acknowledges the QoS 1 message. A redelivery with the same `observed_at` is classified as a duplicate and will not retry the maintenance call. A one-time fault event can therefore leave the vehicle out of maintenance.  
   **Proposed fix:** Keep acknowledging malformed or invalid messages, but provide a durable retry path for transient processing failures—for example, manual acknowledgement after commit plus retry/dead-letter handling, or a transactional outbox. Add an integration test where `markUnderMaintenance` fails and verify the fault is eventually applied.

2. **Severity: medium — CONFIRMED**  
   **File:** [TelemetryMessageParser.java:28](app/backend/src/main/java/pt/ua/workwheels/telemetry/adapter/mqtt/TelemetryMessageParser.java:28)  
   **Evidence:** The parser checks `payload.length > maxPayloadBytes` at line 29, but receives the already-materialized `byte[]` from `message.getPayload()` at [MqttTelemetryConsumer.java:167](app/backend/src/main/java/pt/ua/workwheels/telemetry/adapter/mqtt/MqttTelemetryConsumer.java:167).  
   **Consequence:** The 4096-byte limit prevents parsing oversized payloads but does not prevent the MQTT client from allocating the payload first. A sufficiently large published message can still consume substantial memory before rejection.  
   **Proposed fix:** Configure and enforce a maximum inbound packet size at the MQTT client or broker boundary, in addition to the parser check.

3. **Severity: low — SUSPICION**  
   **File:** [TelemetryMessageParser.java:42](app/backend/src/main/java/pt/ua/workwheels/telemetry/adapter/mqtt/TelemetryMessageParser.java:42)  
   **Evidence:** `if (!version.isIntegralNumber() || version.asInt() != SUPPORTED_SCHEMA_VERSION)` narrows any integral JSON number to an `int` without first checking that it fits.  
   **Consequence:** If the JSON library narrows large integers with Java `int` conversion, a value such as `4294967297` can become `1` and pass the schema-version check. I did not run a parser test to confirm the library’s conversion behavior here.  
   **Proposed fix:** Check `canConvertToInt()` before conversion, or compare the parsed integer value without narrowing; add a test with an out-of-range integer.

I did not run Maven: the requested read-only review environment does not permit build output, and Maven would normally write under `target/`. I left the worktree untouched; it already had changes and an untracked `graphify-out/` directory when I inspected it.

Codex session ID: 01a1f60a-fd88-7340-990e-fd979b9c20e8
Resume in Codex: codex resume 01a1f60a-fd88-7340-990e-fd979b9c20e8
