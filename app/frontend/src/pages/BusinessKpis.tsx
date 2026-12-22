import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { addDays, periodText, presetRange, PRESETS, type Preset, type Range } from "./departmentUsageFormat";
import {
  inputsText,
  targetText,
  valueText,
  type BusinessKpis,
  type Kpi,
  type AvailabilityKpi,
} from "./businessKpiFormat";

// WW-90: four business KPIs of the manager's organization for a period. An unavailable KPI says why and has no number.

type Name = "utilization" | "availability" | "uses" | "repair";

function Tile({
  title,
  name,
  kpi,
  children,
}: {
  title: string;
  name: Name;
  kpi: Kpi | AvailabilityKpi;
  children?: React.ReactNode;
}) {
  const inputs = inputsText(name, kpi);
  return (
    <li>
      <h3>{title}</h3>
      <p className={kpi.available ? "kpi-value" : "muted"} role={kpi.available ? undefined : "status"}>
        {valueText(name, kpi)}
      </p>
      {inputs && <p className="muted">{inputs}</p>}
      {children}
    </li>
  );
}

export function BusinessKpisPanel() {
  const [preset, setPreset] = useState<Preset>("LAST_MONTH");
  const [range, setRange] = useState<Range>(() => presetRange("LAST_MONTH", new Date()));
  const [first, setFirst] = useState("");
  const [last, setLast] = useState("");
  const [data, setData] = useState<(BusinessKpis & { range: Range }) | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true; // a slower answer for an earlier period is dropped
    setError(null);
    api<BusinessKpis>(`/api/v1/business-kpis?from=${range.from}&to=${range.to}`)
      .then((answer) => {
        if (current) setData({ ...answer, range });
      })
      .catch((e) => {
        if (!current) return;
        setError(
          e instanceof ApiError && e.code === "VALIDATION_FAILED"
            ? `The period is not valid: ${e.fields.map((f) => `${f.field} ${f.message}`).join(", ")}.`
            : "Unavailable — try again later.",
        );
      });
    return () => {
      current = false;
    };
  }, [range]);

  const shown = data?.range === range ? data : null;

  const choose = (next: Preset) => {
    setPreset(next);
    if (next !== "CUSTOM") setRange(presetRange(next, new Date()));
  };

  const apply = (event: FormEvent) => {
    event.preventDefault();
    setRange({ from: first, to: addDays(last, 1) });
  };

  return (
    <section className="panel kpis" aria-labelledby="business-kpis-title">
      <div className="panel-head">
        <h2 id="business-kpis-title">Business KPIs</h2>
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
        <form onSubmit={apply} aria-label="Custom KPI period" className="custom-period">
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
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {!error && !shown && <p className="muted">Loading…</p>}
      {shown && (
        <ul className="kpi-strip" aria-label="Business KPIs for the period">
          <Tile title="Utilization" name="utilization" kpi={shown.utilization} />
          <Tile title="Availability" name="availability" kpi={shown.availability}>
            <p className="muted">{targetText(shown.availability)}</p>
          </Tile>
          <Tile title="Uses per active vehicle per day" name="uses" kpi={shown.usesPerVehicleDay} />
          <Tile title="Mean time to repair" name="repair" kpi={shown.meanTimeToRepair} />
        </ul>
      )}
    </section>
  );
}
