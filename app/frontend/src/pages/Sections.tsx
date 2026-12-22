import { useEffect, useRef, type ReactNode } from "react";
import type { LucideIcon } from "lucide-react";
import { useNav } from "../nav";

export interface Section {
  /** Path segment under the area; "" is the area's landing page. */
  slug: string;
  label: string;
  /** One line under the title, only when the title alone does not say what the page is for. */
  summary?: string;
  /** The page's main action, beside its title. */
  action?: ReactNode;
  /** Decorative icon beside the label in the side menu. */
  icon?: LucideIcon;
  element: ReactNode;
}

/**
 * An area split into sections, each with its own URL, a side menu and a page heading. `locked` holds the side menu while
 * the current section has work in flight whose answer would be lost if it went away.
 */
export function SectionedArea({
  base,
  title,
  sections,
  locked = false,
  navLabel = `${title} sections`,
}: {
  base: string;
  title: string;
  sections: Section[];
  locked?: boolean;
  /** Accessible name of the side menu. */
  navLabel?: string;
}) {
  const { path, go } = useNav();
  const href = (s: Section) => (s.slug ? `${base}/${s.slug}` : base);
  // A trailing slash names the same section (`/app/fleet/vehicles/` is `/app/fleet/vehicles`).
  const here = path.length > 1 ? path.replace(/\/+$/, "") : path;
  const current = sections.find((s) => href(s) === here);
  const heading = useRef<HTMLHeadingElement>(null);
  const first = useRef(true);
  // After moving to another section the heading takes the focus (not on first load, not on a mere re-render), so screen
  // readers announce it. Keyed on the path: the sections array is rebuilt on every render of the area.
  useEffect(() => {
    if (first.current) first.current = false;
    else heading.current?.focus();
  }, [path]);
  // The browser tab and history entries name the page, so back/forward lists stay readable.
  useEffect(() => {
    document.title = current ? `${current.label} · ${title} · Work Wheels` : "Work Wheels";
  }, [current, title]);

  return (
    <div className="workspace">
      <nav className="sidenav" aria-label={navLabel}>
        <p className="eyebrow">{title}</p>
        {/* WW-242: on a narrow screen the sections are one native dropdown (the phone's own picker); the links below are
            hidden there by CSS, so only one of the two is ever shown or in the accessibility tree. */}
        <label className="section-picker">
          <span className="sr-only">Section</span>
          <select
            value={current ? href(current) : ""}
            disabled={locked}
            onChange={(e) => {
              if (!locked && e.target.value) go(e.target.value);
            }}
          >
            {!current && <option value="">Choose a section</option>}
            {sections.map((s) => (
              <option key={s.slug} value={href(s)}>
                {s.label}
              </option>
            ))}
          </select>
        </label>
        {sections.map((s) => (
          <a
            key={s.slug}
            href={href(s)}
            aria-current={s === current ? "page" : undefined}
            aria-disabled={locked || undefined}
            onClick={(e) => {
              e.preventDefault();
              if (!locked) go(href(s));
            }}
          >
            {s.icon && <s.icon size={18} aria-hidden="true" />}
            {s.label}
          </a>
        ))}
        {locked && (
          <p className="muted hint" role="status">
            Saving… the menu is available again when the save finishes.
          </p>
        )}
      </nav>
      <div className="workspace-main">
        {current ? (
          <>
            <header className={current.action ? "section-head with-action" : "section-head"}>
              <div>
                <h1 ref={heading} tabIndex={-1}>
                  {current.label}
                </h1>
                {current.summary && <p className="muted">{current.summary}</p>}
              </div>
              {current.action}
            </header>
            {current.element}
          </>
        ) : (
          <section className="panel">
            <h1>Page not found</h1>
            <p>
              <a
                href={base}
                onClick={(e) => {
                  e.preventDefault();
                  go(base);
                }}
              >
                Back to {title}
              </a>
            </p>
          </section>
        )}
      </div>
    </div>
  );
}
