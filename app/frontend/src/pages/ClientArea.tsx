import { useState } from "react";
import { useSession } from "../auth/session";
import { BusinessKpisPanel } from "./BusinessKpis";
import { DepartmentsPanel } from "./Departments";
import { DepartmentUsagePanel } from "./DepartmentUsage";
import { RulesOfUsePanel } from "./RulesOfUse";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { VehicleInventory } from "./Vehicles";
import { InviteForm, Orgs, Stats, useOrgs } from "./shared";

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
