import { CalendarPlus, History, LayoutDashboard, Route, TriangleAlert } from "lucide-react";
import { RouteLink } from "../RouteLink";
import { BookVehicle } from "./Bookings";
import { FaultReportForm } from "./FaultReport";
import { EmployeeOverview, TripHistory } from "./MyMobility";
import { SectionedArea } from "./Sections";
import { Trips } from "./Trips";
import { TripNotices } from "./tripWarnings";
import "./employee.css";

const BASE = "/app/employee";

/** Marta's area: one page per task, each with its own address (refresh, deep links, back and forward). */
export function EmployeeArea() {
  return (
    <SectionedArea
      base={BASE}
      title="My mobility"
      navLabel="My mobility sections"
      sections={[
        {
          slug: "",
          label: "Overview",
          icon: LayoutDashboard,
          action: (
            <div className="actions">
              <RouteLink to={`${BASE}/book`} className="button">
                Book a vehicle
              </RouteLink>
              <RouteLink to={`${BASE}/trips`} className="button secondary">
                Use a vehicle now
              </RouteLink>
            </div>
          ),
          element: (
            <>
              <TripNotices reminderOnly />
              <EmployeeOverview />
            </>
          ),
        },
        {
          slug: "book",
          label: "Book a vehicle",
          icon: CalendarPlus,
          element: (
            <>
              <TripNotices />
              <BookVehicle />
            </>
          ),
        },
        { slug: "trips", label: "Trips", icon: Route, element: <Trips /> },
        {
          slug: "history",
          label: "Trip history",
          icon: History,
          element: (
            <>
              <TripNotices />
              <TripHistory />
            </>
          ),
        },
        {
          slug: "report",
          label: "Report an issue",
          icon: TriangleAlert,
          element: (
            <>
              <TripNotices />
              <FaultReportForm />
            </>
          ),
        },
      ]}
    />
  );
}
