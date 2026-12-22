import { useEffect, useRef, useState, type FormEvent } from "react";
import { CalendarDays, CheckCircle2 } from "lucide-react";
import { ApiError, api } from "../api";
import { InfoTip } from "../InfoTip";
import { useNav } from "../nav";
import { AvailabilityCheck } from "./Availability";
import { dayTime, defaultScheduled, fromInstant, fromIsoDay, toApiStart, toIsoDay } from "./bookingTime";
import { vehicleTypeLabel } from "./mobilityFormat";
import { outcomeUnknown } from "./Trips";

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
  /** End of the start window (BR21), sent by the server since WW-302. */
  noShowDeadline?: string | null;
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

type When = "now" | "scheduled";
interface Draft {
  when: When;
  hubId: string;
  type: string;
  date: string;
  time: string;
  durationMinutes: number;
  /** An exact instant offered by the server (an alternative): kept until the date or time is edited. */
  exact: string | null;
}
const DEFAULTS: Omit<Draft, "hubId"> = {
  when: "now",
  type: VEHICLE_TYPES[0],
  date: "",
  time: "",
  durationMinutes: 30,
  exact: null,
};

/** The start the API takes for this draft: "now", an ISO instant, or null while the date or time is not valid. */
export function draftStart(d: Pick<Draft, "when" | "date" | "time" | "exact">): string | null {
  if (d.when === "now") return "now";
  return d.exact ?? toApiStart(d.date, d.time);
}

/** A refusal of one field, under it; the field points at it with aria-describedby. */
function FieldError({ id, text }: { id: string; text?: string }) {
  return text ? (
    <small id={id} role="alert">
      {text}
    </small>
  ) : null;
}

/**
 * WW-30 / WW-29: one form books a vehicle of a type at a hub, now or at a chosen time; the server picks the vehicle
 * (BR20). Checking availability first is optional and uses the same fields.
 */
