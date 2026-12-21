import { LOGIN_URL } from "../auth/bff";
import { AuthLayout } from "../brand";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { LoaderCircle } from "lucide-react";

// Renders Authentik flows (login, recovery, invitation enrollment, logout) with Work Wheels components through the
// Flow Executor API, so the user never sees Authentik's own UI. Credentials only ever travel to Authentik.
interface Field {
  field_key: string;
  label: string;
  type: string;
  required: boolean;
  placeholder?: string;
  initial_value?: string;
}
interface Challenge {
  component: string;
  to?: string;
  fields?: Field[];
  password_fields?: boolean;
  recovery_url?: string;
  header_text?: string;
  token?: string;
  response_errors?: Record<string, { string: string }[]>;
  error?: string;
  title?: string;
  message?: string;
  has_token?: boolean;
}

const pending = new Map<string, Promise<Challenge>>();
const csrf = () =>
  document.cookie
    .split("; ")
    .find((c) => c.startsWith("authentik_csrf="))
    ?.split("=")[1] ?? "";
const TITLES: Record<string, string> = {
  "ww-authentication": "Sign in",
  "ww-recovery": "Reset your password",
  "ww-invitation-enrollment": "Activate your account",
};

export default function FlowPage({ slug }: { slug: string }) {
  const query = window.location.search.replace(/^\?/, "");
  const url = `/api/v3/flows/executor/${slug}/?query=${encodeURIComponent(query)}`;
  const [challenge, setChallenge] = useState<Challenge | null>(null);
  const [values, setValues] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<"unavailable" | null>(null);

  const follow = useCallback((next: Challenge) => {
    if (next.component === "xak-flow-redirect" && next.to) {
      // A flow that ends at the site root (invitation activation, password recovery) has just signed the user in at Authentik: finish
      // the sign-in through the backend, which is silent now. Any other target (the pending authorization request, logout) is followed as is.
      window.location.assign(new URL(next.to, window.location.origin).pathname === "/" ? LOGIN_URL : next.to);
      return;
    }
    setChallenge(next);
    setValues({});
  }, []);

  useEffect(() => {
    // StrictMode (dev) mounts twice: a second GET would spend a single-use invitation/recovery token, so share one request.
    let live = true;
    let request = pending.get(url);
    if (!request) {
      request = fetch(url, { headers: { Accept: "application/json" } }).then((r) =>
        r.ok ? r.json() : Promise.reject(r.status),
      );
      pending.set(url, request);
      request.finally(() => pending.delete(url)).catch(() => {});
    }
    request
      .then((next) => {
        if (live) follow(next);
      })
      .catch(() => {
        if (live) setFailed("unavailable");
      });
    return () => {
      live = false;
    };
  }, [url, follow]);

  const submit = (event: FormEvent) => submitWith(event, values);

  async function submitWith(event: FormEvent, payload: Record<string, unknown>) {
    event.preventDefault();
    if (!challenge) return;
    setBusy(true);
    try {
      const response = await fetch(url, {
        method: "POST",
        headers: { "Content-Type": "application/json", "X-authentik-CSRF": csrf() },
        body: JSON.stringify({ component: challenge.component, ...payload }),
      });
      if (!response.ok) throw new Error(String(response.status));
      follow(await response.json());
    } catch {
      setFailed("unavailable");
    } finally {
      setBusy(false);
    }
  }

  const errors = challenge?.response_errors ?? {};
  const generic = [...(errors.non_field_errors ?? []), ...(errors.__all__ ?? [])].map((e) => e.string);
  const set = (key: string) => (e: React.ChangeEvent<HTMLInputElement>) => {
    const value = e.target.value;
    setValues((v) => ({ ...v, [key]: value }));
  };

  let body;
  // Only transport/server failures land here; an invalid or spent link is reported by Authentik as an access-denied stage below.
  if (failed)
    body = (
      <p role="alert" className="error">
        Something went wrong reaching the sign-in service. <a href={window.location.href}>Try again</a>
      </p>
    );
  else if (!challenge)
    body = (
      <p className="muted loading">
        <LoaderCircle className="spin" size={18} aria-hidden="true" />
        Loading…
      </p>
    );
  else
    switch (challenge.component) {
      case "ak-stage-identification":
        body = (
          <form onSubmit={submit} noValidate>
            <label>
              Email or username
              <input
                name="uid_field"
                autoComplete="username"
                value={values.uid_field ?? ""}
                onChange={set("uid_field")}
                required
              />
            </label>
            {challenge.password_fields && (
              <label>
                Password
                <input
                  name="password"
                  type="password"
                  autoComplete="current-password"
                  value={values.password ?? ""}
                  onChange={set("password")}
                  required
                />
              </label>
            )}
            <FieldErrors
              errors={[
                ...(errors.uid_field ?? []),
                ...(errors.password ?? []),
                ...generic.map((string) => ({ string })),
              ]}
            />
            <button disabled={busy}>{slug === "ww-recovery" ? "Send recovery email" : "Continue"}</button>
            {challenge.recovery_url && (
              <p className="muted">
                <a href="/if/flow/ww-recovery/">Forgot your password?</a>
              </p>
            )}
          </form>
        );
        break;
      case "ak-stage-password":
        body = (
          <form onSubmit={submit} noValidate>
            <label>
              Password
              <input
                name="password"
                type="password"
                autoComplete="current-password"
                value={values.password ?? ""}
                onChange={set("password")}
                required
              />
            </label>
            <FieldErrors errors={[...(errors.password ?? []), ...generic.map((string) => ({ string }))]} />
            <button disabled={busy}>Sign in</button>
          </form>
        );
        break;
      case "ak-stage-prompt":
        body = (
          <form onSubmit={submit} noValidate>
            {(challenge.fields ?? []).map((f) => (
              <label key={f.field_key}>
                {f.label}
                <input
                  name={f.field_key}
                  type={f.type === "password" ? "password" : f.type === "email" ? "email" : "text"}
                  autoComplete={f.type === "password" ? "new-password" : undefined}
                  value={values[f.field_key] ?? f.initial_value ?? ""}
                  onChange={set(f.field_key)}
                  required={f.required}
                />
                <FieldErrors errors={errors[f.field_key] ?? []} />
              </label>
            ))}
            <FieldErrors errors={generic.map((string) => ({ string }))} />
            <button disabled={busy}>Continue</button>
          </form>
        );
        break;
      case "ak-stage-consent":
        // Authentik asks for an explicit click after an emailed link (guards against mail scanners opening the link).
        body = (
          <form onSubmit={(e) => void submitWith(e, { token: challenge.token })}>
            <p>{challenge.header_text ?? "Continue to confirm this email address."}</p>
            <button disabled={busy}>Continue</button>
          </form>
        );
        break;
      case "ak-stage-email":
        body = (
          <p role="status">
            If an account exists for that address, a message with a link is on its way. Open it to continue. The link
            works once and expires in 30 minutes.
          </p>
        );
        break;
      case "ak-stage-access-denied":
      case "ak-stage-flow-error":
        // Invalid, expired or reused invitation/recovery tokens all end here; one message, no detail to probe.
        body = (
          <p role="alert" className="error">
            This link is invalid, has expired, or has already been used. <a href="/login">Back to sign in</a>
          </p>
        );
        break;
      default:
        body = (
          <p role="alert" className="error">
            This step is not supported ({challenge.component}). <a href="/login">Back to sign in</a>
          </p>
        );
    }

  return (
    <AuthLayout>
      <h1>{TITLES[slug] ?? "Account"}</h1>
      {body}
    </AuthLayout>
  );
}

function FieldErrors({ errors }: { errors: { string: string }[] }) {
  return errors.length ? (
    <ul className="errors" role="alert">
      {errors.map((e, i) => (
        <li key={i}>{e.string}</li>
      ))}
    </ul>
  ) : null;
}
