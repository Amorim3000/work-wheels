import type { ReactNode } from "react";

/** The Work Wheels mark: a volt tile with a W drawn as one charge trace. Decorative: the name always sits beside it. */
export function BrandMark() {
  return (
    <svg className="brand-mark" viewBox="0 0 32 32" aria-hidden="true" focusable="false">
      <rect width="32" height="32" rx="7" fill="#c8f03c" />
      <path
        d="M7 10.5 11.4 21.5 16 13.5 20.6 21.5 25 10.5"
        fill="none"
        stroke="#0f1d17"
        strokeWidth="3"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

/** The page layout shared by the sign-in page and the identity flows: the brand on one side, the task on the other. */
export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div className="auth">
      <aside className="auth-brand">
        <span className="brand">
          <BrandMark />
          Work Wheels
        </span>
        <div className="auth-pitch">
          <p>Fleet-as-a-Service for institutional service pools.</p>
          <p>Fleet operators, client organizations, their employees and field technicians work from one platform.</p>
        </div>
      </aside>
      <main className="auth-main">
        <section className="auth-card">{children}</section>
      </main>
    </div>
  );
}
