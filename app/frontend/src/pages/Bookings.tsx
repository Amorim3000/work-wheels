import { useCallback, useEffect, useState } from "react";
import { ApiError, api } from "../api";

interface HubOption {
  id: string;
  name: string;
}

export interface BookingView {
  id: string;
  status: string;
  hubId: string;
  destinationHubId: string | null;
  type: string;
  vehicle: { id: string; identifier: string };
  start: string;
  end: string;
  version: number;
  warnings?: string[];
}

export interface BookingAlternatives {
  nextFreeStart: { start: string; end: string; vehicleCount: number } | null;
  otherHubs: { hubId: string; name: string; distanceMeters: number; vehicleCount: number }[];
}

export interface AvailabilityVehicle {
  identifier: string;
  type: string;
  batteryPercent: number | null;
  batteryUnknown: boolean;
  batteryObservedAt: string | null;
}

export interface AvailabilityView {
  hubId: string;
  type: string;
  start: string;
  end: string;
  evaluatedAt: string;
  vehicles: AvailabilityVehicle[];
  reason: "QUOTA_EXCEEDED" | "NO_VEHICLE_AVAILABLE" | null;
  alternatives: BookingAlternatives | null;
}

interface AvailabilityOptions {
  eligibleTypes: string[];
  maxDurationMinutes: number;
  horizonDays: number;
}

/** Fallback when the options read fails; the search itself remains the authority. */
const FALLBACK_TYPES = ["ELECTRIC_BIKE", "CARGO_BIKE"] as const;

/** The 409 extension member owned by WW-29, read defensively from the Problem Details body. */
export function bookingAlternatives(err: unknown): BookingAlternatives | null {
  if (!(err instanceof ApiError)) return null;
  const raw = err.problem?.alternatives;
  if (!raw || typeof raw !== "object") return null;
  const candidate = raw as {
    nextFreeStart?: { start?: unknown; end?: unknown; vehicleCount?: unknown } | null;
    otherHubs?: unknown;
  };
  const next =
    candidate.nextFreeStart &&
    typeof candidate.nextFreeStart.start === "string" &&
    typeof candidate.nextFreeStart.end === "string"
      ? {
          start: candidate.nextFreeStart.start,
          end: candidate.nextFreeStart.end,
          vehicleCount:
            typeof candidate.nextFreeStart.vehicleCount === "number" ? candidate.nextFreeStart.vehicleCount : 0,
        }
      : null;
  const hubs = Array.isArray(candidate.otherHubs)
    ? candidate.otherHubs.filter(
        (h): h is BookingAlternatives["otherHubs"][number] =>
          !!h &&
          typeof h === "object" &&
          typeof (h as { hubId?: unknown }).hubId === "string" &&
          typeof (h as { name?: unknown }).name === "string",
      )
    : [];
  return next || hubs.length > 0 ? { nextFreeStart: next, otherHubs: hubs } : null;
}

/** 422 `fields[]` as a per-input map, so every message sits next to its own field. */
export function fieldErrorsOf(err: unknown): Record<string, string> {
  if (!(err instanceof ApiError)) return {};
  const map: Record<string, string> = {};
  for (const field of err.fields) map[field.field] = field.message;
  return map;
}

function formatInstant(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString();
}

export function formatBookingError(err: unknown): string {
  if (!(err instanceof ApiError)) return "Could not complete the booking request.";
  switch (err.code) {
    case "QUOTA_EXCEEDED":
      return "Department quota exceeded for this interval.";
    case "OVERLAP":
      return "No vehicle is free for that interval (overlap with an existing booking or buffer).";
    case "VEHICLE_UNAVAILABLE":
      return "No eligible vehicle is available at this hub.";
    case "MAX_DURATION":
      return "Duration exceeds the organization's maximum allowed duration.";
    case "BOOKING_BUSY":
      return "The booking service is busy. Please retry.";
    default: {
      const fields = "fields" in err && Array.isArray(err.fields) ? err.fields : [];
      return fields.length > 0
        ? fields.map((f: { field: string; message: string }) => `${f.field}: ${f.message}`).join("; ")
        : `Request refused (${err.code}).`;
    }
  }
}

