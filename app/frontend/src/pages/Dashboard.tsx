import { useEffect, useState, type ReactNode } from "react";
import { api, ApiError } from "../api";
import { InfoTip } from "../InfoTip";
import {
  countText,
  dashboardErrorMessage,
  dashboardPath,
  formatReadTime,
  shortageSummary,
  stateLabel,
  typeLabel,
  unallocatedText,
  type DashboardFilter,
  typesShown,
} from "./dashboardFormat";

interface FleetCounts {
  generatedAt: string;
  filter: { clientId: string | null; type: string | null };
  total: number;
  byState: { state: string; count: number }[];
  active: number;
  inactive: number;
  byType: { type: string; count: number }[];
  clients: { id: string; name: string; total: number; available: number; shortage: boolean }[];
  unallocated: number | null;
  otherOrganizations: number | null;
  shortages: number;
  shortageThreshold: number;
  clientOptions: { id: string; name: string }[];
  typeOptions: string[];
}
interface TicketCounts {
  generatedAt: string;
  open: number;
  unassigned: number;
  nearDeadline: number;
}

/** One read of an endpoint; a newer read (filter change, refresh) wins over an older answer that arrives late. */
export function useRead<T>(path: string, reloadKey: number) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  useEffect(() => {
    let current = true;
    setLoading(true);
    setError(null);
    setData(null);
    api<T>(path)
      .then((d) => current && setData(d))
      .catch((e) => current && setError(e instanceof ApiError ? e.code : "ERROR"))
      .finally(() => current && setLoading(false));
    return () => {
      current = false;
    };
  }, [path, reloadKey]);
  return { data, error, loading };
}

function Count({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt>{label}</dt>
      <dd>{value}</dd>
    </div>
  );
}

/**
 * WW-26 operator dashboard (the Overview of the Fleet area), in the order a fleet manager acts on it: what needs attention
 * (tickets, then the `alerts` the Fleet area passes in), then the fleet's state and its clients under one pair of filters.
 * Fleet counts and ticket counts load separately (W26-D10), so one failing source says "Unavailable" without hiding the
 * other. The ticket panel's link is given by the Fleet area. The panels are the grid items of `.ops-overview`.
 */
