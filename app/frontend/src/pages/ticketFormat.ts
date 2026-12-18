/** Formatting and wording for the maintenance ticket list (WW-116). The server computes time left; the screen only formats it. */

const minutesOf = (seconds: number) => Math.floor(Math.abs(seconds) / 60);

function hoursAndMinutes(totalMinutes: number): string {
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  return hours > 0 ? `${hours} h ${minutes} min` : `${minutes} min`;
}

/** "3 h 59 min", "12 min", "less than 1 min"; an overdue ticket reads "Overdue by 5 min", never a negative time. */
export function formatTimeLeft(seconds: number): string {
  const minutes = minutesOf(seconds);
  if (seconds < 0) return minutes === 0 ? "Overdue by less than 1 min" : `Overdue by ${hoursAndMinutes(minutes)}`;
  return minutes === 0 ? "less than 1 min" : hoursAndMinutes(minutes);
}

const GENERIC = "The request could not be completed. Try again.";

const MESSAGES: Record<string, string> = {
  VALIDATION_FAILED: "Some of the entered data is not valid. Check the form and try again.",
  VEHICLE_NOT_FOUND: "That vehicle no longer exists. Reload the page.",
  VEHICLE_RETIRED: "A retired vehicle cannot have a maintenance ticket.",
  NOT_A_TECHNICIAN: "The selected person is not a technician.",
  TICKET_VERSION_CONFLICT: "Someone else changed this ticket. Reload the list and try again.",
  TICKET_NOT_ASSIGNABLE: "A ticket that is in progress or resolved cannot be assigned.",
  TICKET_NOT_FOUND: "That ticket was not found. It may no longer be open.",
  VEHICLE_BUSY:
    "The ticket was saved, but the vehicle was being changed by someone else and could not be taken out of service. Repeat the request to block it.",
  TICKET_CONFLICT: "The ticket changed while it was being opened. Try again.",
  TICKET_TRANSITION_INVALID:
    "This ticket cannot make that change from its current status. The ticket has been reloaded.",
  // WW-33 relocations: nothing changed when one of these is answered.
  VEHICLE_IN_TRIP: "The vehicle is in a trip.",
  VEHICLE_NOT_RELOCATABLE: "Only an available vehicle can be relocated.",
  VEHICLE_HAS_BOOKINGS: "The vehicle has a booking that has not ended, so it cannot leave yet.",
  ORIGIN_MISMATCH: "The vehicle is no longer at the origin hub.",
  HUB_NOT_IN_VEHICLE_ORGANIZATION: "Both hubs must belong to the vehicle's organization.",
  HUB_FULL: "The destination hub is full. The relocation stays in progress: complete it when a place is free.",
  HUB_NOT_FOUND: "That hub no longer exists. Reload the page.",
  RELOCATION_ALREADY_OPEN: "This vehicle already has a relocation open with another route.",
};

/**
 * WW-35 (review L3): the technician's screen has no list to reload (the ticket reloads in place), and a VEHICLE_BUSY
 * during a status change rolls the whole change back, so nothing was saved.
 */
const TECHNICIAN_MESSAGES: Record<string, string> = {
  TICKET_VERSION_CONFLICT: "Someone else changed this ticket. It has been reloaded: check it and try again.",
  VEHICLE_BUSY: "Nothing was saved: the vehicle was being changed by someone else. Try again.",
};

/** Plain-language text for a stable API error code; the raw code is never shown to the user. */
export function ticketErrorMessage(code: string | undefined, audience: "operator" | "technician" = "operator"): string {
  if (!code) return GENERIC;
  return (audience === "technician" && TECHNICIAN_MESSAGES[code]) || MESSAGES[code] || GENERIC;
}

export const STATUS_LABEL: Record<string, string> = {
  OPEN: "Open",
  ASSIGNED: "Assigned",
  IN_PROGRESS: "In progress",
  RESOLVED: "Resolved",
};

export const KIND_LABEL: Record<string, string> = { REPAIR: "Repair", RELOCATION: "Relocation", RECOVERY: "Recovery" };

/** The kinds the "Open a ticket" form offers: a relocation needs a route and has its own form (WW-33). */
export const OPENABLE_KINDS = ["REPAIR", "RECOVERY"];

