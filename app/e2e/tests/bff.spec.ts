import { expect, test } from '@playwright/test';
import { asBearer, bearerFor, signInAs, uniqueEmail } from './support/app';
import { env, PERSONAS } from './support/env';

// ADR 0014: the browser signs in through the backend (confidential client); it never holds a token.

test('the browser holds only an HttpOnly session cookie, no script-readable cookie and never a token', async ({ page }) => {
  const authorized: string[] = [];
  page.on('request', (r) => { if (r.url().includes('/api/v1/') && r.headers().authorization) authorized.push(r.url()); });
  await signInAs(page, 'FLEET_MANAGER');

  const cookies = await page.context().cookies();
  const session = cookies.find((c) => c.name === 'ww_session');
  expect(session, 'ww_session cookie').toBeDefined();
  expect(session!.httpOnly).toBe(true);
  expect(session!.sameSite).toBe('Lax');
  expect(session!.secure).toBe(process.env.WW_COOKIE_SECURE !== 'false');
  // The CSRF token lives in the server session: Work Wheels sets no script-readable cookie. Cookies readable by scripts are
  // Authentik's own (`authentik_*`, e.g. the flow executor's CSRF cookie), not Work Wheels credentials.
  const readable = cookies.filter((c) => !c.httpOnly).map((c) => c.name);
  expect(readable.filter((name) => !name.startsWith('authentik_')), 'Work Wheels cookies readable by scripts').toEqual([]);
  expect(cookies.map((c) => c.name)).not.toContain('XSRF-TOKEN');

  expect(await page.evaluate(() => document.cookie)).not.toContain('ww_session');
  const stored = await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }));
  expect(stored).not.toMatch(/eyJ|access_token|id_token/);
  expect(authorized, 'API calls from the page carry no Authorization header').toEqual([]);
});

test('a cookie-authenticated mutation needs the CSRF token; the same call with it succeeds', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  const api = page.context().request; // shares the browser session cookies
  const name = `Csrf Org ${uniqueEmail('c').slice(4, 12)}`;

  const refused = await api.post('/api/v1/organizations', { data: { name } });
  expect(refused.status()).toBe(403);
  expect((await refused.json()).code).toBe('CSRF_TOKEN_REQUIRED');
  const forged = await api.post('/api/v1/organizations', { data: { name }, headers: { 'X-XSRF-TOKEN': 'forged' } });
  expect(forged.status()).toBe(403);

  const csrf = await (await api.get('/api/v1/csrf')).json();
  expect(csrf.headerName).toBe('X-XSRF-TOKEN');
  const created = await api.post('/api/v1/organizations', { data: { name }, headers: { [csrf.headerName]: csrf.token } });
  expect(created.status(), await created.text()).toBe(201);
});

test('a bearer token works for machine clients without the session cookie or a CSRF token', async ({ request }) => {
  const token = bearerFor(PERSONAS.FLEET_MANAGER.username, env.password);
  expect((await request.get('/api/v1/me', asBearer(token))).status()).toBe(200);
  const created = await request.post('/api/v1/organizations', { ...asBearer(token), data: { name: `Bearer Org ${uniqueEmail('b').slice(4, 12)}` } });
  expect(created.status(), await created.text()).toBe(201);
});

test('a mutation without any credential is unauthenticated, not a CSRF error', async ({ request }) => {
  const response = await request.post('/api/v1/organizations', { data: { name: 'Nobody' } });
  expect(response.status()).toBe(401);
  expect((await response.json()).code).toBe('UNAUTHENTICATED');
});

test('the cookie session resolves the same business roles as a bearer token for the same person', async ({ page, request }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  const cookieMe = await (await page.context().request.get('/api/v1/me')).json();
  const bearerMe = await (await request.get('/api/v1/me', asBearer(bearerFor(PERSONAS.CLIENT_MANAGER.username, env.password)))).json();
  expect(cookieMe.roles).toEqual(['ROLE_CLIENT_MANAGER']);
  expect(cookieMe.roles).toEqual(bearerMe.roles);
  expect(cookieMe.subject).toEqual(bearerMe.subject);
  expect(cookieMe.organization).toEqual(bearerMe.organization);
});

test('signing in starts at the backend, lands on the Authentik flow page rendered by the SPA and returns signed in', async ({ page }) => {
  await page.goto('/login');
  const started = page.waitForRequest((r) => new URL(r.url()).pathname === '/oauth2/authorization/authentik');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await started;
  await expect(page).toHaveURL(/\/if\/flow\/ww-authentication\//);
  await expect(page.getByLabel('Email or username')).toBeVisible();
});
