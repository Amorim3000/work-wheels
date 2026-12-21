import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";

type Hub = { id: string; name: string };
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
type SearchRequest = { hubId: string; type: string; start: string; durationMinutes: number };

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

export function Availability({
  onBook,
}: {
  onBook?: (selection: { hubId: string; type: string; start: string; durationMinutes: number }) => void;
}) {
  const [hubs, setHubs] = useState<Hub[]>([]);
  const [hubId, setHubId] = useState("");
  const [type, setType] = useState("ELECTRIC_BIKE");
  const [start, setStart] = useState("now");
  const [durationMinutes, setDurationMinutes] = useState(30);
  const [result, setResult] = useState<SearchResult | null>(null);
  const [searchedRequest, setSearchedRequest] = useState<SearchRequest | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  useEffect(() => {
    api<Hub[]>("/api/v1/hubs")
      .then((items) => {
        setHubs(items);
        if (items.length) setHubId(items[0].id);
      })
      .catch(() => setError("Could not load hubs."));
  }, []);

  async function search(event?: FormEvent, override?: { hubId?: string; start?: string }) {
    event?.preventDefault();
    if (!hubId || busy) return;
    setBusy(true);
    setError("");
    setFieldErrors({});
    const request: SearchRequest = {
      hubId: override?.hubId ?? hubId,
      type,
      start: override?.start ?? start,
      durationMinutes,
    };
    try {
      const params = new URLSearchParams({
        hubId: request.hubId,
        type: request.type,
        start: request.start,
        durationMinutes: String(request.durationMinutes),
      });
      setResult(await api<SearchResult>(`/api/v1/availability?${params}`));
      setSearchedRequest(request);
    } catch (reason) {
      setResult(null);
      setSearchedRequest(null);
      if (reason instanceof ApiError) {
        setFieldErrors(Object.fromEntries(reason.fields.map((field) => [field.field, field.message])));
        setError(reason.fields.length ? "Check the highlighted fields." : `Search failed (${reason.code}).`);
      } else {
        setError("Search failed.");
      }
    } finally {
      setBusy(false);
    }
  }

  const currentRequest = { hubId, type, start, durationMinutes };
  const resultMatchesInputs = matchesSearchRequest(searchedRequest, currentRequest);

  return (
    <section className="panel" id="availability" aria-label="Search available vehicles">
      <h2>Search available vehicles</h2>
      <p className="muted">This search is advice, not a reservation. Availability is checked again when you book.</p>
      <form onSubmit={(event) => void search(event)}>
        <div className="field-row">
          <label>
            Hub{" "}
            <select value={hubId} onChange={(event) => setHubId(event.target.value)} required>
              {hubs.map((hub) => (
                <option key={hub.id} value={hub.id}>
                  {hub.name}
                </option>
              ))}
            </select>
            {fieldErrors.hubId && <small role="alert">{fieldErrors.hubId}</small>}
          </label>
          <label>
            Vehicle type{" "}
            <select value={type} onChange={(event) => setType(event.target.value)}>
              <option value="ELECTRIC_BIKE">Electric bike</option>
              <option value="CARGO_BIKE">Cargo bike</option>
              <option value="ELECTRIC_SCOOTER">Electric scooter</option>
            </select>
            {fieldErrors.type && <small role="alert">{fieldErrors.type}</small>}
          </label>
          <label>
            Start{" "}
            <input
              value={start}
              onChange={(event) => setStart(event.target.value)}
              required
              aria-describedby="availability-start-help"
            />
            {fieldErrors.start && <small role="alert">{fieldErrors.start}</small>}
          </label>
          <label>
            Duration (minutes){" "}
            <input
              type="number"
              min="1"
              value={durationMinutes}
              onChange={(event) => setDurationMinutes(Number(event.target.value))}
              required
            />
            {fieldErrors.durationMinutes && <small role="alert">{fieldErrors.durationMinutes}</small>}
          </label>
        </div>
        <p id="availability-start-help" className="field-help">
          Enter now, or a date and time with a UTC offset, such as 2026-12-16T14:00:00Z, from 5 minutes to 30 days
          ahead.
        </p>
        {/* Advice only: booking is the primary action on this page. */}
        <button className="secondary" disabled={busy || !hubId}>
          {busy ? "Searching…" : "Search"}
        </button>
      </form>
      {error && <p role="alert">{error}</p>}
      {result && (
        <div aria-live="polite">
          {!resultMatchesInputs && <p role="status">Search inputs changed. Search again to refresh these results.</p>}
          <h3>
            {result.vehicles.length
              ? `${result.vehicles.length} ${result.vehicles.length === 1 ? "vehicle" : "vehicles"} available`
              : "No vehicles available"}
          </h3>
          {result.reason === "QUOTA_EXCEEDED" && <p>Your department's quota is full for this interval.</p>}
          {result.reason === "NO_VEHICLE_AVAILABLE" && <p>No vehicle can be booked for the full interval.</p>}
          <ul>
            {result.vehicles.map((vehicle) => (
              <li key={vehicle.identifier}>
                {vehicle.identifier} — {batteryText(vehicle)}
              </li>
            ))}
          </ul>
          {!!result.vehicles.length && onBook && resultMatchesInputs && searchedRequest && (
            <button
              type="button"
              onClick={() => {
                onBook({
                  hubId: searchedRequest.hubId,
                  type: searchedRequest.type,
                  start: bookingStart(searchedRequest.start, result.start),
                  durationMinutes: searchedRequest.durationMinutes,
                });
                document.querySelector<HTMLElement>('[aria-label="Bookings"]')?.scrollIntoView();
              }}
            >
              Continue to booking
            </button>
          )}
          {resultMatchesInputs && result.alternatives?.nextFreeStart && (
            <button
              type="button"
              onClick={() => {
                const nextStart = result.alternatives!.nextFreeStart!.start;
                setStart(nextStart);
                void search(undefined, { start: nextStart });
              }}
            >
              Try next free start: {result.alternatives.nextFreeStart.start}
            </button>
          )}
          {resultMatchesInputs && !!result.alternatives?.otherHubs.length && (
            <div>
              <h4>Other hubs</h4>
              <ul>
                {result.alternatives.otherHubs.map((hub) => (
                  <li key={hub.hubId}>
                    <button
                      type="button"
                      onClick={() => {
                        setHubId(hub.hubId);
                        void search(undefined, { hubId: hub.hubId });
                      }}
                    >
                      Try {hub.name} ({hub.distanceMeters} m)
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      )}
    </section>
  );
}