const CATEGORY_LABEL: Record<string, string> = {
  COSMETIC_BODY: "Cosmetic: paint or body",
  COSMETIC_SADDLE: "Cosmetic: saddle, grip or accessories",
};

/** Wording for a fault category key sent by the backend (GET /api/v1/tickets/categories); an unlisted key is humanised, so a new catalogue entry still appears. */
export function categoryLabel(key: string): string {
  if (CATEGORY_LABEL[key]) return CATEGORY_LABEL[key];
  const words = key.toLowerCase().replace(/_/g, " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** The picker shows the display name from Authentik; the department follows it, and the subject is the fallback when the name is unknown. */
export function technicianLabel(t: { subject: string; name: string | null; department: string | null }): string {
  if (t.name) return t.department ? `${t.name} (${t.department})` : t.name;
  return t.department ? `${t.department}: ${t.subject}` : t.subject;
}

/** The assignee as the list shows it: the technician's name when known, else the subject. */
export function assigneeLabel(
  subject: string,
  technicians: { subject: string; name: string | null; department: string | null }[],
): string {
  const match = technicians.find((t) => t.subject === subject);
  return match ? technicianLabel(match) : subject;
}

/** The server says what the request did (outcome); the screen does not guess it from the list it happens to have loaded. */
export function openOutcomeMessage(outcome: string | undefined): string {
  if (outcome === "EXISTING")
    return "This vehicle already has an open ticket for that fault category; the existing ticket is shown.";
  if (outcome === "ESCALATED")
    return "This vehicle already had an open ticket for that fault category; it was raised to the stricter priority or blocking setting you chose.";
  return "Ticket opened.";
}

/** The deadline as a date and a time in the user's own time zone; an unreadable value is "n/a", never "Invalid Date". */
export function formatDeadline(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "n/a";
  return date.toLocaleString("en-GB", { dateStyle: "medium", timeStyle: "short" });
}

/** A retired vehicle cannot have a ticket (the API answers VEHICLE_RETIRED), so it is not offered. */
export function selectableVehicles<T extends { state: string }>(vehicles: T[]): T[] {
  return vehicles.filter((v) => v.state !== "RETIRED");
}

/** Names a ticket row for assistive technology: a vehicle can have several open tickets, told apart by category (or kind). */
export function rowName(vehicle: string, kind: string, category: string): string {
  return `${vehicle}, ${kind === "REPAIR" ? categoryLabel(category) : (KIND_LABEL[kind] ?? kind)}`;
}

/** Errors after which the list on screen is out of date (a changed, resolved or missing ticket) or the ticket was saved anyway. */
export function reloadsListAfter(code: string | undefined): boolean {
  return [
    "TICKET_VERSION_CONFLICT",
    "TICKET_NOT_ASSIGNABLE",
    "TICKET_NOT_FOUND",
    "VEHICLE_BUSY",
    "TICKET_TRANSITION_INVALID",
  ].includes(code ?? "");
}

/** Blocking starts checked for a category that blocks the vehicle (ADR 0013); an unlisted category blocks (fail-safe); the operator can still change it. */
export function blockingDefault(
  kind: string,
  category: string,
  categories: { category: string; blocking: boolean }[],
): boolean {
  if (kind !== "REPAIR" || !category) return false;
  const known = categories.find((c) => c.category === category);
  return known ? known.blocking : categories.length > 0;
}

/** "just now", "12 s ago", "12 min ago", "5 h 20 min ago", "2 days ago": how old a telemetry reading is. */
export function formatAge(seconds: number): string {
  if (seconds < 1) return "just now";
  if (seconds < 60) return `${Math.floor(seconds)} s ago`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return minutes % 60 === 0 ? `${hours} h ago` : `${hours} h ${minutes % 60} min ago`;
  const days = Math.floor(hours / 24);
  return `${days} ${days === 1 ? "day" : "days"} ago`;
}

export interface BatteryInfo {
  percent: number;
  observedAt: string;
  ageSeconds: number;
  stale: boolean;
}

/** BR5 (PO, PR #105): a stale battery is unknown for decisions; the last reading stays visible with its age for diagnosis. */
export function batteryReading(battery: BatteryInfo | null): { text: string; stale: boolean } {
  if (!battery) return { text: "Battery unknown", stale: false };
  const age = formatAge(battery.ageSeconds);
  return battery.stale
    ? { text: `Battery unknown (last reading ${battery.percent}%, ${age})`, stale: true }
    : { text: `${battery.percent}% (${age})`, stale: false };
}

/** Where the vehicle is: the hub of a fresh reading; a stale one is unknown, with where it was last seen and when (BR5); no reading is unknown. */
export function locationLabel(hub: string | null, stale: boolean, ageSeconds: number | null): string {
  if (!hub) return "Unknown location";
  return stale && ageSeconds !== null ? `Unknown location (last seen at ${hub}, ${formatAge(ageSeconds)})` : hub;
}

/** Groups a list that the server already ordered by urgency: groups appear in the order of their first (most urgent) ticket. */
export function groupByHub<T extends { hub: string | null; locationStale?: boolean }>(
  tickets: T[],
): { hub: string | null; tickets: T[] }[] {
  const groups = new Map<string | null, T[]>();
  for (const ticket of tickets) {
    // A hub that is only a stale reading is not where the vehicle is: it joins the unknown location.
    const key = ticket.hub && !ticket.locationStale ? ticket.hub : null;
    const group = groups.get(key);
    if (group) group.push(ticket);
    else groups.set(key, [ticket]);
  }
  return [...groups.entries()].map(([hub, list]) => ({ hub, tickets: list }));
}

/** WW-35: the one change a technician can make next (ASSIGNED, then IN_PROGRESS, then RESOLVED); none for any other status. */
export function nextAction(
  status: string,
  kind?: string,
): { status: "IN_PROGRESS" | "RESOLVED"; label: string } | null {
  const relocation = kind === "RELOCATION";
  if (status === "ASSIGNED") return { status: "IN_PROGRESS", label: relocation ? "Start relocation" : "Start work" };
  if (status === "IN_PROGRESS") return { status: "RESOLVED", label: relocation ? "Complete relocation" : "Resolve" };
  return null;
}

/** WW-35 (BR18): what resolving did to the vehicle, in words; the server decides, the screen only reports it. */
export function releaseMessage(release: string | null | undefined, vehicleActive: boolean | null | undefined): string {
  switch (release) {
    case "RELEASED":
      return vehicleActive === false
        ? "Ticket resolved. The vehicle is available again but inactive, so it is not offered."
        : "Ticket resolved. The vehicle is available again.";
    case "KEPT_BY_TICKET":
      return "Ticket resolved. The vehicle stays in maintenance: another blocking ticket is still open.";
    case "KEPT_BY_FAULT":
      return "Ticket resolved. The vehicle stays in maintenance: it still reports a blocking fault.";
    case "KEPT_AWAITING_READING":
      return "Ticket resolved. The vehicle stays in maintenance until it sends a fresh reading without faults; the fleet manager then releases it.";
    case "NOT_IN_MAINTENANCE":
      return "Ticket resolved. The vehicle was not in maintenance, so its state is unchanged.";
    case "RELEASE_UNCERTAIN":
      return "Ticket resolved. The vehicle's state could not be confirmed: check it before it is used, or tell the operator.";
    default:
      return "Ticket resolved.";
  }
}

export interface HistoryEntry {
  version: number;
  type: string;
  fromStatus: string | null;
  toStatus: string;
  occurredAt: string;
  actor: string;
  actorName: string | null;
  assignee: string | null;
  assigneeName: string | null;
  priority: string | null;
  blocking: boolean | null;
}

/** One line of the ticket history (AC5): what changed and who did it; the name when known, else the subject. */
export function historyLine(e: HistoryEntry): string {
  const by = e.actorName ?? e.actor;
  switch (e.type) {
    case "OPENED":
      return `Opened by ${by}`;
    case "ASSIGNED":
      return `Assigned to ${e.assigneeName ?? e.assignee ?? "a technician"} by ${by}`;
    case "ESCALATED":
      return `Raised to ${e.priority ?? "a stricter priority"}${e.blocking ? ", blocking" : ""} by ${by}`;
    case "IN_PROGRESS":
      return `Work started by ${by}`;
    case "RESOLVED":
      return `Resolved by ${by}`;
    default:
      return `${STATUS_LABEL[e.toStatus] ?? e.toStatus} by ${by}`;
  }
}
