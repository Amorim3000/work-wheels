import { useEffect, useState } from "react";
import { api, ApiError } from "../api";
import { useSession } from "../auth/session";
import { RoleTargetsPanel } from "./Accounts";
import { AllocationPanel } from "./Allocation";
import { AvailabilityTargetPanel } from "./availabilityTarget";
import { useNav } from "../nav";
import { SectionedArea } from "./Sections";
import { VehicleInventory, type Vehicle } from "./Vehicles";
import { HubsPanel } from "./Hubs";
import { FleetDashboard } from "./Dashboard";
import { VehicleAlertsPanel } from "./VehicleAlerts";
import { isPlainClick } from "../links";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { MaintenanceTickets } from "./Tickets";
import { CreateOrg, InviteForm, Orgs, useOrgs, type Org } from "./shared";
import { Bike, Building2, Gauge, Users, Wrench } from "lucide-react";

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
