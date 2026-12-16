# Mutation testing (PIT) of the WW-29 classes

The project gate targets `booking.domain` and its thresholds; neither was changed. This is an extra local run on the classes that decide a search. Two runs, on the composed tree:

| Classes | Tests | Mutations | Killed | Not covered |
|---|---|---|---|---|
| `SearchAvailability`, `AvailabilityService`, `Availability`, `BookingInterval`, `QuotaPolicy`, `VehicleSelector`, `BookingRequestPolicy` | unit tests of `booking.availability` and `booking.domain`, without the property tests | 184 | 180 (98 %) | 0 |
| `AvailabilityController` | `AvailabilityApiIT`, `AvailabilityFailureIT` | 12 | see below | 0 |

The first run killed 167 of 182 (92 %). Its survivors led to these tests and one defect:

| Survivor | Outcome |
|---|---|
| seven changes to the distance formula | `NearestHubsTest` now compares three cities with a different formula (angle between position vectors) |
| second page of candidate starts never read | `NextFreeStartTest.candidatesBeyondTheFirstPageAreReadWhenTheQuotaSkipsThem` |
| alternatives returned as null | the in-memory world requires alternatives exactly when there is a reason |
| the past-start check | **defect**: a wrong duration hid a past start, against FR-002. Fixed (`98ae603` red, `46191f9` green) |
| the hub's organization not checked by the search | the fake `Hubs.find` now returns foreign hubs, so the search must refuse them |
| vehicles of other hubs kept as candidates | `SearchDecisionTest.theTelemetryOfVehiclesAtOtherHubsIsNotRead` |
| outcome counters of the controller | `AvailabilityApiIT.everySearchIsCountedOnceUnderItsOutcome`, and the error count in `AvailabilityFailureIT` |
