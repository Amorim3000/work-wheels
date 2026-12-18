// WW-24: the periods of the historical section. Dates are Europe/Lisbon calendar days and `to` is exclusive, as the API
// takes them (contracts/department-usage-api.md); the backend has the only period logic.

export type Preset = "LAST_7_DAYS" | "LAST_30_DAYS" | "THIS_MONTH" | "LAST_MONTH" | "CUSTOM";

export const PRESETS: [Preset, string][] = [
  ["LAST_7_DAYS", "Last 7 days"],
  ["LAST_30_DAYS", "Last 30 days"],
  ["THIS_MONTH", "This month"],
  ["LAST_MONTH", "Last month"],
  ["CUSTOM", "Custom"],
];

export interface Range {
  from: string;
  to: string;
}

const lisbon = new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Lisbon" });

const iso = (date: Date) => date.toISOString().slice(0, 10);

/** Calendar arithmetic on a date without a time: done at UTC midnight, so no daylight saving step can move it. */
export function addDays(day: string, days: number): string {
  const date = new Date(`${day}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + days);
  return iso(date);
}

export function presetRange(preset: Exclude<Preset, "CUSTOM">, now: Date): Range {
  const today = lisbon.format(now);
  const tomorrow = addDays(today, 1);
  const thisMonth = `${today.slice(0, 7)}-01`;
  switch (preset) {
    case "LAST_7_DAYS":
      return { from: addDays(today, -6), to: tomorrow };
    case "LAST_30_DAYS":
      return { from: addDays(today, -29), to: tomorrow };
    case "THIS_MONTH":
      return { from: thisMonth, to: tomorrow };
    case "LAST_MONTH":
      return { from: `${addDays(thisMonth, -1).slice(0, 7)}-01`, to: thisMonth };
  }
}

const day = new Intl.DateTimeFormat("en-GB", { dateStyle: "medium", timeZone: "UTC" });

/** The period as stated on the page: both days included. */
export function periodText({ from, to }: Range): string {
  const text = (value: string) => day.format(new Date(`${value}T00:00:00Z`));
  return `${text(from)} – ${text(addDays(to, -1))} (Europe/Lisbon)`;
}

export const hours = (vehicleSeconds: number) => (vehicleSeconds / 3600).toFixed(1);
