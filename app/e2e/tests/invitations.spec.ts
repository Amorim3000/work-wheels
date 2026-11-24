import { expect, test } from '@playwright/test';
import { activate, akApi, akShell, asBearer, GOOD_PASSWORD, personaSession, provisionAccount, signIn, signInAs, uniqueEmail } from './support/app';
import { linkFromMail } from './support/mailpit';

async function invite(request: any, token: string, data: object) {
  return request.post('/api/v1/invitations', { ...asBearer(token), data });
}

test('a fleet manager invites a technician who activates the account and signs in', async ({ browser, request }) => {
  const account = await provisionAccount(browser, request, 'FLEET_MANAGER', 'TECHNICIAN');
  const context = await browser.newContext();
  const page = await context.newPage();
  await signIn(page, account.email, account.password);
  await expect(page.getByTestId('who')).toHaveText(account.name);
  await expect(page.getByTestId('roles')).toHaveText('TECHNICIAN');
  await expect(page).toHaveURL(/\/app\/technician$/);
  await context.close();
});

test('a client manager invites an employee into their own organization through the UI', async ({ browser, page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  const email = uniqueEmail('employee');
  await page.getByRole('form', { name: 'Invite a user' }).getByLabel('Full name').fill('Ana Employee');
  await page.getByRole('form', { name: 'Invite a user' }).getByLabel('Email').fill(email);
  await page.getByRole('button', { name: 'Send invitation' }).click();
  await expect(page.getByRole('status').filter({ hasText: `Invitation sent to ${email}` })).toBeVisible();
  const password = GOOD_PASSWORD();
  await activate(browser, email, password);
  const context = await browser.newContext();
  const employee = await context.newPage();
  await signIn(employee, email, password);
  await expect(employee.getByTestId('roles')).toHaveText('EMPLOYEE');
  await expect(employee.getByText('Hospital da Ria', { exact: true }).first()).toBeVisible();
  await context.close();
});

test('an administrator provisions a fleet manager and a client manager for an organization', async ({ browser, request }) => {
  const admin = await personaSession(browser, 'ADMIN');
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const orgs = await (await request.get('/api/v1/organizations', asBearer(fleet.token))).json();
  const universityId = orgs.find((o: { name: string }) => o.name === 'Universidade de Aveiro').id;
  expect((await invite(request, admin.token, { email: uniqueEmail('fm'), name: 'New FM', role: 'FLEET_MANAGER' })).status()).toBe(201);
  expect((await invite(request, admin.token, { email: uniqueEmail('cm'), name: 'New CM', role: 'CLIENT_MANAGER', organizationId: universityId })).status()).toBe(201);
  await admin.context.close(); await fleet.context.close();
});

test('a fleet manager creates an organization and invites its client manager', async ({ browser, request }) => {
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const name = `Clinic ${uniqueEmail('org').slice(8, 16)}`;
  const org = await request.post('/api/v1/organizations', { ...asBearer(fleet.token), data: { name } });
  expect(org.status()).toBe(201);
  expect((await request.post('/api/v1/organizations', { ...asBearer(fleet.token), data: { name } })).status()).toBe(409);
  const { id } = await org.json();
  const account = await provisionAccount(browser, request, 'FLEET_MANAGER', 'CLIENT_MANAGER', id);
  const context = await browser.newContext();
  const page = await context.newPage();
  await signIn(page, account.email, account.password);
  await expect(page.getByText(name, { exact: true }).first()).toBeVisible();
  await context.close(); await fleet.context.close();
});

test('role and organization cannot be manipulated: the inviter policy decides', async ({ browser, request }) => {
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const admin = await personaSession(browser, 'ADMIN');
  const cases: [string, string, object][] = [
    [client.token, 'client manager inviting ADMIN', { role: 'ADMIN' }],
    [client.token, 'client manager inviting a technician', { role: 'TECHNICIAN' }],
    [client.token, 'client manager inviting a client manager', { role: 'CLIENT_MANAGER' }],
    [fleet.token, 'fleet manager inviting a fleet manager', { role: 'FLEET_MANAGER' }],
    [fleet.token, 'fleet manager inviting ADMIN', { role: 'ADMIN' }],
    [fleet.token, 'fleet manager inviting an employee', { role: 'EMPLOYEE' }],
    [admin.token, 'admin inviting an employee', { role: 'EMPLOYEE' }],
    [admin.token, 'admin inviting a technician', { role: 'TECHNICIAN' }],
  ];
  for (const [token, label, extra] of cases) {
    const response = await invite(request, token, { email: uniqueEmail('deny'), name: 'Denied', ...extra });
    expect(response.status(), label).toBe(403);
  }
  await fleet.context.close(); await client.context.close(); await admin.context.close();
});

test('roles without invitation rights are rejected and see no invitation form', async ({ browser, request }) => {
  for (const role of ['EMPLOYEE', 'TECHNICIAN'] as const) {
    const session = await personaSession(browser, role);
    expect((await invite(request, session.token, { email: uniqueEmail('x'), name: 'X', role: 'EMPLOYEE' })).status()).toBe(403);
    await expect(session.page.getByRole('form', { name: 'Invite a user' })).toHaveCount(0);
    await session.context.close();
  }
  expect((await request.post('/api/v1/invitations', { data: {} })).status()).toBe(401);
});

test('invalid and duplicate requests are refused', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  expect((await invite(request, client.token, { email: 'not-an-email', name: 'X', role: 'EMPLOYEE' })).status()).toBe(400);
  const email = uniqueEmail('dup');
  expect((await invite(request, client.token, { email, name: 'Dup', role: 'EMPLOYEE' })).status()).toBe(201);
  expect((await invite(request, client.token, { email, name: 'Dup', role: 'EMPLOYEE' })).status()).toBe(409);
  // An identity that already exists in Authentik cannot be invited again.
  const existing = await invite(request, client.token, { email: 'marta.oliveira@example.test', name: 'Marta', role: 'EMPLOYEE' });
  expect(existing.status()).toBe(409);
  await client.context.close();
});

