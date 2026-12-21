import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { useSession } from "../auth/session";
import { AccountsPanel, RoleTargetsPanel } from "./Accounts";
import { AllocationPanel } from "./Allocation";
import { AvailabilityTargetPanel } from "./availabilityTarget";
import { Bookings, type BookingPrefill } from "./Bookings";
import { Availability } from "./Availability";
import { Trips } from "./Trips";
import { useBusy } from "../useBusy";
import { DepartmentsPanel } from "./Departments";
import { DepartmentUsagePanel } from "./DepartmentUsage";
import { BusinessKpisPanel } from "./BusinessKpis";
import { useNav } from "../nav";
import { SectionedArea } from "./Sections";
import { VehicleInventory, type Vehicle } from "./Vehicles";
import { HubsPanel } from "./Hubs";
import { RulesOfUsePanel } from "./RulesOfUse";
import { FleetDashboard } from "./Dashboard";
import { VehicleAlertsPanel } from "./VehicleAlerts";
import { isPlainClick } from "../links";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { MaintenanceTickets } from "./Tickets";
import { MyTickets } from "./MyTickets";
import { FaultReportForm } from "./FaultReport";
import { MyMobility } from "./MyMobility";
import { Bike, Building2, Gauge, Users, Wrench } from "lucide-react";

interface Org {
  id: string;
  name: string;
  kind: string;
  defaultDepartmentId: string;
}
type Demo = Record<string, string | number>;

function useDemo(path: string) {
  const [data, setData] = useState<Demo | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<Demo>(path)
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.code : "NETWORK_ERROR"));
  }, [path]);
  return { data, error };
}

function Stats({ path, title }: { path: string; title: string }) {
  const { data, error } = useDemo(path);
  return (
    <section className="panel" aria-label={title}>
      <h2>{title}</h2>
      {error && (
        <p role="alert" className="error">
          Unavailable ({error})
        </p>
      )}
      {data && (
        <dl className="stats">
          {Object.entries(data)
            .filter(([k]) => k !== "dataSource")
            .map(([k, v]) => (
              <div key={k}>
                <dt>{k.replace(/([A-Z])/g, " $1").toLowerCase()}</dt>
                <dd>{v}</dd>
              </div>
            ))}
        </dl>
      )}
      {data && (
        <p className="muted">
          Data source: {String(data.dataSource)}. Booking and telemetry features are not part of this milestone.
        </p>
      )}
    </section>
  );
}

/** Who may invite whom (the backend's MembershipPolicy decides; this only avoids offering what it would refuse). */
const INVITES: [role: string, inviters: string[]][] = [
  ["FLEET_MANAGER", ["ROLE_ADMIN"]],
  ["CLIENT_MANAGER", ["ROLE_ADMIN", "ROLE_FLEET_MANAGER"]],
  ["TECHNICIAN", ["ROLE_FLEET_MANAGER"]],
  ["EMPLOYEE", ["ROLE_CLIENT_MANAGER"]],
];

