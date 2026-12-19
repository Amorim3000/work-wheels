/** Wording for the operator dashboard (WW-26). The server counts; the screen only formats. */

const STATE_LABEL: Record<string, string> = {
  AVAILABLE: "Available",
  RESERVED: "Reserved",
  IN_USE: "In use",
  MAINTENANCE: "Maintenance",
  RETIRED: "Retired",
};

const TYPE_LABEL: Record<string, string> = { ELECTRIC_BIKE: "Electric bike", CARGO_BIKE: "Cargo bike" };

const humanise = (key: string) => {
  const words = key.toLowerCase().replace(/_/g, " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
};

/** A state the screen does not know yet is still shown, humanised. */
export const stateLabel = (state: string) => STATE_LABEL[state] ?? humanise(state);
export const typeLabel = (type: string) => TYPE_LABEL[type] ?? humanise(type);

/** A count that could not be read says so; it is never shown as 0 (N6, UC10). */
export function countText(count: number | null | undefined): string {
  return count === null || count === undefined ? "Unavailable" : String(count);
}

/** W26-D6: with a client selected, unallocated vehicles are excluded, which is not the same as none. */
export function unallocatedText(count: number | null): string {
  return count === null ? "Excluded by the client filter" : String(count);
}

export interface DashboardFilter {
  clientId: string;
  type: string;
}

export function dashboardPath(filter: DashboardFilter): string {
  const query = new URLSearchParams();
  if (filter.clientId) query.set("clientId", filter.clientId);
  if (filter.type) query.set("type", filter.type);
  const text = query.toString();
  return `/api/v1/dashboard/fleet${text ? `?${text}` : ""}`;
}

/**
 * W26-D3 in words, from the answer: the configured threshold (0 means "no available vehicle") and whether a type filter
 * applies, because under a type filter a client may still have available vehicles of other types.
 */
export function shortageSummary(shortages: number, threshold: number, typeFiltered: boolean): string {
  const suffix = typeFiltered ? " of this type" : "";
  const vehicles = (n: number) => (n === 1 ? "vehicle" : "vehicles");
  if (shortages === 0)
    return threshold === 0
      ? `Every client has at least one available vehicle${suffix}.`
      : `Every client has more than ${threshold} available ${vehicles(threshold)}${suffix}.`;
  const subject = shortages === 1 ? "1 client has" : `${shortages} clients have`;
  return threshold === 0
    ? `${subject} no available vehicle${suffix}.`
    : `${subject} at most ${threshold} available ${vehicles(threshold)}${suffix}.`;
}

const MESSAGES: Record<string, string> = {
  CLIENT_NOT_FOUND: "That client no longer exists. Choose another client.",
  VALIDATION_FAILED: "The filter is not valid. Reset the filters and try again.",
};

/** Plain-language text for a stable API error code; the raw code is never shown. */
export function dashboardErrorMessage(code: string | undefined): string {
  return (code && MESSAGES[code]) || "The fleet counts are unavailable right now. Try again later.";
}

/** The time of the read, in the user's own time zone; an unreadable value is "n/a". */
export function formatReadTime(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "n/a";
  return date.toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

/** WW-248 AC1: with a type filter only that type is listed under "By type"; without one every type is, zeros included. */
export function typesShown<T extends { type: string }>(byType: T[], typeFilter: string): T[] {
  return typeFilter ? byType.filter((t) => t.type === typeFilter) : byType;
}
