import { useCallback, useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { ticketErrorMessage } from "./ticketFormat";

/** WW-33: the route of a relocation ticket, with the vehicle's location as fleet knows it (not telemetry). */
export interface Relocation {
  ticketId: string;
  vehicleIdentifier: string | null;
  originHubName: string | null;
  destinationHubName: string | null;
  currentHubName: string | null;
  ticketStatus: string;
}

export const routeText = (r: Relocation) =>
  `${r.originHubName ?? "Unknown hub"} → ${r.destinationHubName ?? "Unknown hub"}`;

/** Where the vehicle is: a hub, or on its way while the relocation is in progress. */
export function relocationLocation(r: Relocation): string {
  if (r.ticketStatus === "IN_PROGRESS" && !r.currentHubName)
    return `In transit to ${r.destinationHubName ?? "the destination hub"}`;
  return r.currentHubName ? `At ${r.currentHubName}` : "Not at a hub";
}

/** The routes of the relocation tickets in a list, read again with every new list; null when one cannot be read. */
export function useRelocations(tickets: { id: string; kind: string }[] | null): Record<string, Relocation | null> {
  const [routes, setRoutes] = useState<Record<string, Relocation | null>>({});
  useEffect(() => {
    let current = true;
    const ids = (tickets ?? []).filter((t) => t.kind === "RELOCATION").map((t) => t.id);
    Promise.all(
      ids.map((id) =>
        api<Relocation>(`/api/v1/relocations/${id}`)
          .then((r) => [id, r] as const)
          .catch(() => [id, null] as const),
      ),
    ).then((entries) => {
      if (current) setRoutes(Object.fromEntries(entries));
    });
    return () => {
      current = false;
    };
  }, [tickets]);
  return routes;
}

interface Vehicle {
  id: string;
  identifier: string;
  state: string;
  organizationId: string | null;
  currentHubId: string | null;
}
interface Hub {
  id: string;
  organizationId: string;
  name: string;
  effectiveCapacity: number;
  currentCount: number;
}

/**
 * WW-33: the fleet manager asks for a vehicle to be moved between two hubs of its organization. Only available vehicles
 * parked at a hub are offered; the server checks everything again. Assignment is done in the ticket list.
 */
export function RelocationForm({ onChanged }: { onChanged: () => void }) {
  const [data, setData] = useState<{ vehicles: Vehicle[]; hubs: Hub[] } | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [vehicleId, setVehicleId] = useState("");
  const [destinationId, setDestinationId] = useState("");
  const [priority, setPriority] = useState("P2");
  const [description, setDescription] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState<{ text: string; failed: boolean } | null>(null);

  const load = useCallback(() => {
    Promise.all([api<Vehicle[]>("/api/v1/vehicles"), api<Hub[]>("/api/v1/hubs")])
      .then(([vehicles, hubs]) => {
        setData({ vehicles, hubs });
        setLoadError(false);
      })
      .catch(() => setLoadError(true));
  }, []);
  useEffect(load, [load]);

  const movable = (data?.vehicles ?? []).filter((v) => v.state === "AVAILABLE" && v.organizationId && v.currentHubId);
  const vehicle = movable.find((v) => v.id === vehicleId);
  const origin = data?.hubs.find((h) => h.id === vehicle?.currentHubId);
  const destinations = (data?.hubs ?? []).filter(
    (h) => h.organizationId === vehicle?.organizationId && h.id !== vehicle?.currentHubId,
  );
  const destination = destinations.find((h) => h.id === destinationId);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (submitting) return;
    if (!vehicle || !origin || !destination || !description.trim()) {
      setMessage({ text: "Choose a vehicle and a destination, and describe the move.", failed: true });
      return;
    }
    setSubmitting(true);
    setMessage(null);
    try {
      const created = await api<Relocation>("/api/v1/relocations", {
        method: "POST",
        body: { vehicleId, originHubId: origin.id, destinationHubId: destination.id, priority, description },
      });
      // A 200 repeats an existing relocation; either way the list below holds it.
      setMessage({
        text:
          created.ticketStatus === "OPEN"
            ? `Relocation of ${vehicle.identifier} (${routeText(created)}) is open. Assign a technician in the list below.`
            : `${vehicle.identifier} already has this relocation open.`,
        failed: false,
      });
      setDescription("");
      onChanged();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      setMessage({ text: ticketErrorMessage(code), failed: true });
    } finally {
      setSubmitting(false);
      // Vehicles and places may have changed meanwhile.
      load();
    }
  }

  return (
    <form onSubmit={submit} aria-label="Relocate a vehicle" noValidate>
      <h2>Relocate a vehicle</h2>
      {loadError && (
        <p role="alert" className="error">
          The vehicles and hubs could not be loaded. Reload the page to try again.
        </p>
      )}
      {data && movable.length === 0 && <p className="muted">No available vehicle is parked at a hub.</p>}
      <div className="form-grid">
        <label>
          Vehicle to move
          <select
            value={vehicleId}
            onChange={(e) => {
              setVehicleId(e.target.value);
              setDestinationId("");
              setMessage(null);
            }}
          >
            <option value="">Select a vehicle</option>
            {movable.map((v) => (
              <option key={v.id} value={v.id}>
                {v.identifier}
              </option>
            ))}
          </select>
        </label>
        <label>
          From
          <input value={origin?.name ?? ""} readOnly placeholder="The vehicle's current hub" />
        </label>
        <label>
          To
          <select value={destinationId} onChange={(e) => setDestinationId(e.target.value)} disabled={!vehicle}>
            <option value="">Select a destination</option>
            {destinations.map((h) => (
              <option key={h.id} value={h.id}>
                {h.name} ({h.currentCount} of {h.effectiveCapacity} places used)
              </option>
            ))}
          </select>
        </label>
        <label>
          Relocation priority
          <select value={priority} onChange={(e) => setPriority(e.target.value)}>
            <option value="P1">P1: most urgent</option>
            <option value="P2">P2</option>
            <option value="P3">P3: least urgent</option>
          </select>
        </label>
      </div>
      {destination && destination.currentCount >= destination.effectiveCapacity && (
        <p className="muted hint">This hub is full now. The relocation can be completed only when a place is free.</p>
      )}
      <label>
        Reason for the move
        <textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={2} maxLength={2000} />
      </label>
      {message && (
        <p role={message.failed ? "alert" : "status"} className={message.failed ? "error" : "ok"}>
          {message.text}
        </p>
      )}
      <button disabled={submitting}>Create relocation</button>
    </form>
  );
}
