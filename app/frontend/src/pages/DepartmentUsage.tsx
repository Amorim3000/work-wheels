import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { InfoTip } from "../InfoTip";
import { addDays, hours, periodText, presetRange, PRESETS, type Preset, type Range } from "./departmentUsageFormat";

// WW-24: department usage against quota, read-only. An unavailable section has no numbers: zero is only ever shown when
// the source answered and found nothing.

export type QuotaState = "BELOW" | "FULL" | "OVER" | "NO_CAPACITY";

export interface CurrentRow {
  departmentId: string;
  name: string;
  usage: number;
  effectiveQuota: number;
  configuredQuota: number;
  percentage: number | null;
  state: QuotaState;
}

export interface HistoricalRow {
  departmentId: string;
  name: string;
  vehicleSeconds: number;
  completedTrips: number;
}

export interface DepartmentUsage {
  asOf: string;
  current: { available: boolean; departments?: CurrentRow[] };
  historical: { available: boolean; departments?: HistoricalRow[] };
}

// The icon repeats the text for the eye only; the state is never told by colour alone.
const STATES: Record<QuotaState, { icon: string; text: string; badge: string }> = {
  BELOW: { icon: "✓", text: "Below quota", badge: "badge" },
  FULL: { icon: "!", text: "Full quota", badge: "badge state-maintenance" },
  OVER: { icon: "‼", text: "Over quota", badge: "badge state-maintenance" },
  NO_CAPACITY: { icon: "–", text: "No capacity", badge: "badge" },
};

const UNAVAILABLE = "Unavailable — try again later.";

function CurrentSection({ rows }: { rows: CurrentRow[] }) {
  if (rows.length === 0) return <p className="muted">No departments yet.</p>;
  return (
    // A wide table scrolls on a narrow screen, so the keyboard must be able to reach it.
    <div className="table-wrap" tabIndex={0} role="group" aria-label="Current usage by department">
      <table className="table">
        <thead>
          <tr>
            <th scope="col">Department</th>
            <th scope="col">Usage / quota</th>
            <th scope="col">Share of quota</th>
            <th scope="col">State</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.departmentId}>
              <th scope="row">{row.name}</th>
              <td>
                {row.usage} / {row.effectiveQuota}
                {row.configuredQuota !== row.effectiveQuota && (
                  <span className="muted"> (configured {row.configuredQuota})</span>
                )}
              </td>
              <td>
                {row.percentage === null ? (
                  <span aria-label="No percentage">—</span>
                ) : (
                  <>
                    <progress
                      aria-label={`${row.name} quota in use`}
                      max={row.effectiveQuota}
                      value={Math.min(row.usage, row.effectiveQuota)}
                    />{" "}
                    {row.percentage} %
                  </>
                )}
              </td>
              <td>
                <span className={STATES[row.state].badge}>
                  <span aria-hidden="true">{STATES[row.state].icon} </span>
                  {STATES[row.state].text}
                </span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function HistoricalSection({ rows }: { rows: HistoricalRow[] }) {
  if (rows.length === 0) return <p className="muted">No departments yet.</p>;
  return (
    // A wide table scrolls on a narrow screen, so the keyboard must be able to reach it.
    <div className="table-wrap" tabIndex={0} role="group" aria-label="Usage in the period by department">
      <table className="table">
        <thead>
          <tr>
            <th scope="col">Department</th>
            <th scope="col">Vehicle-hours</th>
            <th scope="col">Completed trips</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.departmentId}>
              <th scope="row">{row.name}</th>
              <td>{hours(row.vehicleSeconds)}</td>
              <td>{row.completedTrips}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** reloadKey changes when departments do, so the figures are read again for the period on screen. */
export function DepartmentUsagePanel({ reloadKey = 0 }: { reloadKey?: number }) {
  const [preset, setPreset] = useState<Preset>("LAST_MONTH");
  const [range, setRange] = useState<Range>(() => presetRange("LAST_MONTH", new Date()));
  // Custom dates are both days included, as a person writes them; applied only on submit.
  const [first, setFirst] = useState("");
  const [last, setLast] = useState("");
  // The last answer and the period it answers: the history is only shown under that period.
  const [data, setData] = useState<(DepartmentUsage & { range: Range }) | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true; // a slower answer for an earlier period is dropped
    setError(null);
    api<DepartmentUsage>(`/api/v1/department-usage?from=${range.from}&to=${range.to}`)
      .then((answer) => {
        if (!current) return;
        setData({ ...answer, range });
      })
      .catch((e) => {
        if (!current) return;
        // The current usage does not depend on the period, so the last one read stays (FR-010).
        setError(
          e instanceof ApiError && e.code === "VALIDATION_FAILED"
            ? `The period is not valid: ${e.fields.map((f) => `${f.field} ${f.message}`).join(", ")}.`
            : UNAVAILABLE,
        );
      });
    return () => {
      current = false;
    };
  }, [range, reloadKey]);

  const history = data?.range === range ? data.historical : null;

  const choose = (next: Preset) => {
    setPreset(next);
    if (next !== "CUSTOM") setRange(presetRange(next, new Date()));
  };

  const apply = (event: FormEvent) => {
    event.preventDefault();
    setRange({ from: first, to: addDays(last, 1) });
  };

  return (
    <section className="panel usage" aria-label="Department usage">
      <h2>Department usage</h2>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {!error && !data && <p className="muted">Loading…</p>}

      <div className="usage-grid">
        <div>
          <div className="subhead">
            <h3>Current quota usage</h3>
            {data && (
              <p className="muted">
                As of {new Date(data.asOf).toLocaleString("en-GB", { timeZone: "Europe/Lisbon" })}
              </p>
            )}
          </div>
          {data &&
            (data.current.available ? (
              <CurrentSection rows={data.current.departments ?? []} />
            ) : (
              <p role="status">{UNAVAILABLE}</p>
            ))}
        </div>

        <div>
          <div className="subhead">
            <h3>
              <span className="label-row">
                Historical usage{" "}
                <InfoTip label="About historical usage">Recovered (unreturned) trips are not included.</InfoTip>
              </span>
            </h3>
            <div className="period-bar">
              <label>
                Period
                <select value={preset} onChange={(e) => choose(e.target.value as Preset)}>
                  {PRESETS.map(([value, text]) => (
                    <option key={value} value={value}>
                      {text}
                    </option>
                  ))}
                </select>
              </label>
              <p>{periodText(range)}</p>
            </div>
          </div>
          {preset === "CUSTOM" && (
            <form onSubmit={apply} aria-label="Custom period" className="custom-period">
              <label>
                First day
                <input type="date" value={first} onChange={(e) => setFirst(e.target.value)} required />
              </label>
              <label>
                Last day
                <input type="date" value={last} min={first} onChange={(e) => setLast(e.target.value)} required />
              </label>
              <button>Show period</button>
            </form>
          )}
          {!history && !error && data && <p className="muted">Loading…</p>}
          {history &&
            (history.available ? (
              <HistoricalSection rows={history.departments ?? []} />
            ) : (
              <p role="status">{UNAVAILABLE}</p>
            ))}
        </div>
      </div>
    </section>
  );
}
