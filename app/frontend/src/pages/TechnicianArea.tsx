import { MyTickets } from "./MyTickets";

/** The title of an area that is one page (no side menu): what it is for, in one line. */
function AreaHeader({ title, summary, narrow = false }: { title: string; summary: string; narrow?: boolean }) {
  return (
    <header className={narrow ? "section-head area-narrow" : "section-head"}>
      <h1>{title}</h1>
      <p className="muted">{summary}</p>
    </header>
  );
}

export const TechnicianArea = () => (
  <>
    <AreaHeader narrow title="Field service" summary="The maintenance and relocation tickets assigned to you." />
    <MyTickets />
  </>
);
