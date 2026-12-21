import { useState } from "react";
import { Activity, Bike, Gauge, Layers, SlidersHorizontal, Users } from "lucide-react";
import { useSession } from "../auth/session";
import { BusinessKpisPanel } from "./BusinessKpis";
import { DepartmentsPanel } from "./Departments";
import { DepartmentUsagePanel } from "./DepartmentUsage";
import { RulesOfUsePanel } from "./RulesOfUse";
import { SectionedArea } from "./Sections";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { VehicleInventory } from "./Vehicles";
import { InviteForm, useOrgs } from "./shared";
import "./client.css";

/**
 * The Client Manager's organization, one page per task. The old "Organization overview" figures (GET /api/v1/demo/client)
 * are fixed synthetic numbers the backend labels "synthetic demonstration", so they are not shown: the Overview has the
 * real KPIs and quota usage instead. The organizations table only ever listed the manager's own organization, whose name
 * is shown on the Overview.
 */
export function ClientArea() {
  const { me } = useSession();
  const { orgs } = useOrgs();
  // Department changes (created here, or quotas saved) refresh the pages that show them.
  const [departmentChanges, setDepartmentChanges] = useState(0);
  const changed = () => setDepartmentChanges((n) => n + 1);
  return (
    <SectionedArea
      base="/app/client"
      title="Organization"
      navLabel="Organization sections"
      sections={[
        {
          slug: "",
          label: "Overview",
          summary: me?.organization.name ?? undefined,
          icon: Gauge,
          element: (
            <div className="client-page">
              <BusinessKpisPanel />
              <DepartmentUsagePanel reloadKey={departmentChanges} />
            </div>
          ),
        },
        {
          slug: "departments",
          label: "Departments & quotas",
          icon: Layers,
          element: (
            <div className="client-page">
              <DepartmentsPanel part="departments" onChanged={changed} />
              <RulesOfUsePanel part="quotas" reloadKey={departmentChanges} />
            </div>
          ),
        },
        {
          slug: "members",
          label: "Members",
          icon: Users,
          element: (
            <div className="client-page">
              <InviteForm orgs={orgs} />
              <DepartmentsPanel part="members" onChanged={changed} />
            </div>
          ),
        },
        {
          slug: "rules",
          label: "Rules of use",
          icon: SlidersHorizontal,
          element: (
            <div className="client-page">
              <RulesOfUsePanel part="rules" reloadKey={departmentChanges} />
            </div>
          ),
        },
        {
          slug: "vehicles",
          label: "Vehicles",
          icon: Bike,
          element: <VehicleInventory orgs={orgs} />,
        },
        {
          slug: "metrics",
          label: "Service metrics",
          icon: Activity,
          element: <TechnicalMetricsPanel />,
        },
      ]}
    />
  );
}
