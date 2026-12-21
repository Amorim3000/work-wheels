/** Wording for "My mobility" (WW-89). The server decides the charges; the screen only formats them. */

export interface ChargeLine {
  kind:
    | "OVERTIME_PAID"
    | "OVERTIME_PROCESSING"
    | "OVERTIME_FAILED"
    | "DEPOSIT_KEPT"
    | "DEPOSIT_CAPTURE_IN_PROGRESS"
    | string;
  amountCents: number;
  currency: string;
  departmentName: string | null;
}

/** Sandbox amounts in EUR with two decimals (ADR 0012), e.g. "€4.00". */
export function money(cents: number, currency: string): string {
  return new Intl.NumberFormat("en-IE", { style: "currency", currency }).format(cents / 100);
}

const billedTo = (department: string | null) => (department ? `billed to ${department}` : "billed to your department");

/** One line per charge; no line at all reads "No charge". Holds and releases never reach the screen. */
export function chargeTexts(lines: ChargeLine[]): string[] {
  if (lines.length === 0) return ["No charge"];
  return lines.map((line) => {
    const amount = money(line.amountCents, line.currency);
    switch (line.kind) {
      // PO, W89-F-05 (20 Dec): the amount due, with its payment state.
      case "OVERTIME_PAID":
        return `Overtime ${amount}, paid, ${billedTo(line.departmentName)}`;
      case "OVERTIME_PROCESSING":
        return `Overtime ${amount}, payment in progress, ${billedTo(line.departmentName)}`;
      case "OVERTIME_FAILED":
        return `Overtime ${amount}, payment failed, ${billedTo(line.departmentName)}`;
      case "DEPOSIT_KEPT":
        return `Deposit kept, ${amount}, ${billedTo(line.departmentName)}`;
      default:
        // Never shown as kept until the provider confirmed it (SC-005).
        return "Deposit capture in progress";
    }
  });
}

/** Elapsed time of the active trip, in whole minutes, e.g. "1 h 05 min" or "7 min". */
export function elapsed(fromIso: string, nowMs: number): string {
  const minutes = Math.max(0, Math.floor((nowMs - new Date(fromIso).getTime()) / 60_000));
  if (minutes < 60) return `${minutes} min`;
  return `${Math.floor(minutes / 60)} h ${String(minutes % 60).padStart(2, "0")} min`;
}

export function warningText(code: string): string {
  switch (code) {
    case "END_APPROACHING":
      return "Your trip ends in 5 minutes or less.";
    case "RETURN_BY":
      return "Your booked time is over: return the vehicle by the time shown.";
    case "OVERTIME_RUNNING":
      return "Overtime is running.";
    default:
      return "Check your trip.";
  }
}

const TYPE_LABEL: Record<string, string> = {
  ELECTRIC_BIKE: "Electric bike",
  CARGO_BIKE: "Cargo bike",
  ELECTRIC_SCOOTER: "Electric scooter",
};
export const vehicleTypeLabel = (type: string) => TYPE_LABEL[type] ?? type.toLowerCase().replace(/_/g, " ");
