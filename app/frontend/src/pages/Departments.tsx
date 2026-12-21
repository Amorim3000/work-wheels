import { useEffect, useState, type FormEvent } from "react";
import { ListFilter, Pager, usePagedList } from "./paging";
import { api, ApiError } from "../api";
import { useBusy } from "../useBusy";

// WW-22: the client manager's departments and members (contracts/departments-api.md). The organization is always the
// caller's own; the backend never takes it from the request.

export interface Department {
  id: string;
  name: string;
  isDefault: boolean;
}

export interface Member {
  subject: string;
  name: string | null;
  email: string | null;
  departmentId: string | null;
  departmentName: string | null;
  roles: string[];
  status: string;
}

const REFUSALS: Record<string, string> = {
  DEPARTMENT_EXISTS: "A department with this name already exists.",
  VALIDATION_FAILED: "The name must have between 1 and 120 characters.",
  MEMBER_NOT_FOUND: "This person is not a member of your organization.",
  DEPARTMENT_NOT_FOUND: "This department does not exist in your organization.",
  TARGET_NOT_ALLOWED: "You cannot make this change (only the employee role of other people).",
  ACCOUNT_DEACTIVATED: "This account is deactivated and cannot be changed.",
  LAST_ROLE: "This would leave the person with no role. Deactivate the account instead.",
  LAST_CLIENT_MANAGER: "The organization must keep at least one active client manager.",
  ACTIVE_TRIP: "This person has a trip in progress; try again after it ends.",
  ACCESS_DENIED: "You are not allowed to do this.",
};

export function refusalText(code: string): string {
  return REFUSALS[code] ?? "The change could not be saved.";
}

/** The declarative placement body: the department and the employee role, nothing else (D-WW22-01). */
export function placementBody(departmentId: string, employee: boolean) {
  return { departmentId, roles: employee ? ["EMPLOYEE"] : [] };
}

type Result = { ok: boolean; text: string };
const failure = (e: unknown): Result => ({ ok: false, text: refusalText(e instanceof ApiError ? e.code : "ERROR") });
const placementFailure = (e: unknown): Result =>
  e instanceof ApiError && e.code === "VALIDATION_FAILED"
    ? { ok: false, text: "Select a valid department." }
    : failure(e);

function Message({ result }: { result: Result | null }) {
  if (!result) return null;
  return (
    <p role={result.ok ? "status" : "alert"} className={result.ok ? "ok" : "error"}>
      {result.text}
    </p>
  );
}

const label = (m: Member) => m.name ?? m.email ?? m.subject;

