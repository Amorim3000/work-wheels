// WW-28 AC6: how the operator's vehicle alerts read. In-app only (Spec §2.1).

export interface VehicleAlert {
  id: string | null;
  vehicleId: string;
  vehicleIdentifier: string;
  kind: "OFFLINE" | "BATTERY_DROP" | "MOVEMENT_WITHOUT_TRIP" | string;
  at: string;
  detail: string;
  dismissible: boolean;
}

export interface VehicleAlerts {
  asOf: string;
  window: string;
  alerts: VehicleAlert[];
}

const KINDS: Record<string, string> = {
  OFFLINE: "Offline",
  BATTERY_DROP: "Battery drop",
  MOVEMENT_WITHOUT_TRIP: "Moved without a trip",
};

export function kindLabel(kind: string): string {
  return KINDS[kind] ?? kind;
}

/** "No alerts", "1 alert", "3 alerts": the count in the heading badge. */
export function alertCountText(count: number): string {
  if (count === 0) return "No alerts";
  return count === 1 ? "1 alert" : `${count} alerts`;
}

/** The reading time, in Portugal's time zone, with the date when it is not today's. */
export function alertTime(iso: string, now: Date = new Date()): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "n/a";
  const zone = "Europe/Lisbon";
  const day = (d: Date) => d.toLocaleDateString("en-GB", { timeZone: zone });
  const time = date.toLocaleTimeString("en-GB", { timeZone: zone, hour: "2-digit", minute: "2-digit" });
  return day(date) === day(now)
    ? time
    : `${date.toLocaleDateString("en-GB", { timeZone: zone, day: "numeric", month: "short" })} ${time}`;
}