export function formatSearchError(err: unknown): string {
  if (!(err instanceof ApiError)) return "Could not check availability. Please retry.";
  switch (err.code) {
    case "MAX_DURATION":
      return "Duration exceeds the organization's maximum allowed duration.";
    case "HUB_NOT_FOUND":
      return "That hub is not available to your organization.";
    case "ACCESS_DENIED":
      return "Your account cannot search availability.";
    case "VALIDATION_FAILED": {
      const fields = fieldErrorsOf(err);
      return Object.keys(fields).length > 0 ? "Check the highlighted fields." : "Check the search values.";
    }
    default:
      return `Availability check failed (${err.code}).`;
  }
}

export function emptyReasonText(reason: AvailabilityView["reason"]): string {
  if (reason === "QUOTA_EXCEEDED") {
    return "Your department's quota is full for this interval.";
  }
  return "No eligible vehicle is free for the whole period at this hub.";
}

function batteryText(vehicle: AvailabilityVehicle) {
  if (vehicle.batteryUnknown || vehicle.batteryPercent == null) {
    return vehicle.batteryObservedAt
      ? `battery unknown (last reading ${formatInstant(vehicle.batteryObservedAt)})`
      : "battery unknown (never reported)";
  }
  return `${vehicle.batteryPercent}% battery`;
}

