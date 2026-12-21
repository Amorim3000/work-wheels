import { useState } from "react";
import { Availability } from "./Availability";
import { Bookings, type BookingPrefill } from "./Bookings";
import { FaultReportForm } from "./FaultReport";
import { MyMobility } from "./MyMobility";
import { Trips } from "./Trips";

export function EmployeeArea() {
  const [prefill, setPrefill] = useState<BookingPrefill | null>(null);
  return (
    <>
      <MyMobility />
      <Availability onBook={setPrefill} />
      <Bookings prefill={prefill} />
      <Trips />
      <FaultReportForm />
    </>
  );
}
