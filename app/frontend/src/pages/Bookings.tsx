import { useCallback, useEffect, useState } from "react";
import { ApiError, api } from "../api";
import { vehicleTypeLabel } from "./mobilityFormat";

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

const VEHICLE_TYPES = ["ELECTRIC_BIKE", "CARGO_BIKE", "ELECTRIC_SCOOTER"] as const;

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

export type BookingPrefill = { hubId: string; type: string; start: string; durationMinutes: number };

export function Bookings({ prefill }: { prefill?: BookingPrefill | null }) {
  const [hubs, setHubs] = useState<HubOption[]>([]);
  const [bookings, setBookings] = useState<BookingView[]>([]);
  const [loading, setLoading] = useState(true);
  const [hubId, setHubId] = useState("");
  const [type, setType] = useState<string>(VEHICLE_TYPES[0]);
  const [start, setStart] = useState("now");
  const [durationMinutes, setDurationMinutes] = useState(30);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [alternatives, setAlternatives] = useState<BookingAlternatives | null>(null);
  const [confirmed, setConfirmed] = useState<BookingView | null>(null);

  useEffect(() => {
    if (!prefill) return;
    setHubId(prefill.hubId);
    setType(prefill.type);
    setStart(prefill.start);
    setDurationMinutes(prefill.durationMinutes);
  }, [prefill]);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [h, b] = await Promise.all([
        api<HubOption[]>("/api/v1/hubs"),
        api<{ items: BookingView[]; total: number }>("/api/v1/bookings"),
      ]);
      setHubs(h);
      setBookings(b.items);
      if (h.length > 0 && !hubId) setHubId(h[0].id);
    } catch {
      setError("Could not load hubs or bookings.");
    } finally {
      setLoading(false);
    }
  }, [hubId]);

  useEffect(() => {
    void load();
  }, [load]);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (submitting || !hubId) return;
    setSubmitting(true);
    setError(null);
    setAlternatives(null);
    setConfirmed(null);
    try {
      const key = typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : `bk-${Date.now()}`;
      const created = await api<BookingView>("/api/v1/bookings", {
        method: "POST",
        headers: { "Idempotency-Key": key },
        body: { hubId, type, start, durationMinutes },
      });
      setConfirmed(created);
      await load();
    } catch (err) {
      setError(formatBookingError(err));
      setAlternatives(bookingAlternatives(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <section className="panel" aria-label="Bookings">
      <h2>Book a vehicle</h2>
      <form onSubmit={submit} className="stack">
        <div className="field-row">
          <label>
            Hub
            <select value={hubId} onChange={(e) => setHubId(e.target.value)} disabled={loading}>
              {hubs.map((h) => (
                <option key={h.id} value={h.id}>
                  {h.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            Vehicle type
            <select value={type} onChange={(e) => setType(e.target.value)}>
              {VEHICLE_TYPES.map((t) => (
                <option key={t} value={t}>
                  {vehicleTypeLabel(t)}
                </option>
              ))}
            </select>
          </label>
          <label>
            Start (now or ISO-8601)
            <input value={start} onChange={(e) => setStart(e.target.value)} aria-describedby="booking-start-help" />
          </label>
          <label>
            Duration (minutes)
            <input
              type="number"
              min={1}
              value={durationMinutes}
              onChange={(e) => setDurationMinutes(Number(e.target.value))}
            />
          </label>
        </div>
        <small id="booking-start-help" className="field-help">
          Future starts must be at least 5 minutes away and no more than 30 days ahead.
        </small>
        <button type="submit" aria-disabled={submitting || !hubId}>
          {submitting ? "Booking…" : "Confirm booking"}
        </button>
      </form>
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
                    setStart(alternatives.nextFreeStart!.start);
                    setError(null);
                    setAlternatives(null);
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
                    setHubId(hub.hubId);
                    setError(null);
                    setAlternatives(null);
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
          <table className="stack-table" role="table">
            <thead role="rowgroup">
              <tr role="row">
                <th role="columnheader">Vehicle</th>
                <th role="columnheader">Type</th>
                <th role="columnheader">Start</th>
                <th role="columnheader">End</th>
                <th role="columnheader">Status</th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              {bookings.map((b) => (
                <tr key={b.id} role="row">
                  <td role="cell" className="code stack-title">
                    {b.vehicle.identifier}
                  </td>
                  <td role="cell" data-label="Type">
                    {b.type && vehicleTypeLabel(b.type)}
                  </td>
                  <td role="cell" data-label="Start">
                    {b.start}
                  </td>
                  <td role="cell" data-label="End">
                    {b.end}
                  </td>
                  <td role="cell" data-label="Status">
                    <span className={`badge status status-${b.status.toLowerCase()}`}>{b.status}</span>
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
