import { useState } from "react";
import { useSession } from "../auth/session";
import { RoleTargetsPanel } from "./Accounts";
import { AllocationPanel } from "./Allocation";
import { AvailabilityTargetPanel } from "./availabilityTarget";
import { useNav } from "../nav";
import { SectionedArea } from "./Sections";
import { VehicleInventory } from "./Vehicles";
import { HubsPanel } from "./Hubs";
import { FleetDashboard } from "./Dashboard";
import { VehicleAlertsPanel } from "./VehicleAlerts";
import { isPlainClick } from "../links";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { MaintenanceTickets } from "./Tickets";
import { CreateOrg, InviteForm, Orgs, useOrgs, type Org } from "./shared";
import { ArrowRightLeft, Bike, Building2, Gauge, MapPin, Users, Wrench } from "lucide-react";
import "./ops.css";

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
  // A new client is set up next on Allocation (hubs, vehicles, availability target), so it opens there, selected.
  const created = (organization: Org) => {
    setChosen(organization.id);
    reload();
    go("/app/fleet/allocation");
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
          icon: Gauge,
          element: (
            <div className="ops-overview">
              <FleetDashboard
                ticketsLink={
                  <SectionLink to="/app/fleet/tickets" current={false}>
                    View the ticket list
                  </SectionLink>
                }
                alerts={<VehicleAlertsPanel />}
              />
              <TechnicalMetricsPanel />
            </div>
          ),
        },
        {
          slug: "vehicles",
          label: "Vehicles",
          icon: Bike,
          element: <VehicleInventory canManage orgs={orgs} orgsError={orgsError} onSavingChange={setSaving} />,
        },
        {
          slug: "tickets",
          label: "Maintenance",
          icon: Wrench,
          element: <MaintenanceTickets />,
        },
        {
          slug: "organizations",
          label: "Organizations",
          icon: Building2,
          element: (
            <div className="split">
              <Orgs orgs={orgs} error={orgsError} />
              <CreateOrg onCreated={created} />
            </div>
          ),
        },
        {
          slug: "allocation",
          label: "Allocation",
          icon: ArrowRightLeft,
          element: (
            <div className="ops-allocation">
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
                  go("/app/fleet/hubs");
                }}
                onSavingChange={setSaving}
              />
              <AvailabilityTargetPanel orgs={orgs} selected={chosen} />
            </div>
          ),
        },
        {
          slug: "hubs",
          label: "Hubs",
          icon: MapPin,
          element: <HubsPanel key={`hubs-${chosen}`} orgs={orgs} initialOrganizationId={chosen} />,
        },
        {
          slug: "people",
          label: "People",
          icon: Users,
          element: (
            <>
              <div className="ops-invite">
                <InviteForm key={`invite-${chosen}`} orgs={orgs} initialOrganizationId={chosen} />
              </div>
              {/* An administrator who is also a fleet manager does this from the account list. */}
              <FleetRoleTargets />
            </>
          ),
        },
      ]}
    />
  );
}