/** Offers the union of what every role of the signed-in person may invite, in whichever area it is shown. */
function InviteForm({
  orgs,
  initialOrganizationId = "",
  onInvited,
}: {
  orgs: Org[];
  initialOrganizationId?: string;
  onInvited?: () => void;
}) {
  const { hasRole } = useSession();
  const roles = INVITES.filter(([, inviters]) => hasRole(...inviters)).map(([role]) => role);
  const [busy, run] = useBusy();
  const [email, setEmail] = useState("");
  const [name, setName] = useState("");
  const [picked, setRole] = useState("");
  // The session can be read again while the form is open: a role that is no longer allowed is never kept.
  const role = roles.includes(picked) ? picked : roles[0];
  const [organizationId, setOrganizationId] = useState(initialOrganizationId);
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  const needsOrg = role === "CLIENT_MANAGER";

  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(invite);
  }

  async function invite() {
    setResult(null);
    try {
      await api("/api/v1/invitations", {
        method: "POST",
        body: { email, name, role, organizationId: needsOrg ? organizationId : undefined },
      });
      setResult({ ok: true, text: `Invitation sent to ${email}.` });
      setEmail("");
      setName("");
      onInvited?.();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : "ERROR";
      setResult({
        ok: false,
        text:
          (
            {
              IDENTITY_EXISTS: "An account with this email already exists.",
              INVITATION_PENDING: "There is already a pending invitation for this email.",
              INVALID_REQUEST: "Check the form: a valid email, a name and a target organization are required.",
              ACCESS_DENIED: "You are not allowed to invite this role.",
              MAIL_UNAVAILABLE:
                "The invitation email could not be sent, so the invitation was not created. Try again later.",
            } as Record<string, string>
          )[code] ?? "The invitation could not be sent.",
      });
    }
  }

  if (!role) return null;
  return (
    <form className="panel" onSubmit={submit} aria-label="Invite a user">
      <h2>Invite a user</h2>
      <label>
        Full name
        <input value={name} onChange={(e) => setName(e.target.value)} required />
      </label>
      <label>
        Email
        <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
      </label>
      {roles.length > 1 && (
        <label>
          Role
          <select value={role} onChange={(e) => setRole(e.target.value)}>
            {roles.map((r) => (
              <option key={r}>{r}</option>
            ))}
          </select>
        </label>
      )}
      {needsOrg && (
        <label>
          Organization
          <select value={organizationId} onChange={(e) => setOrganizationId(e.target.value)} required>
            <option value="">Select…</option>
            {orgs
              .filter((o) => o.kind === "CLIENT")
              .map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
          </select>
        </label>
      )}
      {result && (
        <p role={result.ok ? "status" : "alert"} className={result.ok ? "ok" : "error"}>
          {result.text}
        </p>
      )}
      <button aria-disabled={busy}>Send invitation</button>
    </form>
  );
}

function CreateOrg({ onCreated }: { onCreated: (organization: Org) => void }) {
  const [name, setName] = useState("");
  const [msg, setMsg] = useState<string | null>(null);
  async function submit(event: FormEvent) {
    event.preventDefault();
    setMsg(null);
    try {
      const created = await api<Org>("/api/v1/organizations", { method: "POST", body: { name } });
      setName("");
      onCreated(created);
      setMsg("Organization created.");
    } catch (e) {
      setMsg(
        e instanceof ApiError && e.code === "ORGANIZATION_EXISTS"
          ? "An organization with this name already exists."
          : "The organization could not be created.",
      );
    }
  }
  return (
    <form className="panel" onSubmit={submit} aria-label="Create organization">
      <h2>Create a client organization</h2>
      <label>
        Name
        <input value={name} onChange={(e) => setName(e.target.value)} required />
      </label>
      {msg && <p role="status">{msg}</p>}
      <button>Create</button>
    </form>
  );
}

