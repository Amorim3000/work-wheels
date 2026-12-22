import { describe, expect, it } from "vitest";
import { recoveryErrorMessage, recoveryTripId } from "./recoveryClosure";
// REQ_WW-118 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

describe("recoveryTripId", () => {
  const id = "1b0a3985-4503-4110-a762-d54e05a3def1";

  it("uses the trip the list links to a recovery ticket", () => {
    expect(recoveryTripId("RECOVERY", id)).toBe(id);
  });

  it("has no trip for other kinds or for a recovery ticket opened by hand", () => {
    expect(recoveryTripId("REPAIR", id)).toBeNull();
    expect(recoveryTripId("RECOVERY", null)).toBeNull();
    expect(recoveryTripId("RECOVERY", undefined)).toBeNull();
  });
});

describe("recoveryErrorMessage", () => {
  it("explains a trip that is no longer overdue and falls back for anything else", () => {
    expect(recoveryErrorMessage("TRIP_NOT_OVERDUE")).toMatch(/no longer overdue/);
    expect(recoveryErrorMessage(undefined)).toMatch(/could not be closed/);
  });
});
