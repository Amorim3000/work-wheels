import { expect, test } from '@playwright/test';
import { asBearer, personaSession, signInAs } from './support/app';
import { PERSONAS, type RoleName } from './support/env';

const AREAS: Record<RoleName, string> = { FLEET_MANAGER: '/app/fleet', CLIENT_MANAGER: '/app/client', EMPLOYEE: '/app/employee', TECHNICIAN: '/app/technician', ADMIN: '/app/admin' };

for (const role of Object.keys(PERSONAS) as RoleName[]) {
  test(`${role} sees only their own navigation and is denied every other area`, async ({ page }) => {
    await signInAs(page, role);
    await expect(page.getByRole('navigation', { name: 'Primary' }).getByRole('link')).toHaveCount(1);
    for (const [other, path] of Object.entries(AREAS)) {
      if (other === role) continue;
      await page.goto(path);
      await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();
    }
    // Sub-pages of a sectioned area are guarded like the area itself.
    if (role !== 'FLEET_MANAGER') {
      await page.goto('/app/fleet/vehicles');
      await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();
    }
  });
}

test('the API enforces the same matrix, independent of the UI', async ({ browser, request }) => {
  const matrix: Record<string, RoleName[]> = {
    '/api/v1/demo/fleet': ['FLEET_MANAGER'],
    '/api/v1/demo/client': ['CLIENT_MANAGER'],
    '/api/v1/demo/employee': ['EMPLOYEE'],
    '/api/v1/demo/technician': ['TECHNICIAN'],
    '/api/v1/vehicles': ['FLEET_MANAGER', 'CLIENT_MANAGER'],
    '/api/v1/technician/tickets': ['TECHNICIAN'],
    '/api/v1/tickets': ['FLEET_MANAGER'],
    '/api/v1/tickets/categories': ['FLEET_MANAGER'],
    '/api/v1/technicians': ['FLEET_MANAGER'],
    '/api/v1/fault-reports/categories': ['EMPLOYEE'],
    '/api/v1/dashboard/fleet': ['FLEET_MANAGER'],
    '/api/v1/dashboard/tickets': ['FLEET_MANAGER'],
    '/api/v1/organizations': ['ADMIN', 'FLEET_MANAGER', 'CLIENT_MANAGER'],
  };
  for (const role of Object.keys(PERSONAS) as RoleName[]) {
    const session = await personaSession(browser, role);
    for (const [path, allowed] of Object.entries(matrix)) {
      const status = (await request.get(path, asBearer(session.token))).status();
      expect(status === 200, `${role} GET ${path} -> ${status}`).toBe(allowed.includes(role));
      if (!allowed.includes(role)) expect(status).toBe(403);
    }
    await session.context.close();
  }
});

test('WW-35: only a technician may change a ticket status or read its own history, only a fleet manager the operator history', async ({ browser, request }) => {
  // An unknown id: the allowed role gets past the route gate (404), every other role is stopped by it (403).
  const id = '00000000-0000-4000-8000-000000000035';
  for (const role of Object.keys(PERSONAS) as RoleName[]) {
    const session = await personaSession(browser, role);
    const status = (await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(session.token), data: { status: 'IN_PROGRESS', version: 0 } })).status();
    expect(status, `${role} PUT status`).toBe(role === 'TECHNICIAN' ? 404 : 403);
    const own = (await request.get(`/api/v1/technician/tickets/${id}/history`, asBearer(session.token))).status();
    expect(own, `${role} GET technician history`).toBe(role === 'TECHNICIAN' ? 404 : 403);
    const operator = (await request.get(`/api/v1/tickets/${id}/history`, asBearer(session.token))).status();
    expect(operator, `${role} GET operator history`).toBe(role === 'FLEET_MANAGER' ? 404 : 403);
    await session.context.close();
  }
});

