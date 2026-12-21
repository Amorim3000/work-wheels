import "./ops.css";
import { MyTickets } from "./MyTickets";

// One page: the work is a single queue, so a side menu would only hide it. The title names the task.
export const TechnicianArea = () => (
  <>
    <header className="section-head area-narrow">
      <h1>My tickets</h1>
    </header>
    <MyTickets />
  </>
);
