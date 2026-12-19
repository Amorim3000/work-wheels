import { describe, expect, it } from "vitest";
import { recoveryErrorMessage, recoveryTripId } from "./recoveryClosure";

describe("recoveryTripId", () => {
  const id = "1b0a3985-4503-4110-a762-d54e05a3def1";

  it("reads the trip of a ticket the overdue job opened", () => {
    expect(recoveryTripId("RECOVERY", `Overdue trip ${id}: recover the vehicle from the user.`)).toBe(id);
  });

  it("has no trip for other kinds or for a recovery ticket opened by hand", () => {
    expect(recoveryTripId("REPAIR", `Overdue trip ${id}: recover the vehicle from the user.`)).toBeNull();
    expect(recoveryTripId("RECOVERY", "Bike left at the station, collect it")).toBeNull();
    expect(recoveryTripId("RECOVERY", `See overdue trip ${id}: later`)).toBeNull();
  });
});

describe("recoveryErrorMessage", () => {
  it("explains a trip that is no longer overdue and falls back for anything else", () => {
    expect(recoveryErrorMessage("TRIP_NOT_OVERDUE")).toMatch(/no longer overdue/);
    expect(recoveryErrorMessage(undefined)).toMatch(/could not be closed/);
  });
});
