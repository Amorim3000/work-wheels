import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { InfoTip } from "../InfoTip";
import { categoryLabel } from "./ticketFormat";

type Category = { category: string; blocking: boolean };
type Report = {
  ticketId: string;
  vehicleIdentifier: string;
  faultCategory: string;
  blocking: boolean;
  outcome: "CREATED" | "EXISTING" | "ESCALATED";
};

export const MAX_NOTE = 1000;

/** What the employee is told when a report is refused (WW-32). */
export function reportErrorMessage(code: string | undefined): string {
  switch (code) {
    case "VEHICLE_NOT_FOUND":
      return "No vehicle of your organization has that identifier. Check the code on the vehicle.";
    case "VEHICLE_RETIRED":
      return "That vehicle is no longer in service.";
    case "VALIDATION_FAILED":
      return "Check the vehicle identifier, the fault and the note.";
    default:
      return "The fault could not be reported. Try again.";
  }
}

/** The confirmation of a report (AC1); a repeat says the fault is already known (AC5). */
export function reportConfirmation(report: Report): string {
  const reference = `Ticket ${report.ticketId}, vehicle ${report.vehicleIdentifier}.`;
  if (report.outcome === "CREATED") {
    return report.blocking
      ? `Fault reported. The vehicle is taken out of service for repair. ${reference}`
      : `Fault reported. ${reference}`;
  }
  return `This fault was already reported and is being handled. ${reference}`;
}

/** WW-32: an employee reports a fault on a vehicle of their organization. */
export function FaultReportForm() {
  const [categories, setCategories] = useState<Category[]>([]);
  const [categoriesFailed, setCategoriesFailed] = useState(false);
  const [vehicle, setVehicle] = useState("");
  const [category, setCategory] = useState("");
  const [note, setNote] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState<{ text: string; failed: boolean } | null>(null);

  useEffect(() => {
    api<Category[]>("/api/v1/fault-reports/categories")
      .then(setCategories)
      .catch(() => setCategoriesFailed(true));
  }, []);

  const selected = categories.find((c) => c.category === category);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (submitting) return;
    setMessage(null);
    if (!vehicle.trim() || !category) {
      setMessage({ text: "Enter the vehicle identifier and choose what is wrong.", failed: true });
      return;
    }
    setSubmitting(true);
    try {
      const report = await api<Report>("/api/v1/fault-reports", {
        method: "POST",
        body: { vehicleIdentifier: vehicle.trim(), faultCategory: category, note: note.trim() || null },
      });
      setMessage({ text: reportConfirmation(report), failed: false });
      setNote("");
    } catch (e) {
      setMessage({ text: reportErrorMessage(e instanceof ApiError ? e.code : undefined), failed: true });
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <form onSubmit={submit} aria-label="Report a fault" className="panel fault-form">
      <div className="form-grid">
        <div className="field">
          <div className="label-row">
            <label htmlFor="fault-vehicle">Vehicle identifier</label>
            <InfoTip id="vehicle-hint" label="About the vehicle identifier">
              The code printed on the vehicle, for example bike-001.
            </InfoTip>
          </div>
          <input
            id="fault-vehicle"
            value={vehicle}
            onChange={(e) => setVehicle(e.target.value)}
            autoComplete="off"
            aria-describedby="vehicle-hint"
            required
          />
        </div>
        <label>
          What is wrong
          <select value={category} onChange={(e) => setCategory(e.target.value)} required>
            <option value="">Choose a fault</option>
            {categories.map((c) => (
              <option key={c.category} value={c.category}>
                {c.category === "UNKNOWN" ? "Something else" : categoryLabel(c.category)}
              </option>
            ))}
          </select>
        </label>
      </div>
      {selected && (
        <p className={selected.blocking ? "callout warn" : "callout"} role="note">
          {selected.blocking
            ? "This fault is unsafe: the vehicle will be taken out of service. A trip in progress is not interrupted."
            : "This fault is not unsafe: the vehicle stays available while it waits for repair."}
        </p>
      )}
      <label>
        Note (optional)
        <textarea value={note} onChange={(e) => setNote(e.target.value)} rows={3} maxLength={MAX_NOTE} />
      </label>
      {categoriesFailed && (
        <p role="alert" className="error">
          The fault list could not be loaded. Reload the page to try again.
        </p>
      )}
      {message && (
        <p role={message.failed ? "alert" : "status"} className={message.failed ? "error" : "ok"}>
          {message.text}
        </p>
      )}
      <button type="submit" disabled={submitting || categoriesFailed}>
        {submitting ? "Reporting…" : "Report fault"}
      </button>
    </form>
  );
}
