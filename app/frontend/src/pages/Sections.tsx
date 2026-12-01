import { useEffect, useRef, type ReactNode } from "react";
import { useNav } from "../nav";

export interface Section {
  /** Path segment under the area; "" is the area's landing page. */
  slug: string;
  label: string;
  summary: string;
  element: ReactNode;
}

/** An area split into sections, each with its own URL, a side menu and a page heading. */
export function SectionedArea({ base, title, sections }: { base: string; title: string; sections: Section[] }) {
  const { path, go } = useNav();
  const href = (s: Section) => (s.slug ? `${base}/${s.slug}` : base);
  const current = sections.find((s) => href(s) === path);
  const heading = useRef<HTMLHeadingElement>(null);
  const first = useRef(true);
  // After moving to another section the heading takes the focus (not on first load, not on a mere re-render), so screen
  // readers announce it. Keyed on the path: the sections array is rebuilt on every render of the area.
  useEffect(() => {
    if (first.current) first.current = false;
    else heading.current?.focus();
  }, [path]);

  return (
    <div className="workspace">
      <nav className="sidenav" aria-label={`${title} sections`}>
        <p className="eyebrow">{title}</p>
        {sections.map((s) => (
          <a
            key={s.slug}
            href={href(s)}
            aria-current={s === current ? "page" : undefined}
            onClick={(e) => {
              e.preventDefault();
              go(href(s));
            }}
          >
            {s.label}
          </a>
        ))}
      </nav>
      <div className="workspace-main">
        {current ? (
          <>
            <header className="section-head">
              <h1 ref={heading} tabIndex={-1}>
                {current.label}
              </h1>
              <p className="muted">{current.summary}</p>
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
