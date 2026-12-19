import { useState } from "react";
import { api, ApiError } from "../api";

/**
 * WW-118 T035: the overdue job opens a RECOVERY ticket whose description names the trip
 * ("Overdue trip <id>: recover the vehicle from the user.", SystemMaintenanceApi). The ticket list does not
 * carry the trip id yet, so it is read from that fixed text; a ticket opened by hand has none and shows no action.
 */
const OVERDUE_TRIP = /^Overdue trip ([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}):/i;

export function recoveryTripId(kind: string, description: string): string | null {
  if (kind !== "RECOVERY") return null;
  return OVERDUE_TRIP.exec(description)?.[1] ?? null;
}

export function recoveryErrorMessage(code: string | undefined): string {
  switch (code) {
    case "TRIP_NOT_OVERDUE":
      return "This trip is no longer overdue: the user may have returned the vehicle. Reload the list.";
    case "TRIP_NOT_FOUND":
      return "This trip could not be found. Reload the list.";
    case "VEHICLE_NOT_RECOVERABLE":
      return "The vehicle is not away on this trip, so the trip cannot be closed here.";
    default:
      return "The trip could not be closed. Try again.";
  }
}

/** FR-006/FR-007: close the overdue trip after recovering the vehicle, saying whether the user's fault caused it. */
export function RecoveryClose({
  tripId,
  vehicleName,
  onClosed,
}: {
  tripId: string;
  vehicleName: string;
  onClosed: () => void;
}) {
  const [faultConfirmed, setFaultConfirmed] = useState(false);
  const [closing, setClosing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);

  async function close() {
    if (closing) return;
    setClosing(true);
    setError(null);
    try {
      await api(`/api/v1/trips/${tripId}/recovery`, { method: "POST", body: { faultConfirmed } });
      setDone(true);
      onClosed();
    } catch (e) {
      setError(recoveryErrorMessage(e instanceof ApiError ? e.code : undefined));
    } finally {
      setClosing(false);
    }
  }

  if (done)
    return (
      <p role="status" className="muted">
        Trip closed. The vehicle is in maintenance at the operator&apos;s location.
      </p>
    );
  return (
    <div className="recovery-close">
      <label>
        <input type="checkbox" checked={faultConfirmed} onChange={(e) => setFaultConfirmed(e.target.checked)} />
        The fault the user reported caused this recovery
      </label>
      <p className="muted">
        {faultConfirmed
          ? "The deposit is released if the user reported a fault during the trip; otherwise it is captured."
          : "The deposit is captured."}
      </p>
      <button
        type="button"
        className="secondary"
        aria-label={`Close overdue trip of ${vehicleName}`}
        disabled={closing}
        onClick={() => void close()}
      >
        Close overdue trip
      </button>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
    </div>
  );
}
