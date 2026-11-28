import { defineConfig } from "vite";

// Local development: Vite is the single public origin (like nginx in the containerized stack) and proxies the same
// narrow slice, so the OIDC issuer, redirect URIs, cookies and the flow executor behave exactly as in production.
// Host is deliberately NOT rewritten (changeOrigin: false): Authentik derives the issuer and checks CSRF from it.
// Ports come from app/.env through `make frontend`; the public origin port must match WW_PUBLIC_URL.
const port = Number(process.env.FRONTEND_HOST_PORT ?? 3000);
const backend = `http://localhost:${process.env.BACKEND_HOST_PORT ?? 8080}`;
const authentik = `http://localhost:${process.env.AUTHENTIK_HTTP_PORT ?? 9000}`;
const forward = (target: string) => ({ target, changeOrigin: false, xfwd: true });

export default defineConfig({
  server: {
    host: "127.0.0.1",
    port,
    strictPort: true, // a silently different port would change the origin and break OIDC
    proxy: {
      "/api/v1": forward(backend),
      // Backend-for-frontend sign-in start, callback and logout (the SPA route /login is not proxied).
      "/oauth2": forward(backend),
      "/login/oauth2": forward(backend),
      "/logout": forward(backend),
      "/api/v3/flows/executor": forward(authentik),
      "/application/o": forward(authentik),
    },
  },
});
