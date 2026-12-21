import type { ReactNode } from "react";
import { isPlainClick } from "./links";
import { useNav } from "./nav";

/** A link to another page of the app: moved to in place on a plain click, opened normally in a new tab or window. */
export function RouteLink({ to, className, children }: { to: string; className?: string; children: ReactNode }) {
  const { go } = useNav();
  return (
    <a
      href={to}
      className={className}
      onClick={(e) => {
        if (!isPlainClick(e)) return;
        e.preventDefault();
        go(to);
      }}
    >
      {children}
    </a>
  );
}
