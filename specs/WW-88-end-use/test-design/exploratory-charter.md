# WW-88 exploratory charter — end-trip API boundary

## Mission

Explore whether only an employee can end a trip and whether malformed return-hub payloads are refused without changing the active trip or vehicle.

## Personas and actions

- Employee: submit a valid end request, then omit `hubId`, submit an empty string, and submit a malformed UUID.
- Client Manager: attempt the same end route.
- Platform Admin: attempt the same end route.
- For every refusal, inspect the HTTP result and persisted vehicle state. Do not send a valid end request from a non-employee persona.

## Session record — 2026-12-17

- Executed as a focused MockMvc/Testcontainers session in `EndTripConcurrencyIT.returnRouteExplorationRejectsOtherPersonasAndMalformedHubPayloads`.
- Client Manager and Platform Admin each received 403. Employee requests with `{}`, empty `hubId`, or malformed UUID each received 422 `VALIDATION_FAILED`. The vehicle remained `IN_USE` after all five refusals.
- The first exploratory assertion expected 400 for malformed bodies; the observed 422 matched `contracts/rest-trip-end.md` (422 is reserved for validation failures), so the oracle was corrected and the class passed 8/8.
- This session covers API authorization and payload boundaries. It does not evaluate visual usability, screen-reader behavior, or a human operator's end-to-end experience; those remain in the independent QA/Playwright scope.
