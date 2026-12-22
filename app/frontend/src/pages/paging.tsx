import { useState } from "react";

// WW-302: long lists the browser already holds are shown a page at a time, with a filter to find a row. No request
// changes: the whole list is still fetched, so counts and actions read the same data as before.
export const PAGE_SIZE = 25;

/** The rows that match `query` (by `key`, case-insensitive) and the slice for `page`, clamped when the list shrinks. */
export function pageOf<T>(items: T[], key: (item: T) => string, query: string, page: number, size = PAGE_SIZE) {
  const q = query.trim().toLowerCase();
  const matching = q ? items.filter((item) => key(item).toLowerCase().includes(q)) : items;
  const pages = Math.max(1, Math.ceil(matching.length / size));
  const current = Math.min(Math.max(page, 0), pages - 1);
  return {
    rows: matching.slice(current * size, (current + 1) * size),
    matching: matching.length,
    page: current,
    pages,
  };
}

export function usePagedList<T>(items: T[], key: (item: T) => string) {
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const view = pageOf(items, key, query, page);
  return {
    ...view,
    query,
    setPage,
    // A new filter starts again at the first page.
    setQuery: (q: string) => {
      setQuery(q);
      setPage(0);
    },
  };
}

export function ListFilter({
  label,
  value,
  onChange,
}: {
  label: string;
  value: string;
  onChange: (q: string) => void;
}) {
  return (
    <label className="list-filter">
      {label}
      <input type="search" value={value} onChange={(e) => onChange(e.target.value)} autoComplete="off" />
    </label>
  );
}

export function Pager({
  label,
  page,
  pages,
  total,
  noun,
  onChange,
}: {
  label: string;
  page: number;
  pages: number;
  total: number;
  noun: string;
  onChange: (page: number) => void;
}) {
  if (pages <= 1) return null;
  return (
    <nav aria-label={label} className="pager">
      <button type="button" className="secondary small" disabled={page === 0} onClick={() => onChange(page - 1)}>
        Previous
      </button>
      <span aria-live="polite">
        Page {page + 1} of {pages} · {total} {noun}
      </span>
      <button type="button" className="secondary small" disabled={page + 1 >= pages} onClick={() => onChange(page + 1)}>
        Next
      </button>
    </nav>
  );
}
