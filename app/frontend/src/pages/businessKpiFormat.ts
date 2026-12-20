// WW-90: texts of the business KPI tiles. An unavailable KPI never shows a number (AC5).

export type KpiReason = "NO_ACTIVE_TIME" | "NO_RESOLVED_REPAIR" | "SOURCE_UNAVAILABLE" | "TRIPS_NOT_RECORDED";

export interface Kpi {
  available: boolean;
  value: number | null;
  unit: string;
  numerator: number | null;
  denominator: number | null;
  inputUnit: string | null;
  reason: KpiReason | null;
  tripsRecordedSince: string | null;
}

export interface AvailabilityKpi extends Omit<Kpi, "tripsRecordedSince"> {
  rule: "LITERAL" | "SERVICEABLE";
  target: number | null;
  targetReason: string | null;
  targetMet: boolean | null;
}

export interface BusinessKpis {
  asOf: string;
  utilization: Kpi;
  availability: AvailabilityKpi;
  usesPerVehicleDay: Kpi;
  meanTimeToRepair: Kpi;
}

const day = (instant: string) =>
  new Date(instant).toLocaleDateString("en-GB", {
    timeZone: "Europe/Lisbon",
    day: "numeric",
    month: "short",
    year: "numeric",
  });

/** A fraction as a percentage with one decimal: 0.0694 → "6.9 %". */
export const percent = (fraction: number) => `${(Math.round(fraction * 1000) / 10).toFixed(1)} %`;

export function reasonText(kpi: { reason: KpiReason | null; tripsRecordedSince?: string | null }): string {
  switch (kpi.reason) {
    case "NO_ACTIVE_TIME":
      return "Unavailable: no vehicle was active in this period.";
    case "NO_RESOLVED_REPAIR":
      return "Unavailable: no fault repair was resolved in this period.";
    case "TRIPS_NOT_RECORDED":
      return kpi.tripsRecordedSince
        ? `Unavailable: trips were not recorded before ${day(kpi.tripsRecordedSince)}.`
        : "Unavailable: the start of trip recording is not known yet.";
    default:
      return "Unavailable — try again later.";
  }
}

export function valueText(
  name: "utilization" | "availability" | "uses" | "repair",
  kpi: Kpi | AvailabilityKpi,
): string {
  if (!kpi.available || kpi.value === null) return reasonText(kpi);
  switch (name) {
    case "utilization":
    case "availability":
      return percent(kpi.value);
    case "uses":
      return `${kpi.value.toFixed(2)} uses per vehicle per day`;
    case "repair":
      return `${kpi.value.toFixed(1)} h`;
  }
}

/** The inputs, so a reader can check the formula (FR-002). */
export function inputsText(
  name: "utilization" | "availability" | "uses" | "repair",
  kpi: Kpi | AvailabilityKpi,
): string | null {
  if (!kpi.available || kpi.numerator === null || kpi.denominator === null) return null;
  switch (name) {
    case "utilization":
      return `${kpi.numerator} h in use of ${kpi.denominator} h active`;
    case "availability":
      return `${kpi.numerator} h in service (not in maintenance) of ${kpi.denominator} h active`;
    case "uses":
      return `${kpi.numerator} trips over ${kpi.denominator} active vehicle-days`;
    case "repair":
      return `average of ${kpi.denominator} resolved fault ${kpi.denominator === 1 ? "repair" : "repairs"}`;
  }
}

export function targetText(a: AvailabilityKpi): string {
  if (a.target === null) return "Target unavailable: no contract target is configured.";
  const met = a.targetMet === null ? "" : a.targetMet ? " — met" : " — not met";
  return `Contract target ${percent(a.target)}${met}`;
}
