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
};

/** Plain-language text for a stable API error code; the raw code is never shown to the user. */
export function ticketErrorMessage(code: string | undefined): string {
  return (code && MESSAGES[code]) || GENERIC;
}

export const STATUS_LABEL: Record<string, string> = {
  OPEN: "Open",
  ASSIGNED: "Assigned",
  IN_PROGRESS: "In progress",
  RESOLVED: "Resolved",
};

export const KIND_LABEL: Record<string, string> = { REPAIR: "Repair", RELOCATION: "Relocation", RECOVERY: "Recovery" };

/**
 * Fault categories of the approved telemetry catalogue (doc/content/architecture/telemetry-contract.md), as option keys for a
 * repair ticket. The backend validates them against the catalogue itself; this list only feeds the select.
 */
export const REPAIR_CATEGORIES: { key: string; label: string }[] = [
  { key: "BRAKES", label: "Brakes" },
  { key: "BATTERY", label: "Battery" },
  { key: "MOTOR", label: "Motor" },
  { key: "SAFETY", label: "Safety" },
  { key: "COSMETIC_BODY", label: "Cosmetic: paint or body" },
  { key: "COSMETIC_SADDLE", label: "Cosmetic: saddle, grip or accessories" },
  { key: "UNKNOWN", label: "Unknown" },
];