function Orgs({ orgs, error }: { orgs: Org[]; error: string | null }) {
  return (
    <section className="panel" aria-label="Organizations">
      <h2>Organizations</h2>
      {error ? (
        <p role="alert" className="error">
          Unavailable ({error})
        </p>
      ) : orgs.length === 0 ? (
        <p className="muted">No organizations yet.</p>
      ) : (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Kind</th>
              </tr>
            </thead>
            <tbody>
              {orgs.map((o) => (
                <tr key={o.id}>
                  <td>{o.name}</td>
                  <td>
                    <span className="badge">{o.kind.charAt(0) + o.kind.slice(1).toLowerCase()}</span>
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

/** The organizations, and the error code when they could not be read: a failed read is never an empty list (ADR 0013). */
function useOrgs() {
  const [orgs, setOrgs] = useState<Org[]>([]);
  const [error, setError] = useState<string | null>(null);
  const reload = () => {
    api<Org[]>("/api/v1/organizations")
      .then((list) => {
        setOrgs(list);
        setError(null);
      })
      .catch((e) => {
        setOrgs([]);
        setError(e instanceof ApiError ? e.code : "NETWORK_ERROR");
      });
  };
  useEffect(reload, []);
  return { orgs, error, reload };
}

/** A link inside an area: client-side like the primary navigation, but a plain link when opened in a new tab. */
function SectionLink({ to, current, children }: { to: string; current: boolean; children: string }) {
  return (
    <a
      href={to}
      aria-current={current ? "page" : undefined}
      onClick={(e) => {
        if (!isPlainClick(e)) return;
        e.preventDefault();
        window.history.pushState({}, "", to);
        window.dispatchEvent(new PopStateEvent("popstate"));
      }}
    >
      {children}
    </a>
  );
}

/**
 * Real counts of the fleet (vehicles and client organizations) and shortcuts to the other sections. The Overview only
 * reads: every form lives in its own section, so nothing is entered in two places.
 */
function FleetOverview({ orgs, orgsError }: { orgs: Org[]; orgsError: string | null }) {
  const { go } = useNav();
  const [vehicles, setVehicles] = useState<Vehicle[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<Vehicle[]>("/api/v1/vehicles")
      .then(setVehicles)
      .catch((e) => setError(e instanceof ApiError ? e.code : "NETWORK_ERROR"));
  }, []);
  const count = (state: string) => vehicles?.filter((v) => v.state === state).length ?? 0;
  const tiles = vehicles && [
    ["Vehicles", vehicles.length],
    ["Available", count("AVAILABLE")],
    ["Inactive", vehicles.filter((v) => !v.active).length],
    ["In maintenance", count("MAINTENANCE")],
    ["Client organizations", orgsError ? "Unavailable" : orgs.filter((o) => o.kind === "CLIENT").length],
  ];
  return (
    <>
      <section className="panel" aria-label="Fleet summary">
        <h2>Summary</h2>
        {error && (
          <p role="alert" className="error">
            Unavailable ({error})
          </p>
        )}
        {tiles && (
          <dl className="stats">
            {tiles.map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{v}</dd>
              </div>
            ))}
          </dl>
        )}
      </section>
      <section className="panel" aria-label="Quick actions">
        <h2>Quick actions</h2>
        <div className="actions">
          <button onClick={() => go("/app/fleet/vehicles")}>Manage vehicles</button>
          <button className="secondary" onClick={() => go("/app/fleet/tickets")}>
            Maintenance tickets
          </button>
          <button className="secondary" onClick={() => go("/app/fleet/organizations")}>
            Add an organization
          </button>
          <button className="secondary" onClick={() => go("/app/fleet/people")}>
            Invite a user
          </button>
        </div>
      </section>
    </>
  );
}

function FleetRoleTargets() {
  const { hasRole } = useSession();
  return hasRole("ROLE_ADMIN") ? null : <RoleTargetsPanel />;
}

export function FleetArea() {
  const { go } = useNav();
  const { orgs, error: orgsError, reload } = useOrgs();
  // While a vehicle save is in flight the side menu is held: leaving the section would drop its answer.
  const [saving, setSaving] = useState(false);
  // The organization being set up (created, allocated to): kept across the sections that act on it.
  const [chosen, setChosen] = useState("");
  const created = (organization: Org) => {
    setChosen(organization.id);
    reload();
  };
  return (
    <SectionedArea
      locked={saving}
      base="/app/fleet"
      title="Fleet operations"
      navLabel="Fleet sections"
      sections={[
        {
          slug: "",
          label: "Overview",
          summary: "The state of the fleet at a glance.",
          icon: Gauge,
          element: (
            <div className="overview-grid">
              <FleetDashboard
                ticketsLink={
                  <SectionLink to="/app/fleet/tickets" current={false}>
                    View the ticket list
                  </SectionLink>
                }
              />
              <VehicleAlertsPanel />
              <TechnicalMetricsPanel />
              <FleetOverview orgs={orgs} orgsError={orgsError} />
            </div>
          ),
        },
        {
          slug: "vehicles",
          label: "Vehicles",
          summary: "Register, edit and list the vehicles of the fleet.",
          icon: Bike,
          element: <VehicleInventory canManage orgs={orgs} orgsError={orgsError} onSavingChange={setSaving} />,
        },
        {
          slug: "tickets",
          label: "Maintenance",
          summary: "Open maintenance tickets and assign them to technicians.",
          icon: Wrench,
          element: <MaintenanceTickets />,
        },
        {
          slug: "organizations",
          label: "Organizations",
          summary: "The client organizations and hubs the fleet serves.",
          icon: Building2,
          element: (
            <>
              <div className="split">
                <Orgs orgs={orgs} error={orgsError} />
                <CreateOrg onCreated={created} />
              </div>
              <AllocationPanel
                orgs={orgs}
                selected={chosen}
                onSelect={setChosen}
                onInvite={(id) => {
                  setChosen(id);
                  go("/app/fleet/people");
                }}
                onHubs={(id) => {
                  setChosen(id);
                  go("/app/fleet/organizations");
                }}
                onSavingChange={setSaving}
              />
              <AvailabilityTargetPanel orgs={orgs} selected={chosen} />
              <HubsPanel key={`hubs-${chosen}`} orgs={orgs} initialOrganizationId={chosen} />
            </>
          ),
        },
        {
          slug: "people",
          label: "People",
          summary: "Invite Client Managers and Technicians. They receive an email to create their account.",
          icon: Users,
          element: (
            <>
              <InviteForm key={`invite-${chosen}`} orgs={orgs} initialOrganizationId={chosen} />
              {/* An administrator who is also a fleet manager does this from the account list. */}
              <FleetRoleTargets />
            </>
          ),
        },
      ]}
    />
  );
}
/** The title of an area that is one page (no side menu): what it is for, in one line. */
function AreaHeader({ title, summary, narrow = false }: { title: string; summary: string; narrow?: boolean }) {
  return (
    <header className={narrow ? "section-head area-narrow" : "section-head"}>
      <h1>{title}</h1>
      <p className="muted">{summary}</p>
    </header>
  );
}

export function ClientArea() {
  const { me } = useSession();
  const { orgs, error } = useOrgs();
  const [departmentChanges, setDepartmentChanges] = useState(0);
  // Figures first, then the settings the Client Manager changes, then the reference lists.
  return (
    <>
      <AreaHeader
        title="Client organization"
        summary={`Usage, departments, quotas and rules of use${me?.organization.name ? ` for ${me.organization.name}` : ""}.`}
      />
      <Stats path="/api/v1/demo/client" title="Organization overview" />
      <BusinessKpisPanel />
      <DepartmentUsagePanel reloadKey={departmentChanges} />
      <DepartmentsPanel onChanged={() => setDepartmentChanges((n) => n + 1)} />
      <RulesOfUsePanel reloadKey={departmentChanges} />
      <div className="split">
        <InviteForm orgs={orgs} />
        <Orgs orgs={orgs} error={error} />
      </div>
      <VehicleInventory orgs={orgs} />
      <TechnicalMetricsPanel />
    </>
  );
}
export function EmployeeArea() {
  const [prefill, setPrefill] = useState<BookingPrefill | null>(null);
  return (
    <>
      <AreaHeader
        narrow
        title="My mobility"
        summary="Find and book a vehicle, start and end your trips, and report a fault."
      />
      <MyMobility />
      <Availability onBook={setPrefill} />
      <Bookings prefill={prefill} />
      <Trips />
      <FaultReportForm />
    </>
  );
}
export const TechnicianArea = () => (
  <>
    <AreaHeader narrow title="Field service" summary="The maintenance and relocation tickets assigned to you." />
    <MyTickets />
  </>
);
export function AdminArea() {
  const { me } = useSession();
  const [invitations, setInvitations] = useState(0);
  return (
    <>
      <AreaHeader
        title="Platform administration"
        summary={`Signed in as ${me?.name ?? ""}. The administrator provisions Fleet Managers and Client Managers and operates the platform; business data stays with the business roles.`}
      />
      {/* WW-86 AC6 / WW-117: platform health (and the technical metrics) without a route to /actuator. */}
      <TechnicalMetricsPanel />
      <AccountsPanel reloadKey={invitations} />
      <AdminInvite onInvited={() => setInvitations((n) => n + 1)} />
    </>
  );
}

// Its own component, so that only the invitation form is drawn again when the organization list arrives.
function AdminInvite({ onInvited }: { onInvited: () => void }) {
  const { orgs } = useOrgs();
  return <InviteForm orgs={orgs} onInvited={onInvited} />;
}