export function BookVehicle() {
  const { go } = useNav();
  const [hubs, setHubs] = useState<HubOption[]>([]);
  const [hubsFailed, setHubsFailed] = useState(false);
  const [draft, setDraft] = useState<Draft>({ ...DEFAULTS, hubId: "" });
  const [submitting, setSubmitting] = useState(false);
  const [dateError, setDateError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [alternatives, setAlternatives] = useState<BookingAlternatives | null>(null);
  const [confirmed, setConfirmed] = useState<BookingView | null>(null);
  // A new round after each confirmed booking: the availability shown for the booked values is dropped with them.
  const [round, setRound] = useState(0);
  // One key per booking the employee means: a retry after an unknown outcome repeats it, any edit starts a new one.
  const key = useRef<string | null>(null);
  const inFlight = useRef(false);
  const calendar = useRef<HTMLInputElement>(null);

  useEffect(() => {
    api<HubOption[]>("/api/v1/hubs")
      .then((list) => {
        setHubs(list);
        setDraft((d) => (d.hubId || !list.length ? d : { ...d, hubId: list[0].id }));
      })
      .catch(() => setHubsFailed(true));
  }, []);

  function edit(change: Partial<Draft>) {
    key.current = null;
    setFieldErrors({});
    setDraft((d) => ({ ...d, ...change }));
  }

  function chooseWhen(when: When) {
    if (when === "scheduled" && !draft.date) edit({ when, ...defaultScheduled(Date.now()) });
    else edit({ when });
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (inFlight.current || !draft.hubId) return;
    const start = draftStart(draft);
    if (start === null) {
      setDateError("Enter a date as dd/mm/yyyy and a time as hh:mm.");
      return;
    }
    inFlight.current = true;
    setSubmitting(true);
    setDateError(null);
    setError(null);
    setAlternatives(null);
    setConfirmed(null);
    try {
      key.current ??= crypto.randomUUID();
      const created = await api<BookingView>("/api/v1/bookings", {
        method: "POST",
        headers: { "Idempotency-Key": key.current },
        body: { hubId: draft.hubId, type: draft.type, start, durationMinutes: draft.durationMinutes },
      });
      key.current = null;
      setConfirmed(created);
      setRound((n) => n + 1);
      setDraft((d) => ({ ...DEFAULTS, hubId: hubs[0]?.id ?? d.hubId }));
    } catch (err) {
      // The server may have booked: only a repeat with the same key is safe. Otherwise the next try is a new booking.
      if (!outcomeUnknown(err)) key.current = null;
      setError(formatBookingError(err));
      setAlternatives(bookingAlternatives(err));
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }
  }

  function apply(change: Partial<Draft>) {
    edit(change);
    setError(null);
    setAlternatives(null);
  }

  const hubName = (id: string) => hubs.find((h) => h.id === id)?.name ?? "the hub";
  const start = draftStart(draft);
  const today = new Date();
  const horizon = new Date(today.getTime() + 30 * 86_400_000);
  const isoDay = (d: Date) => toIsoDay(fromInstant(d.toISOString()).date);

  return (
    <div className="book">
      {confirmed && (
        <section className="confirmation" aria-label="Booking confirmation">
          <CheckCircle2 size={22} aria-hidden="true" />
          <div>
            <p role="status" className="confirmation-title">
              Booking confirmed on {confirmed.vehicle.identifier} ({confirmed.status}).
            </p>
            <p className="muted">
              {confirmed.type ? `${vehicleTypeLabel(confirmed.type)} · ` : ""}
              {hubName(confirmed.hubId)} · {dayTime(confirmed.start)} to {fromInstant(confirmed.end).time}
            </p>
          </div>
          <button type="button" className="secondary small" onClick={() => go("/app/employee/trips")}>
            View my trips
          </button>
        </section>
      )}
      <form className="panel booking-form" onSubmit={(e) => void submit(e)} aria-label="Book a vehicle" noValidate>
        <fieldset className="when">
          <legend>When</legend>
          <div className="segmented">
            {(["now", "scheduled"] as const).map((w) => (
              <label key={w}>
                <input type="radio" name="when" value={w} checked={draft.when === w} onChange={() => chooseWhen(w)} />
                {w === "now" ? "Now" : "Scheduled"}
              </label>
            ))}
          </div>
        </fieldset>
        <div className="form-grid">
          <label>
            Hub
            <select
              value={draft.hubId}
              onChange={(e) => edit({ hubId: e.target.value })}
              disabled={!hubs.length}
              aria-invalid={fieldErrors.hubId ? true : undefined}
              aria-describedby={fieldErrors.hubId ? "booking-hub-error" : undefined}
              required
            >
              {hubs.map((h) => (
                <option key={h.id} value={h.id}>
                  {h.name}
                </option>
              ))}
            </select>
            <FieldError id="booking-hub-error" text={fieldErrors.hubId} />
          </label>
          <label>
            Vehicle type
            <select
              value={draft.type}
              onChange={(e) => edit({ type: e.target.value })}
              aria-invalid={fieldErrors.type ? true : undefined}
              aria-describedby={fieldErrors.type ? "booking-type-error" : undefined}
            >
              {VEHICLE_TYPES.map((t) => (
                <option key={t} value={t}>
                  {vehicleTypeLabel(t)}
                </option>
              ))}
            </select>
            <FieldError id="booking-type-error" text={fieldErrors.type} />
          </label>
          {draft.when === "scheduled" && (
            <>
              <div className="field">
                <div className="label-row">
                  <label htmlFor="booking-date">
                    Date <span className="muted format">dd/mm/yyyy</span>
                  </label>
                  <InfoTip id="booking-date-tip" label="About scheduled starts">
                    A scheduled start is at least 5 minutes and at most 30 days ahead.
                  </InfoTip>
                </div>
                <div className="date-field">
                  <input
                    id="booking-date"
                    inputMode="numeric"
                    autoComplete="off"
                    placeholder="dd/mm/yyyy"
                    value={draft.date}
                    aria-invalid={dateError ? true : undefined}
                    aria-describedby={dateError ? "booking-date-tip booking-date-error" : "booking-date-tip"}
                    onChange={(e) => edit({ date: e.target.value, exact: null })}
                    required
                  />
                  <button
                    type="button"
                    className="icon-button"
                    aria-label="Choose the date on a calendar"
                    onClick={() => {
                      const picker = calendar.current;
                      if (!picker) return;
                      picker.value = toIsoDay(draft.date);
                      if (typeof picker.showPicker === "function") picker.showPicker();
                      else picker.click();
                    }}
                  >
                    <CalendarDays size={18} aria-hidden="true" />
                  </button>
                  {/* The browser's own calendar (keyboard and screen reader ready); the text field stays the value. */}
                  <input
                    ref={calendar}
                    type="date"
                    className="date-proxy"
                    tabIndex={-1}
                    aria-hidden="true"
                    min={isoDay(today)}
                    max={isoDay(horizon)}
                    onChange={(e) => edit({ date: fromIsoDay(e.target.value), exact: null })}
                  />
                </div>
              </div>
              <div className="field">
                <div className="label-row">
                  <label htmlFor="booking-time">
                    Time <span className="muted format">hh:mm</span>
                  </label>
                </div>
                <input
                  id="booking-time"
                  inputMode="numeric"
                  autoComplete="off"
                  placeholder="hh:mm"
                  value={draft.time}
                  aria-invalid={dateError || fieldErrors.start ? true : undefined}
                  aria-describedby={
                    [dateError && "booking-date-error", fieldErrors.start && "booking-start-error"]
                      .filter(Boolean)
                      .join(" ") || undefined
                  }
                  onChange={(e) => edit({ time: e.target.value, exact: null })}
                  required
                />
                <FieldError id="booking-start-error" text={fieldErrors.start} />
              </div>
            </>
          )}
          <div className="field">
            <div className="label-row">
              <label htmlFor="booking-duration">Duration (minutes)</label>
              <InfoTip id="booking-duration-tip" label="About the duration">
                Your organization sets the longest booking it allows.
              </InfoTip>
            </div>
            <input
              id="booking-duration"
              type="number"
              min={1}
              inputMode="numeric"
              value={draft.durationMinutes}
              aria-invalid={fieldErrors.durationMinutes ? true : undefined}
              aria-describedby={
                fieldErrors.durationMinutes ? "booking-duration-tip booking-duration-error" : "booking-duration-tip"
              }
              onChange={(e) => edit({ durationMinutes: Number(e.target.value) })}
              required
            />
            <FieldError id="booking-duration-error" text={fieldErrors.durationMinutes} />
          </div>
        </div>
        {dateError && (
          <p id="booking-date-error" className="error" role="alert">
            {dateError}
          </p>
        )}
        {hubsFailed && (
          <p className="error" role="alert">
            The hubs could not be loaded. Reload the page to try again.
          </p>
        )}
        {error && (
          <div className="callout danger" role="alert">
            <p>{error}</p>
            {alternatives && (
              <div className="actions" aria-label="Booking alternatives" role="group">
                {alternatives.nextFreeStart && (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      const at = alternatives.nextFreeStart!.start;
                      apply({ when: "scheduled", ...fromInstant(at), exact: at });
                    }}
                  >
                    Use {dayTime(alternatives.nextFreeStart.start)} at this hub (
                    {alternatives.nextFreeStart.vehicleCount} available)
                  </button>
                )}
                {alternatives.otherHubs.map((hub) => (
                  <button
                    key={hub.hubId}
                    type="button"
                    className="secondary"
                    onClick={() => apply({ hubId: hub.hubId })}
                  >
                    Use {hub.name} at the same time ({hub.vehicleCount} available)
                  </button>
                ))}
                {!alternatives.nextFreeStart && alternatives.otherHubs.length === 0 && (
                  <p className="muted">No alternative time or hub was found within 30 days.</p>
                )}
              </div>
            )}
          </div>
        )}
        <div className="form-actions">
          <button type="submit" aria-disabled={submitting || !draft.hubId}>
            {submitting ? "Booking…" : "Confirm booking"}
          </button>
          <AvailabilityCheck
            key={round}
            request={
              draft.hubId && start
                ? { hubId: draft.hubId, type: draft.type, start, durationMinutes: draft.durationMinutes }
                : null
            }
            onUseHub={(hubId) => apply({ hubId })}
            onUseStart={(at) => apply({ when: "scheduled", ...fromInstant(at), exact: at })}
            onFieldErrors={setFieldErrors}
          />
        </div>
      </form>
    </div>
  );
}