test('the activation link works once, enforces the password policy and cannot be reused', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const email = uniqueEmail('once');
  expect((await invite(request, client.token, { email, name: 'Once', role: 'EMPLOYEE' })).status()).toBe(201);
  await client.context.close();
  const link = await linkFromMail(email, /activate your work wheels account/i);

  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(link);
  await page.getByLabel('Password', { exact: true }).fill('short');
  await page.getByLabel('Password (repeat)').fill('short');
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('alert').first()).toContainText(/at least 12 characters/i);
  await expect(page.getByLabel('Password', { exact: true })).toHaveValue(''); // the failed answer has been processed
  const password = GOOD_PASSWORD();
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByLabel('Password (repeat)').fill(`${password}x`);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByLabel('Password', { exact: true })).toHaveValue('');
  await expect(page.getByRole('alert').first()).toBeVisible();
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByLabel('Password (repeat)').fill(password);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByTestId('who')).toBeVisible({ timeout: 20_000 });
  await context.close();

  const again = await browser.newContext();
  const reused = await again.newPage();
  await reused.goto(link);
  await expect(reused.getByText(/invalid, has expired, or has already been used/i)).toBeVisible();
  await again.close();
});

test('an invalid invitation token is rejected', async ({ page }) => {
  await page.goto('/if/flow/ww-invitation-enrollment/?itoken=00000000-0000-4000-8000-000000000000');
  await expect(page.getByText(/invalid, has expired, or has already been used/i)).toBeVisible();
  await page.goto('/if/flow/ww-invitation-enrollment/');
  await expect(page.getByText(/invalid, has expired, or has already been used/i)).toBeVisible();
});

test('an expired invitation is rejected', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const email = uniqueEmail('expired');
  expect((await invite(request, client.token, { email, name: 'Late', role: 'EMPLOYEE' })).status()).toBe(201);
  await client.context.close();
  const link = await linkFromMail(email, /activate your work wheels account/i);
  const token = new URL(link).searchParams.get('itoken')!;
  const patched = await akApi(request, 'patch', `/api/v3/stages/invitation/invitations/${token}/`, { expires: '2020-01-01T00:00:00Z' });
  expect(patched.ok(), await patched.text()).toBe(true);
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(link);
  await expect(page.getByText(/invalid, has expired, or has already been used/i)).toBeVisible();
  await context.close();
});

test('an unprovisioned identity cannot use the API even with a valid sign-in', async ({ browser }) => {
  // Authentik knows the user but Work Wheels holds no membership: the app explains and signs out of the app.
  const context = await browser.newContext();
  const page = await context.newPage();
  const { env } = await import('./support/env');
  const email = uniqueEmail('orphan');
  const request = context.request;
  const created = await request.post(`${env.authentik}/api/v3/core/users/`, { headers: { Authorization: `Bearer ${env.akToken}` },
    data: { username: email, name: 'Orphan', email, is_active: true } });
  expect(created.ok(), await created.text()).toBe(true);
  const pk = (await created.json()).pk;
  const password = GOOD_PASSWORD();
  await request.post(`${env.authentik}/api/v3/core/users/${pk}/set_password/`, { headers: { Authorization: `Bearer ${env.akToken}` }, data: { password } });
  await signIn(page, email, password);
  await expect(page.getByRole('alert')).toContainText(/not provisioned/i);
  await context.close();
});
