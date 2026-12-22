import { useRef, useState } from "react";
import { vehicleTypeLabel } from "./mobilityFormat";
import { dayTime } from "./bookingTime";
import { api, ApiError } from "../api";

type Vehicle = { identifier: string; type: string; batteryPercent: number | null; batteryUnknown: boolean };
type Suggestion = { start: string; end: string; vehicleCount: number };
type AlternativeHub = { hubId: string; name: string; distanceMeters: number; vehicleCount: number };
type SearchResult = {
  hubId: string;
  type: string;
  start: string;
  end: string;
  vehicles: Vehicle[];
  reason: "QUOTA_EXCEEDED" | "NO_VEHICLE_AVAILABLE" | null;
  alternatives: { nextFreeStart: Suggestion | null; otherHubs: AlternativeHub[] } | null;
};
export type SearchRequest = { hubId: string; type: string; start: string; durationMinutes: number };

export function bookingStart(requestedStart: string, resolvedStart: string): string {
  return requestedStart === "now" ? "now" : resolvedStart;
}

export function matchesSearchRequest(request: SearchRequest | null, current: SearchRequest): boolean {
  return (
    request !== null &&
    request.hubId === current.hubId &&
    request.type === current.type &&
    request.start === current.start &&
    request.durationMinutes === current.durationMinutes
  );
}

export function batteryText(vehicle: Vehicle): string {
  return vehicle.batteryUnknown || vehicle.batteryPercent === null
    ? "Battery unknown"
    : `${vehicle.batteryPercent}% battery`;
}

/**
 * WW-29: whether vehicles of the type are free at the hub for the whole interval, with each one's type and battery. Advice
 * only: the booking form beside it holds the values, and booking checks again. A secondary action, never the main path.
 */
export function AvailabilityCheck({
  request,
  onUseHub,
  onUseStart,
  onFieldErrors,
}: {
  /** The booking form's current values, or null while they are incomplete. */
  request: SearchRequest | null;
  onUseHub: (hubId: string) => void;
  onUseStart: (start: string) => void;
  /** Field-level refusals, shown by the form beside each field (hubId, type, start, durationMinutes). */
  onFieldErrors: (errors: Record<string, string>) => void;
}) {
  const [result, setResult] = useState<SearchResult | null>(null);
  const [searched, setSearched] = useState<SearchRequest | null>(null);
  const [error, setError] = useState("");
  const [failed, setFailed] = useState<SearchRequest | null>(null);
  const [busy, setBusy] = useState(false);
  const latest = useRef(request);
  latest.current = request;

  async function search(next: SearchRequest | null) {
    if (!next || busy) return;
    setBusy(true);
    setError("");
    onFieldErrors({});
    try {
      const params = new URLSearchParams({
        hubId: next.hubId,
        type: next.type,
        start: next.start,
        durationMinutes: String(next.durationMinutes),
      });
      setResult(await api<SearchResult>(`/api/v1/availability?${params}`));
      setSearched(next);
    } catch (reason) {
      setResult(null);
      setSearched(null);
      // The form changed while the check ran: the refusal is about values that are no longer there.
      if (latest.current === null || !matchesSearchRequest(next, latest.current)) return;
      setFailed(next);
      if (reason instanceof ApiError) {
        onFieldErrors(Object.fromEntries(reason.fields.map((f) => [f.field, f.message])));
        setError(reason.fields.length ? "Check the highlighted fields." : `Search failed (${reason.code}).`);
      } else setError("Search failed.");
    } finally {
      setBusy(false);
    }
  }

  const current = request !== null && matchesSearchRequest(searched, request);
  // An error speaks of the values it was given; once the form changes, it is gone with them.
  const shownError = request !== null && matchesSearchRequest(failed, request) ? error : "";
  return (
    <>
      <button type="button" className="link-button" disabled={busy || !request} onClick={() => void search(request)}>
        {busy ? "Checking…" : "Check availability"}
      </button>
      {(shownError || result) && (
        <section className="availability" aria-label="Availability" aria-live="polite">
          {shownError && (
            <p role="alert" className="error">
              {shownError}
            </p>
          )}
          {result && (
            <>
              {!current && (
                <p role="status" className="muted">
                  Search inputs changed. Search again to refresh these results.
                </p>
              )}
              <h3>
                {result.vehicles.length
                  ? `${result.vehicles.length} ${result.vehicles.length === 1 ? "vehicle" : "vehicles"} available`
                  : "No vehicles available"}
              </h3>
              {result.reason === "QUOTA_EXCEEDED" && <p>Your department's quota is full for this interval.</p>}
              {result.reason === "NO_VEHICLE_AVAILABLE" && <p>No vehicle can be booked for the full interval.</p>}
              {result.vehicles.length > 0 && (
                <ul className="vehicle-list">
                  {result.vehicles.map((vehicle) => (
                    <li key={vehicle.identifier}>
                      <span className="code">{vehicle.identifier}</span>
                      <span>{vehicleTypeLabel(vehicle.type)}</span>
                      <span>{batteryText(vehicle)}</span>
                    </li>
                  ))}
                </ul>
              )}
              {current && (result.alternatives?.nextFreeStart || !!result.alternatives?.otherHubs.length) && (
                <div className="actions" role="group" aria-label="Availability alternatives">
                  {result.alternatives?.nextFreeStart && (
                    <button
                      type="button"
                      className="secondary small"
                      onClick={() => {
                        const at = result.alternatives!.nextFreeStart!.start;
                        onUseStart(at);
                        void search({ ...request!, start: at });
                      }}
                    >
                      Try next free start: {dayTime(result.alternatives.nextFreeStart.start)}
                    </button>
                  )}
                  {result.alternatives?.otherHubs.map((hub) => (
                    <button
                      key={hub.hubId}
                      type="button"
                      className="secondary small"
                      onClick={() => {
                        onUseHub(hub.hubId);
                        void search({ ...request!, hubId: hub.hubId });
                      }}
                    >
                      Try {hub.name} ({hub.distanceMeters} m)
                    </button>
                  ))}
                </div>
              )}
            </>
          )}
        </section>
      )}
    </>
  );
}
