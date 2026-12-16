# Mutation testing (PIT) of the WW-29 classes

The project gate targets `booking.domain` and its thresholds; neither was changed. This is an extra local run on the classes that decide a search. Two runs, on the composed tree (the rules on `bdee749`, the controller on `68aad36`; its class did not change since):

| Classes | Tests | Mutations | Killed | Not covered |
|---|---|---|---|---|
| `SearchAvailability`, `AvailabilityService`, `Availability`, `BookingInterval`, `QuotaPolicy`, `VehicleSelector`, `BookingRequestPolicy` | unit tests of `booking.availability` and `booking.domain`, without the property tests | 190 | 188 (99 %) | 0 |
| `AvailabilityController` | `AvailabilityApiIT`, `AvailabilityFailureIT` | 12 | 12 (100 %) | 0 |

The first runs killed 167 of 182 (92 %) and 6 of 12 (50 %). Their survivors led to these tests and one defect:

| Survivor | Outcome |
|---|---|
| seven changes to the distance formula | `NearestHubsTest` now compares three cities with a different formula (angle between position vectors) |
| second page of candidate starts never read | `NextFreeStartTest.candidatesBeyondTheFirstPageAreReadWhenTheQuotaSkipsThem` |
| alternatives returned as null | the in-memory world requires alternatives exactly when there is a reason |
| the past-start check | **defect**: a wrong duration hid a past start, against FR-002. Fixed (`98ae603` red, `46191f9` green) |
| the hub's organization not checked by the search | the fake `Hubs.find` now returns foreign hubs, so the search must refuse them |
| vehicles of other hubs kept as candidates | `SearchDecisionTest.theTelemetryOfVehiclesAtOtherHubsIsNotRead` |
| outcome counters of the controller | `AvailabilityApiIT.everySearchIsCountedOnceUnderItsOutcome`, and the error count in `AvailabilityFailureIT` |

Two mutants remain. Both change nothing that a caller can see:

| Survivor | Why |
|---|---|
| `AvailabilityService`, alternatives without `REQUIRES_NEW` | since F1 was corrected no caller has a transaction open at that point (`SearchConnectionUseTest` checks it), so a new one starts either way |
| `SearchAvailability`, `duration < 1` as `duration <= 1` | with a malformed start and a duration of 1 the answer is the same list of errors, given a few lines later |

SQL is outside PIT. The [negative controls](negative-controls/README.md) M7 and M14 break it by hand.

```bash
B=pt.ua.workwheels.booking   # in app/backend of the composed tree
./mvnw -DskipITs -DtargetClasses="$B.application.SearchAvailability*,$B.application.AvailabilityService*,$B.domain.Availability*,$B.domain.BookingInterval,$B.domain.QuotaPolicy,$B.domain.VehicleSelector*,$B.domain.BookingRequestPolicy*" \
  -DtargetTests="$B.availability.*Test,$B.domain.*Test" \
  -DexcludedTestClasses="$B.availability.AvailabilityPropertiesTest,$B.domain.BookingJqwikPropertiesTest,$B.domain.BookingDomainPropertiesTest" \
  test-compile pitest:mutationCoverage
./mvnw -DskipITs -DtargetClasses="$B.adapter.web.AvailabilityController*" -DtargetTests="$B.availability.AvailabilityApiIT,$B.availability.AvailabilityFailureIT" \
  -DexcludedTestClasses=none.X -Dthreads=1 -DtimeoutConstant=60000 test-compile pitest:mutationCoverage
```