export function FleetDashboard({ ticketsLink, alerts }: { ticketsLink: ReactNode; alerts?: ReactNode }) {
  const [filter, setFilter] = useState<DashboardFilter>({ clientId: "", type: "" });
  const [reloadKey, setReloadKey] = useState(0);
  // The options are kept from the last successful read, so the filters stay usable while a new read is under way.
  const [options, setOptions] = useState<{ clients: FleetCounts["clientOptions"]; types: string[] }>({
    clients: [],
    types: [],
  });
  const fleet = useRead<FleetCounts>(dashboardPath(filter), reloadKey);
  const tickets = useRead<TicketCounts>("/api/v1/dashboard/tickets", reloadKey);
  useEffect(() => {
    if (fleet.data) setOptions({ clients: fleet.data.clientOptions, types: fleet.data.typeOptions });
  }, [fleet.data]);

  const counts = fleet.data;
  const shown = counts !== null || fleet.error !== null;
  const clientSelected = filter.clientId !== "";

  return (
    <>
      {/* First, so the filters are within reach on a phone (WW-26); they apply to the two fleet panels only. */}
      <form className="ops-filters" aria-label="Dashboard filters" onSubmit={(e) => e.preventDefault()}>
        <label>
          Client
          <select value={filter.clientId} onChange={(e) => setFilter({ ...filter, clientId: e.target.value })}>
            <option value="">All clients</option>
            {options.clients.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          Vehicle type
          <select value={filter.type} onChange={(e) => setFilter({ ...filter, type: e.target.value })}>
            <option value="">All types</option>
            {options.types.map((t) => (
              <option key={t} value={t}>
                {typeLabel(t)}
              </option>
            ))}
          </select>
        </label>
        <div className="refresh-bar">
          <button
            type="button"
            className="secondary"
            onClick={() => setReloadKey((k) => k + 1)}
            disabled={fleet.loading}
          >
            Refresh
          </button>
          {counts && <span className="muted">Counts as of {formatReadTime(counts.generatedAt)}</span>}
        </div>
      </form>

      <section className="panel dashboard" aria-labelledby="ticket-panel-heading">
        <div className="panel-head">
          <div className="head-title">
            <h2 id="ticket-panel-heading">Maintenance tickets</h2>
            <InfoTip label="About the ticket counts">
              All clients and vehicle types: the client and type filters apply to Fleet status and Vehicles by client
              only.
            </InfoTip>
          </div>
          <span>{ticketsLink}</span>
        </div>
        {/* Always mounted, only its text changes, so screen readers announce it (W26-F-14). */}
        <p role="status" className="muted">
          {tickets.loading ? "Loading the ticket counts…" : ""}
        </p>
        {tickets.error && (
          <p role="alert" className="error">
            The ticket counts are unavailable right now.
          </p>
        )}
        {(tickets.data || tickets.error) && (
          <dl className="stats" aria-label="Ticket counts">
            <Count label="Open" value={countText(tickets.data?.open)} />
            <Count label="Unassigned" value={countText(tickets.data?.unassigned)} />
            <Count label="Near deadline" value={countText(tickets.data?.nearDeadline)} />
          </dl>
        )}
      </section>

      {alerts}

      <section className="panel dashboard" aria-labelledby="fleet-status-heading">
        <h2 id="fleet-status-heading">Fleet status</h2>
        {/* Always mounted, only its text changes, so screen readers announce it (W26-F-14). */}
        <p role="status" className="muted">
          {fleet.loading ? "Loading the fleet counts…" : ""}
        </p>
        {fleet.error && (
          <p role="alert" className="error">
            {dashboardErrorMessage(fleet.error)}
          </p>
        )}
        {shown && (
          <>
            <h3>By lifecycle state</h3>
            <dl className="stats" aria-label="Vehicles by lifecycle state">
              <Count label="Total" value={countText(counts?.total)} />
              {(counts?.byState ?? []).map((s) => (
                <Count key={s.state} label={stateLabel(s.state)} value={String(s.count)} />
              ))}
            </dl>
            <div className="stat-pair">
              <div>
                <h3>
                  <span className="label-row">
                    Active flag
                    <InfoTip label="About the active flag">
                      Shown apart from the lifecycle state: an inactive vehicle is never offered.
                    </InfoTip>
                  </span>
                </h3>
                <dl className="stats" aria-label="Vehicles by active flag">
                  <Count label="Active" value={countText(counts?.active)} />
                  <Count label="Inactive" value={countText(counts?.inactive)} />
                </dl>
              </div>
              <div>
                <h3>By type</h3>
                <dl className="stats" aria-label="Vehicles by type">
                  {counts ? (
                    typesShown(counts.byType, filter.type).map((t) => (
                      <Count key={t.type} label={typeLabel(t.type)} value={String(t.count)} />
                    ))
                  ) : (
                    <Count label="All types" value={countText(null)} />
                  )}
                </dl>
              </div>
            </div>
          </>
        )}
      </section>

      <section className="panel dashboard" aria-labelledby="clients-heading">
        <h2 id="clients-heading">Vehicles by client</h2>
        {fleet.error && <p className="muted">Unavailable: the fleet counts could not be read.</p>}
        {counts && (
          <>
            <p className={counts.shortages > 0 ? "error" : "ok"}>
              {shortageSummary(counts.shortages, counts.shortageThreshold, counts.filter.type !== null)}
            </p>
            <div className="table-wrap">
              <table aria-label="Vehicles by client">
                <thead>
                  <tr>
                    <th scope="col">Client</th>
                    <th scope="col">Vehicles</th>
                    <th scope="col">Available</th>
                    <th scope="col">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {counts.clients.map((c) => (
                    <tr key={c.id} className={c.shortage ? "shortage" : undefined}>
                      <th scope="row">{c.name}</th>
                      <td>{c.total}</td>
                      <td>{c.available}</td>
                      <td>
                        {c.shortage ? (
                          <span className="badge warn">Shortage</span>
                        ) : (
                          <span className="muted">No shortage</span>
                        )}
                      </td>
                    </tr>
                  ))}
                  {counts.unallocated !== null && (
                    <tr>
                      <th scope="row">Unallocated</th>
                      <td>{counts.unallocated}</td>
                      <td colSpan={2} className="muted">
                        Not allocated to a client
                      </td>
                    </tr>
                  )}
                  {counts.otherOrganizations !== null && counts.otherOrganizations > 0 && (
                    <tr>
                      <th scope="row">Other organizations</th>
                      <td>{counts.otherOrganizations}</td>
                      <td colSpan={2} className="muted">
                        Allocated to an organization that is not a client
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
            {clientSelected && (
              <p className="muted" data-testid="unallocated-note">
                Unallocated vehicles: {unallocatedText(counts.unallocated)}.
              </p>
            )}
          </>
        )}
      </section>
    </>
  );
}