/** `part` picks the departments list (with its create form), the members list, or both (the default). */
export function DepartmentsPanel({
  onChanged,
  part = "both",
}: {
  onChanged?: () => void;
  part?: "departments" | "members" | "both";
}) {
  const [departments, setDepartments] = useState<Department[] | null>(null);
  const [members, setMembers] = useState<Member[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  // WW-302: a large organization's members are shown 25 at a time; the filter also matches the account id.
  const list = usePagedList(members ?? [], (m) => `${label(m)} ${m.email ?? ""} ${m.subject}`);

  const reload = () => {
    // The departments page needs no member list, and the departments of a members page only fill the placement menus.
    const noMembers = Promise.resolve<Member[]>([]);
    Promise.all([
      api<Department[]>("/api/v1/departments"),
      part === "departments" ? noMembers : api<Member[]>("/api/v1/memberships"),
    ])
      .then(([d, m]) => {
        setDepartments(d);
        setMembers(m);
        setError(null);
      })
      .catch((e) => setError(refusalText(e instanceof ApiError ? e.code : "ERROR")));
  };
  useEffect(reload, []);
  const saved = () => {
    reload();
    onChanged?.();
  };

  return (
    <>
      {part !== "members" && (
        <section className="panel departments" aria-label="Departments">
          <h2>Departments</h2>
          {error && (
            <p role="alert" className="error">
              {error}
            </p>
          )}
          {!departments && !error && <p className="muted">Loading departments…</p>}
          <ul className="chip-list">
            {departments?.map((d) => (
              <li key={d.id}>
                {d.name} {d.isDefault && <span className="muted">(default)</span>}
              </li>
            ))}
          </ul>
          <CreateDepartment onCreated={saved} />
        </section>
      )}
      {part !== "departments" && (
        <section className="panel members" aria-label="Members">
          <h2 className={part === "members" ? "sr-only" : undefined}>Members</h2>
          {part === "members" && error && (
            <p role="alert" className="error">
              {error}
            </p>
          )}
          {!members && !error && <p className="muted">Loading members…</p>}
          {members && members.length > 0 && (
            <ListFilter label="Filter by name or e-mail" value={list.query} onChange={list.setQuery} />
          )}
          {members && members.length > 0 && list.matching === 0 && (
            <p className="muted">No member matches this name or e-mail.</p>
          )}
          {/* Five columns with a form in each row are wider than a phone: below 520 px each member is a labelled card
            (WW-302, the .stack-table pattern of WW-243); the explicit roles keep the table semantics display:block drops. */}
          <div className="table-wrap">
            <table className="stack-table" role="table">
              <thead role="rowgroup">
                <tr role="row">
                  <th scope="col" role="columnheader">
                    Name
                  </th>
                  <th scope="col" role="columnheader">
                    E-mail
                  </th>
                  <th scope="col" role="columnheader">
                    Roles
                  </th>
                  <th scope="col" role="columnheader">
                    Status
                  </th>
                  <th scope="col" role="columnheader">
                    Department and employee role
                  </th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                {list.rows.map((m) => (
                  <tr key={m.subject} role="row">
                    <th scope="row" role="rowheader" className="stack-title">
                      {label(m)}
                    </th>
                    <td role="cell" data-label="E-mail">
                      {m.email ?? ""}
                    </td>
                    <td role="cell" data-label="Roles">
                      {m.roles.join(", ")}
                    </td>
                    <td role="cell" data-label="Status">
                      {m.status.toLowerCase()}
                    </td>
                    <td role="cell" className="stack-actions">
                      <Placement member={m} departments={departments ?? []} onSaved={saved} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager
            label="Member pages"
            page={list.page}
            pages={list.pages}
            total={list.matching}
            noun="members"
            onChange={list.setPage}
          />
        </section>
      )}
    </>
  );
}

function CreateDepartment({ onCreated }: { onCreated: () => void }) {
  const [name, setName] = useState("");
  const [result, setResult] = useState<Result | null>(null);
  const [busy, run] = useBusy();
  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(create);
  }
  async function create() {
    setResult(null);
    try {
      const created = await api<Department>("/api/v1/departments", { method: "POST", body: { name } });
      setName("");
      setResult({ ok: true, text: `Department ${created.name} created.` });
      onCreated();
    } catch (e) {
      setResult(failure(e));
    }
  }
  return (
    <form onSubmit={submit} aria-label="Create a department">
      <label>
        New department
        <input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} required />
      </label>
      <button aria-disabled={busy}>Create</button>
      <Message result={result} />
    </form>
  );
}

function Placement({
  member,
  departments,
  onSaved,
}: {
  member: Member;
  departments: Department[];
  onSaved: () => void;
}) {
  const [departmentId, setDepartmentId] = useState(member.departmentId ?? "");
  const [employee, setEmployee] = useState(member.roles.includes("EMPLOYEE"));
  const [result, setResult] = useState<Result | null>(null);
  const deactivated = member.status !== "ACTIVE";
  const [busy, run] = useBusy();
  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(save);
  }
  async function save() {
    setResult(null);
    if (!departmentId) {
      setResult({ ok: false, text: "Select a department." });
      return;
    }
    try {
      await api(`/api/v1/memberships/${encodeURIComponent(member.subject)}`, {
        method: "PUT",
        body: placementBody(departmentId, employee),
      });
      setResult({ ok: true, text: "Saved." });
      onSaved();
    } catch (e) {
      setResult(placementFailure(e));
    }
  }
  return (
    <form onSubmit={submit} aria-label={`Placement of ${label(member)}`}>
      <label>
        Department
        <select value={departmentId} onChange={(e) => setDepartmentId(e.target.value)} disabled={deactivated}>
          <option value="">Select a department…</option>
          {departments.map((d) => (
            <option key={d.id} value={d.id}>
              {d.name}
            </option>
          ))}
        </select>
      </label>
      <label>
        <input
          type="checkbox"
          checked={employee}
          onChange={(e) => setEmployee(e.target.checked)}
          disabled={deactivated}
        />
        Employee
      </label>
      <button disabled={deactivated} aria-disabled={busy}>
        Save
      </button>
      <Message result={result} />
    </form>
  );
}
