import { describe, expect, it } from "vitest";
import { reportConfirmation, reportErrorMessage } from "./FaultReport";
// REQ_WW-32 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

const base = { ticketId: "t-1", vehicleIdentifier: "bike-007", faultCategory: "BRAKES" };

describe("WW-32 fault report messages", () => {
  it("AC1: a new report shows the ticket reference and the vehicle identifier", () => {
    const text = reportConfirmation({ ...base, blocking: false, outcome: "CREATED" });
    expect(text).toContain("t-1");
    expect(text).toContain("bike-007");
  });

  it("AC2: a blocking report says the vehicle is taken out of service", () => {
    expect(reportConfirmation({ ...base, blocking: true, outcome: "CREATED" })).toMatch(/out of service/);
    expect(reportConfirmation({ ...base, blocking: false, outcome: "CREATED" })).not.toMatch(/out of service/);
  });

  it("AC5: a repeat says the fault is already known and still shows the same reference", () => {
    for (const outcome of ["EXISTING", "ESCALATED"] as const) {
      const text = reportConfirmation({ ...base, blocking: true, outcome });
      expect(text).toMatch(/already reported/);
      expect(text).toContain("t-1");
    }
  });

  it("AC6: another organization's vehicle reads like an unknown one", () => {
    expect(reportErrorMessage("VEHICLE_NOT_FOUND")).toMatch(/No vehicle of your organization/);
    expect(reportErrorMessage(undefined)).toMatch(/could not be reported/);
  });
});