test('two organizations are isolated from each other', async ({ browser, request }) => {
  const hospital = await personaSession(browser, 'CLIENT_MANAGER');
  const orgsA = await (await request.get('/api/v1/organizations', asBearer(hospital.token))).json();
  expect(orgsA.map((o: { name: string }) => o.name)).toEqual(['Hospital da Ria']);
  // Same role, other tenant: Sofia Lima's organization is not visible to Rui Tavares and vice versa.
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const all = await (await request.get('/api/v1/organizations', asBearer(fleet.token))).json();
  expect(all.map((o: { name: string }) => o.name)).toEqual(expect.arrayContaining(['Hospital da Ria', 'Universidade de Aveiro']));
  const universityId = all.find((o: { name: string }) => o.name === 'Universidade de Aveiro').id;
  const intrusion = await request.post('/api/v1/invitations', { ...asBearer(hospital.token),
    data: { email: `intruder-${Date.now()}@example.test`, name: 'Intruder', role: 'EMPLOYEE', organizationId: universityId } });
  expect(intrusion.status()).toBe(403);
  await hospital.context.close(); await fleet.context.close();
});

test('changing roles or organization from the browser changes nothing', async ({ browser, request }) => {
  const employee = await personaSession(browser, 'EMPLOYEE');
  await employee.page.evaluate(() => {
    localStorage.setItem('roles', 'ROLE_ADMIN'); sessionStorage.setItem('roles', 'ROLE_ADMIN');
    document.cookie = 'roles=ROLE_ADMIN';
  });
  await employee.page.goto('/app/admin');
  await expect(employee.page.getByRole('heading', { name: 'Access denied' })).toBeVisible();
  const forged = await request.post('/api/v1/invitations', { ...asBearer(employee.token),
    data: { email: `x-${Date.now()}@example.test`, name: 'X', role: 'FLEET_MANAGER' } });
  expect(forged.status()).toBe(403);
  await employee.context.close();
});

test('requests without a token or with an invalid token are unauthenticated', async ({ request }) => {
  for (const headers of [{}, { Authorization: 'Bearer not-a-jwt' }, { Authorization: 'Bearer eyJhbGciOiJub25lIn0.eyJzdWIiOiJ4In0.' }]) {
    const response = await request.get('/api/v1/me', { headers });
    expect(response.status()).toBe(401);
    expect((await response.json()).code).toBe('UNAUTHENTICATED');
  }
});

test('an invalid OIDC callback (unknown state) is rejected and creates no session', async ({ page }) => {
  await page.goto('/login/oauth2/code/authentik?code=forged-code&state=forged-state');
  await expect(page).toHaveURL(/\/login\?error$/);
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
  await expect(page.getByTestId('who')).toHaveCount(0);
  expect((await page.request.get('/api/v1/me')).status()).toBe(401);
});

test('Authentik flows are CSRF-safe: the session cookie is HttpOnly and SameSite, never readable by scripts', async ({ page }) => {
  // Authentik 2026.8's flow executor has no CSRF token; its protection is the SameSite session cookie, which the
  // browser withholds from cross-site POSTs. A change in these attributes would silently reopen CSRF.
  await page.goto('/if/flow/ww-authentication/');
  await expect(page.getByLabel('Email or username')).toBeVisible();
  const session = (await page.context().cookies()).find((c) => c.name === 'authentik_session');
  expect(session, 'authentik_session cookie').toBeDefined();
  expect(session!.httpOnly).toBe(true);
  expect(['Lax', 'Strict']).toContain(session!.sameSite);
  expect(await page.evaluate(() => document.cookie)).not.toContain('authentik_session');
});

test('the administrator is technical only: no business endpoints and no inherited roles', async ({ browser, request }) => {
  const admin = await personaSession(browser, 'ADMIN');
  expect((await request.get('/api/v1/vehicles', asBearer(admin.token))).status()).toBe(403);
  const me = await (await request.get('/api/v1/me', asBearer(admin.token))).json();
  expect(me.roles).toEqual(['ROLE_ADMIN']);
  await admin.context.close();
});
