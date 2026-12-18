import { useCallback, useEffect, useState } from "react";
import { ApiError, api } from "../api";

interface HubOption {
  id: string;
  name: string;
}

interface BookingAlternatives {
  nextFreeStart: { start: string; end: string; vehicleCount: number } | null;
  otherHubs: { hubId: string; name: string; distanceMeters: number; vehicleCount: number }[];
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
}

const VEHICLE_TYPES = ["ELECTRIC_BIKE", "CARGO_BIKE", "ELECTRIC_SCOOTER"] as const;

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
  const [confirmed, setConfirmed] = useState<BookingView | null>(null);
  const [alternatives, setAlternatives] = useState<BookingAlternatives | null>(null);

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
      if (err instanceof ApiError && err.alternatives && typeof err.alternatives === "object") {
        setAlternatives(err.alternatives as BookingAlternatives);
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <section className="panel" aria-label="Bookings">
      <h2>Book a vehicle</h2>
      <form onSubmit={submit} className="stack">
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
                {t}
              </option>
            ))}
          </select>
        </label>
        <label>
          Start (now or ISO-8601)
          <input value={start} onChange={(e) => setStart(e.target.value)} aria-describedby="booking-start-help" />
          <small id="booking-start-help">
            Future starts must be at least 5 minutes away and no more than 30 days ahead.
          </small>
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
        <button type="submit" aria-disabled={submitting || !hubId}>
          {submitting ? "Booking…" : "Confirm booking"}
        </button>
      </form>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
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
                  <td>{b.status}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
