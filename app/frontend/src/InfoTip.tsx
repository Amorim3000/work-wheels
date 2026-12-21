import { useEffect, useId, useState, type ReactNode } from "react";
import { Info } from "lucide-react";

/**
 * Secondary guidance behind a small Info icon (WAI-ARIA APG tooltip pattern): shown on hover, keyboard focus or a tap, and
 * hidden again by Escape, blur or moving the pointer away. The text is the trigger's description, so a screen reader reads
 * it even while it is hidden. Never use it for errors, warnings, payment duties or anything needed to act.
 */
export function InfoTip({ children, label = "More information" }: { children: ReactNode; label?: string }) {
  const id = useId();
  const [open, setOpen] = useState(false);
  useEffect(() => {
    if (!open) return;
    const escape = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    document.addEventListener("keydown", escape);
    return () => document.removeEventListener("keydown", escape);
  }, [open]);
  return (
    <span className="infotip" onMouseEnter={() => setOpen(true)} onMouseLeave={() => setOpen(false)}>
      <button
        type="button"
        className="infotip-trigger"
        aria-label={label}
        aria-describedby={id}
        onFocus={() => setOpen(true)}
        onBlur={() => setOpen(false)}
        // A tap focuses and clicks: opening on both (never toggling) keeps it open until the next tap elsewhere.
        onClick={() => setOpen(true)}
      >
        <Info size={15} aria-hidden="true" />
      </button>
      <span role="tooltip" id={id} className="infotip-bubble" hidden={!open}>
        {children}
      </span>
    </span>
  );
}