export function Bookings() {
  const [hubs, setHubs] = useState<HubOption[]>([]);
  const [bookings, setBookings] = useState<BookingView[]>([]);
  const [options, setOptions] = useState<AvailabilityOptions | null>(null);
  const [loading, setLoading] = useState(true);
  const [hubId, setHubId] = useState("");
  const [type, setType] = useState<string>(FALLBACK_TYPES[0]);
  const [start, setStart] = useState("now");
  const [durationMinutes, setDurationMinutes] = useState(30);
  const [searching, setSearching] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [result, setResult] = useState<AvailabilityView | null>(null);
  const [alternatives, setAlternatives] = useState<BookingAlternatives | null>(null);
  const [confirmed, setConfirmed] = useState<BookingView | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [h, b, o] = await Promise.all([
        api<HubOption[]>("/api/v1/hubs"),
        api<{ items: BookingView[]; total: number }>("/api/v1/bookings"),
        api<AvailabilityOptions>("/api/v1/availability/options").catch(() => null),
      ]);
      setHubs(h);
      setBookings(b.items);
      setOptions(o);
      setHubId((current) => current || h[0]?.id || "");
      if (o) {
        const eligible = o.eligibleTypes;
        setType((current) => (eligible.length === 0 || eligible.includes(current) ? current : eligible[0]));
      }
    } catch {
      setError("Could not load hubs or bookings.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const eligibleTypes = options?.eligibleTypes.length ? options.eligibleTypes : FALLBACK_TYPES;

  function clearResult() {
    setResult(null);
    setAlternatives(null);
    setConfirmed(null);
  }

  async function runSearch(
    overrides: {
      hubId?: string;
      type?: string;
      start?: string;
      durationMinutes?: number;
    } = {},
  ) {
    const values = { hubId, type, start, durationMinutes, ...overrides };
    if (searching || !values.hubId) return;
    setSearching(true);
    setError(null);
    setFieldErrors({});
    setAlternatives(null);
    setConfirmed(null);
    setResult(null);
    try {
      const query = new URLSearchParams({
        hubId: values.hubId,
        type: values.type,
        start: values.start,
        durationMinutes: String(values.durationMinutes),
      });
      const found = await api<AvailabilityView>(`/api/v1/availability?${query}`);
      setResult(found);
      setHubId(values.hubId);
      setType(values.type);
      setStart(values.start);
      setDurationMinutes(values.durationMinutes);
    } catch (err) {
      setError(formatSearchError(err));
      setFieldErrors(fieldErrorsOf(err));
    } finally {
      setSearching(false);
    }
  }

  async function search(e: React.FormEvent) {
    e.preventDefault();
    await runSearch();
  }

  async function confirmBooking() {
    if (submitting || !hubId) return;
    setSubmitting(true);
    setError(null);
    setFieldErrors({});
    setAlternatives(null);
    try {
      const key = typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : `bk-${Date.now()}`;
      const created = await api<BookingView>("/api/v1/bookings", {
        method: "POST",
        headers: { "Idempotency-Key": key },
        body: { hubId, type, start, durationMinutes },
      });
      setConfirmed(created);
      setResult(null);
      await load();
    } catch (err) {
      setError(formatBookingError(err));
      setAlternatives(bookingAlternatives(err));
    } finally {
      setSubmitting(false);
    }
  }

  function tryAlternative(next: { start?: string; hubId?: string }) {
    void runSearch(next);
  }

  const descriptionId = (field: string) => (fieldErrors[field] ? `${field}-error` : undefined);

  return (
    <section className="panel" aria-label="Bookings">
      <h2>Book a vehicle</h2>
      <form onSubmit={search} className="stack" aria-busy={searching}>
        <label>
          Hub
          <select
            value={hubId}
            onChange={(e) => {
              setHubId(e.target.value);
              clearResult();
              setFieldErrors((current) => ({ ...current, hubId: "" }));
            }}
            disabled={loading}
            aria-describedby={descriptionId("hubId")}
          >
            {hubs.map((h) => (
              <option key={h.id} value={h.id}>
                {h.name}
              </option>
            ))}
          </select>
        </label>
        {fieldErrors.hubId && (
          <p className="error" id="hubId-error" role="alert">
            {fieldErrors.hubId}
          </p>
        )}
        <label>
          Vehicle type
          <select
            value={type}
            onChange={(e) => {
              setType(e.target.value);
              clearResult();
              setFieldErrors((current) => ({ ...current, type: "" }));
            }}
            aria-describedby={descriptionId("type")}
          >
            {eligibleTypes.map((t) => (
              <option key={t} value={t}>
                {t}
              </option>
            ))}
          </select>
        </label>
        {fieldErrors.type && (
          <p className="error" id="type-error" role="alert">
            {fieldErrors.type}
          </p>
        )}
        <label>
          Start (&quot;now&quot; or ISO-8601 with offset)
          <input
            value={start}
            onChange={(e) => {
              setStart(e.target.value);
              clearResult();
              setFieldErrors((current) => ({ ...current, start: "" }));
            }}
            placeholder="2026-12-15T14:00:00Z"
            aria-describedby={descriptionId("start")}
          />
        </label>
        {fieldErrors.start && (
          <p className="error" id="start-error" role="alert">
            {fieldErrors.start}
          </p>
        )}
        <label>
          Duration (minutes)
          <input
            type="number"
            min={1}
            max={options?.maxDurationMinutes}
            value={durationMinutes}
            onChange={(e) => {
              setDurationMinutes(Number(e.target.value));
              clearResult();
              setFieldErrors((current) => ({ ...current, durationMinutes: "" }));
            }}
            aria-describedby={descriptionId("durationMinutes")}
          />
        </label>
        {fieldErrors.durationMinutes && (
          <p className="error" id="durationMinutes-error" role="alert">
            {fieldErrors.durationMinutes}
          </p>
        )}
        <p className="muted">
          Up to {options?.maxDurationMinutes ?? 120} minutes, starting within {options?.horizonDays ?? 30} days.
        </p>
        <button type="submit" aria-disabled={searching || !hubId}>
          {searching ? "Checking availability…" : "Check availability"}
        </button>
      </form>

      {result && (
        <section
          className="stack"
          aria-label="Availability result"
          aria-live="polite"
          data-testid="availability-result"
        >
          <h3>
            {result.vehicles.length > 0
              ? `${result.vehicles.length} vehicle${result.vehicles.length === 1 ? "" : "s"} available`
              : "No vehicle available"}
          </h3>
          <p className="muted">
            {formatInstant(result.start)} to {formatInstant(result.end)}. Checked at {formatInstant(result.evaluatedAt)}
            . This is not a reservation; confirming re-checks every condition.
          </p>
          {result.vehicles.length > 0 ? (
            <>
              <ul className="stack" aria-label="Available vehicles">
                {result.vehicles.map((vehicle) => (
                  <li key={vehicle.identifier}>
                    <strong>{vehicle.identifier}</strong> — {vehicle.type} — {batteryText(vehicle)}
                  </li>
                ))}
              </ul>
              <button type="button" onClick={() => void confirmBooking()} aria-disabled={submitting}>
                {submitting ? "Booking…" : "Confirm booking"}
              </button>
            </>
          ) : (
            <div className="stack">
              <p className="muted" role="status">
                {emptyReasonText(result.reason)}
              </p>
              {result.alternatives && (
                <div className="stack" aria-label="Search alternatives">
                  {result.alternatives.nextFreeStart && (
                    <button
                      type="button"
                      onClick={() => tryAlternative({ start: result.alternatives!.nextFreeStart!.start })}
                    >
                      Try {formatInstant(result.alternatives.nextFreeStart.start)} at this hub (
                      {result.alternatives.nextFreeStart.vehicleCount} available)
                    </button>
                  )}
                  {result.alternatives.otherHubs.map((hub) => (
                    <button key={hub.hubId} type="button" onClick={() => tryAlternative({ hubId: hub.hubId })}>
                      Try {hub.name} at the same time ({hub.vehicleCount} available)
                    </button>
                  ))}
                  {!result.alternatives.nextFreeStart && result.alternatives.otherHubs.length === 0 && (
                    <p className="muted">No alternative time or hub was found within the booking horizon.</p>
                  )}
                </div>
              )}
            </div>
          )}
        </section>
      )}

      {error && (
        <div className="stack">
          <p className="error" role="alert">
            {error}
          </p>
          {alternatives && (
            <div className="stack" aria-label="Booking alternatives">
              {alternatives.nextFreeStart && (
                <button
                  type="button"
                  onClick={() => {
                    setError(null);
                    tryAlternative({ start: alternatives.nextFreeStart!.start });
                  }}
                >
                  Try {formatInstant(alternatives.nextFreeStart.start)} at this hub (
                  {alternatives.nextFreeStart.vehicleCount} available)
                </button>
              )}
              {alternatives.otherHubs.map((hub) => (
                <button
                  key={hub.hubId}
                  type="button"
                  onClick={() => {
                    setError(null);
                    tryAlternative({ hubId: hub.hubId });
                  }}
                >
                  Try {hub.name} at the same time ({hub.vehicleCount} available)
                </button>
              ))}
              {!alternatives.nextFreeStart && alternatives.otherHubs.length === 0 && (
                <p className="muted">No alternative time or hub was found within 30 days.</p>
              )}
            </div>
          )}
        </div>
      )}
      {alternatives && (
        <div aria-label="Booking alternatives" className="stack">
          {alternatives.nextFreeStart && (
            <p>
              Next available time: {alternatives.nextFreeStart.start}.
              <button type="button" onClick={() => setStart(alternatives.nextFreeStart!.start)}>
                Use this time
              </button>
            </p>
          )}
          {alternatives.otherHubs.map((hub) => (
            <p key={hub.hubId}>
              {hub.name} ({hub.vehicleCount} vehicle{hub.vehicleCount === 1 ? "" : "s"} available)
              <button type="button" onClick={() => setHubId(hub.hubId)}>
                Use this hub
              </button>
            </p>
          ))}
        </div>
      )}
      {confirmed && (
        <p role="status">
          Booking confirmed on {confirmed.vehicle.identifier} ({confirmed.status}).
        </p>
      )}
      <h3>My bookings</h3>
      {loading ? (
        <p className="muted">Loading bookings…</p>
      ) : bookings.length === 0 ? (
        <p className="muted">No bookings yet.</p>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Vehicle</th>
                <th>Type</th>
                <th>Start</th>
                <th>End</th>
                <th>Status</th>
              </tr>
            </thead>
            <tbody>
              {bookings.map((b) => (
                <tr key={b.id}>
                  <td>{b.vehicle.identifier}</td>
                  <td>{b.type}</td>
                  <td>{b.start}</td>
                  <td>{b.end}</td>
                  <td>
                    {b.status}
                    {b.warnings?.includes("VEHICLE_WITHDRAWN") && (
                      <span className="error"> — vehicle withdrawn, a replacement is being searched</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
