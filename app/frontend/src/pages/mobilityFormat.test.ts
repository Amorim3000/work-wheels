import { describe, expect, it } from "vitest";
import { chargeTexts, elapsed, money, warningText } from "./mobilityFormat";
// REQ_WW-89 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

describe("My mobility wording (WW-89)", () => {
  it("formats sandbox amounts in euros with two decimals", () => {
    expect(money(400, "EUR")).toBe("€4.00");
    expect(money(1000, "EUR")).toBe("€10.00");
  });

  it("reads No charge only without any charge line", () => {
    expect(chargeTexts([])).toEqual(["No charge"]);
  });

  it("names the department billed and shows a kept deposit next to overtime", () => {
    expect(
      chargeTexts([
        { kind: "OVERTIME_PAID", amountCents: 400, currency: "EUR", departmentName: "Logistics" },
        { kind: "DEPOSIT_KEPT", amountCents: 1000, currency: "EUR", departmentName: "Logistics" },
      ]),
    ).toEqual(["Overtime €4.00, paid, billed to Logistics", "Deposit kept, €10.00, billed to Logistics"]);
  });

  it("tells a paid, an in-progress and a failed overtime payment apart (PO, W89-F-05)", () => {
    const line = (kind: string) => ({ kind, amountCents: 400, currency: "EUR", departmentName: "Logistics" });
    expect(chargeTexts([line("OVERTIME_PROCESSING")])).toEqual([
      "Overtime €4.00, payment in progress, billed to Logistics",
    ]);
    const failed = chargeTexts([line("OVERTIME_FAILED")]);
    expect(failed).toEqual(["Overtime €4.00, payment failed, billed to Logistics"]);
    expect(failed.join(" ")).not.toMatch(/paid,|in progress/);
  });

  it("never calls an unconfirmed capture kept, and never shows its amount", () => {
    const texts = chargeTexts([
      { kind: "DEPOSIT_CAPTURE_IN_PROGRESS", amountCents: 1000, currency: "EUR", departmentName: "Logistics" },
    ]);
    expect(texts).toEqual(["Deposit capture in progress"]);
    expect(texts.join(" ")).not.toMatch(/kept|10\.00/);
  });

  it("falls back to 'your department' when the name cannot be read", () => {
    expect(chargeTexts([{ kind: "OVERTIME_PAID", amountCents: 200, currency: "EUR", departmentName: null }])).toEqual([
      "Overtime €2.00, paid, billed to your department",
    ]);
  });

  it("shows elapsed time in whole minutes, never negative", () => {
    const start = "2026-12-19T10:00:00Z";
    expect(elapsed(start, Date.parse("2026-12-19T10:07:59Z"))).toBe("7 min");
    expect(elapsed(start, Date.parse("2026-12-19T11:05:00Z"))).toBe("1 h 05 min");
    expect(elapsed(start, Date.parse("2026-12-19T09:59:00Z"))).toBe("0 min");
  });

  it("words every server warning as text", () => {
    expect(warningText("OVERTIME_RUNNING")).toBe("Overtime is running.");
    expect(warningText("SOMETHING_NEW")).toBe("Check your trip.");
  });
});
