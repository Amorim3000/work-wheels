import { useState } from "react";
import { api, ApiError } from "../api";
import { useRead } from "./Dashboard";
import { alertCountText, alertTime, kindLabel, type VehicleAlerts } from "./vehicleAlertsFormat";

/**
 * WW-28 AC6: offline vehicles, abnormal battery drops and movement without a trip, on the fleet dashboard. Offline clears
 * itself with a fresh reading; the other two stay for 24 h until the fleet manager dismisses them. Thresholds: proposal
 * W28-D3, pending the PO.
 */
export function VehicleAlertsPanel() {
  const [reloadKey, setReloadKey] = useState(0);
  const [failure, setFailure] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const read = useRead<VehicleAlerts>("/api/v1/telemetry-alerts", reloadKey);
  const alerts = read.data?.alerts ?? [];

  const dismiss = async (id: string) => {
    setBusy(id);
    setFailure(null);
    try {
      await api(`/api/v1/telemetry-alerts/${id}/dismiss`, { method: "POST" });
    } catch (e) {
      // ALERT_NOT_FOUND: someone else dismissed it first; the reload shows the current list either way.
      if (!(e instanceof ApiError && e.code === "ALERT_NOT_FOUND"))
        setFailure("The alert could not be dismissed. Try again.");
    } finally {
      setBusy(null);
      setReloadKey((k) => k + 1);
    }
  };

  return (
    <section className="panel dashboard" aria-labelledby="vehicle-alerts-heading">
      <h2 id="vehicle-alerts-heading">
        Vehicle alerts{" "}
        {read.data && (
          <span className={alerts.length ? "badge state-maintenance" : "badge state-available"}>
            {alertCountText(alerts.length)}
          </span>
        )}
      </h2>
      <p className="muted hint-inline">
        Offline vehicles, abnormal battery drops and movement without a trip, all clients. Offline clears with a fresh
        reading; the others stay for 24 hours until dismissed.
      </p>
      <p role="status" className="muted">
        {read.loading ? "Loading the vehicle alerts…" : ""}
      </p>
      {read.error && (
        <p role="alert" className="error">
          The vehicle alerts are unavailable right now.
        </p>
      )}
      {failure && (
        <p role="alert" className="error">
          {failure}
        </p>
      )}
      {read.data && alerts.length === 0 && <p>No vehicle needs attention.</p>}
      {alerts.length > 0 && (
        <ul className="ticket-cards" aria-label="Vehicle alerts">
          {alerts.map((a) => (
            <li key={a.id ?? `offline-${a.vehicleId}`}>
              <h3>
                {kindLabel(a.kind)}: {a.vehicleIdentifier}
              </h3>
              <p>{a.detail}</p>
              <p className="muted">
                {a.kind === "OFFLINE" ? "Last reading" : "Reading"} at {alertTime(a.at)}
              </p>
              {a.dismissible && a.id && (
                <button
                  type="button"
                  disabled={busy === a.id}
                  onClick={() => dismiss(a.id as string)}
                  aria-label={`Dismiss the ${kindLabel(a.kind).toLowerCase()} alert of ${a.vehicleIdentifier}`}
                >
                  Dismiss
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
      <button type="button" className="secondary" onClick={() => setReloadKey((k) => k + 1)}>
        Refresh alerts
      </button>
    </section>
  );
}
