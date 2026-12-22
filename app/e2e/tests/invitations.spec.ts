import { expect, test } from '@playwright/test';
import { activate, akShell, asBearer, bearerFor, createAuthentikUser, dbSql, GOOD_PASSWORD, openAccount, personaSession, provisionAccount, signIn, signInAs, uniqueEmail } from './support/app';
import { env, FLEET_MANAGER_ADMIN } from './support/env';
import { linkFromMail, mailCount } from './support/mailpit';
// REQ_WW-85 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

async function invite(request: any, token: string, data: object) {
  return request.post('/api/v1/invitations', { ...asBearer(token), data });
}

test('a fleet manager invites a technician who activates the account and signs in', async ({ browser, request }) => {
  const account = await provisionAccount(browser, request, 'FLEET_MANAGER', 'TECHNICIAN');
  const context = await browser.newContext();
  const page = await context.newPage();
  await signIn(page, account.email, account.password);
  await expect(page.getByTestId('who')).toHaveText(account.name);
  await expect(page).toHaveURL(/\/app\/technician$/);
  await openAccount(page);
  await expect(page.getByTestId('roles')).toHaveText('TECHNICIAN');
  await context.close();
});

test('a client manager invites an employee into their own organization through the UI', async ({ browser, page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client/members');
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
  await openAccount(employee);
  await expect(employee.getByTestId('roles')).toHaveText('EMPLOYEE');
  await expect(employee.getByText('Hospital da Ria', { exact: true }).first()).toBeVisible();
  await context.close();
});

test('an administrator, using only the ADMIN identity in the UI, invites a client manager into a client organization', async ({ browser, page }) => {
  await signInAs(page, 'ADMIN');
  const form = page.getByRole('form', { name: 'Invite a user' });
  // The organization list comes from the provisioning endpoint: client organizations only, never the operator.
  await form.getByLabel('Role').selectOption('CLIENT_MANAGER');
  const options = await form.getByLabel('Organization').locator('option').allTextContents();
  expect(options).toEqual(expect.arrayContaining(['Hospital da Ria', 'Universidade de Aveiro']));
  expect(options).not.toContain('Work Wheels');
  const email = uniqueEmail('adm-cm');
  await form.getByLabel('Full name').fill('Admin Invited');
  await form.getByLabel('Email').fill(email);
  await form.getByLabel('Organization').selectOption({ label: 'Universidade de Aveiro' });
  await page.getByRole('button', { name: 'Send invitation' }).click();
  await expect(page.getByRole('status').filter({ hasText: `Invitation sent to ${email}` })).toBeVisible();

  const password = GOOD_PASSWORD();
  await activate(browser, email, password);
  const context = await browser.newContext();
  const manager = await context.newPage();
  await signIn(manager, email, password);
  await openAccount(manager);
  await expect(manager.getByTestId('roles')).toHaveText('CLIENT_MANAGER');
  await expect(manager.getByText('Universidade de Aveiro', { exact: true }).first()).toBeVisible();
  await context.close();

  // A fleet manager is invited without choosing an organization (always the operator).
  await form.getByLabel('Role').selectOption('FLEET_MANAGER');
  const fleetEmail = uniqueEmail('adm-fm');
  await form.getByLabel('Full name').fill('Admin Fleet');
  await form.getByLabel('Email').fill(fleetEmail);
  await page.getByRole('button', { name: 'Send invitation' }).click();
  await expect(page.getByRole('status').filter({ hasText: `Invitation sent to ${fleetEmail}` })).toBeVisible();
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
  await openAccount(page);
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

test('a person with two roles is offered the union of what each may invite, in both areas', async ({ page }) => {
  await signIn(page, FLEET_MANAGER_ADMIN.username, env.password);
  await expect(page.getByTestId('who')).toHaveText(FLEET_MANAGER_ADMIN.name);
  const form = page.getByRole('form', { name: 'Invite a user' });
  // The fleet area has sections: its invitation form is in People.
  const invitePage = (area: string) => (area === '/app/fleet' ? '/app/fleet/people' : area);
  for (const area of FLEET_MANAGER_ADMIN.areas) {
    await page.goto(invitePage(area));
    await expect(form.getByLabel('Role').locator('option')).toHaveText(['FLEET_MANAGER', 'CLIENT_MANAGER', 'TECHNICIAN']);
  }
  // The fleet area offers what only the administrator half of this person may invite, and the backend accepts it.
  await page.goto('/app/fleet/people');
  const email = uniqueEmail('union');
  await form.getByLabel('Role').selectOption('FLEET_MANAGER');
  await form.getByLabel('Full name').fill('Union Invited');
  await form.getByLabel('Email').fill(email);
  await form.getByRole('button', { name: 'Send invitation' }).click();
  await expect(page.getByRole('status').filter({ hasText: `Invitation sent to ${email}` })).toBeVisible();
});

test('a field outside the contract refuses the invitation: nothing is stored and no mail leaves', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const email = uniqueEmail('extra');
  for (const extra of [{ roles: ['ADMIN'] }, { status: 'ACCEPTED' }, { inviter: 'someone' }]) {
    const refused = await invite(request, client.token, { email, name: 'Extra', role: 'EMPLOYEE', ...extra });
    expect(refused.status(), JSON.stringify(extra)).toBe(400);
    expect((await refused.json()).code).toBe('INVALID_REQUEST');
  }
  // The address is free: the same invitation without the extra field is the first one, with the only mail.
  expect((await invite(request, client.token, { email, name: 'Extra', role: 'EMPLOYEE' })).status()).toBe(201);
  await linkFromMail(email, /activate your work wheels account/i);
  expect(await mailCount(email)).toBe(1);
  await client.context.close();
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
  akShell(`from authentik.stages.invitation.models import Invitation\nInvitation.objects.filter(pk=${JSON.stringify(token)}).update(expires='2020-01-01T00:00:00Z')`);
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
  const email = uniqueEmail('orphan');
  const password = GOOD_PASSWORD();
  createAuthentikUser(email, password);
  await signIn(page, email, password);
  await expect(page.getByRole('alert')).toContainText(/not provisioned/i);
  await context.close();
});

test('a token with a business group but no membership is refused by every privileged endpoint called directly', async ({ browser, request }) => {
  const username = uniqueEmail('ghost');
  const password = GOOD_PASSWORD();
  createAuthentikUser(username, password, ['work-wheels-fleet-manager']);
  const token = bearerFor(username, password);
  for (const path of ['/api/v1/vehicles', '/api/v1/organizations', '/api/v1/demo/fleet']) {
    expect((await request.get(path, asBearer(token))).status(), `GET ${path}`).toBe(403);
  }
  expect((await invite(request, token, { email: uniqueEmail('x'), name: 'X', role: 'CLIENT_MANAGER' })).status()).toBe(403);
  expect((await request.post('/api/v1/vehicles', { ...asBearer(token), data: { identifier: 'GHOST-1', type: 'ELECTRIC_BIKE', attributes: {} } })).status()).toBe(403);
  expect((await request.get('/api/v1/me', asBearer(token))).status()).toBe(403);
});

test('an expired pending invitation is replaced by a fresh one; the old link stays dead', async ({ browser, request }) => {
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const email = uniqueEmail('renew');
  expect((await invite(request, fleet.token, { email, name: 'Renew', role: 'TECHNICIAN' })).status()).toBe(201);
  // Still valid: a second invitation for the same address stays refused.
  expect((await invite(request, fleet.token, { email, name: 'Renew', role: 'TECHNICIAN' })).status()).toBe(409);
  const oldLink = await linkFromMail(email, /activate your work wheels account/i);
  dbSql(`UPDATE invitation SET expires_at = now() - interval '1 minute' WHERE lower(email) = '${email}'`);
  const renewed = await invite(request, fleet.token, { email, name: 'Renew', role: 'TECHNICIAN' });
  expect(renewed.status(), await renewed.text()).toBe(201);
  await fleet.context.close();

  const stale = await browser.newContext();
  const stalePage = await stale.newPage();
  await stalePage.goto(oldLink);
  await expect(stalePage.getByText(/invalid, has expired, or has already been used/i)).toBeVisible();
  await stale.close();

  const password = GOOD_PASSWORD();
  await expect.poll(() => mailCount(email)).toBe(2);
  const newLink = await linkFromMail(email, /activate your work wheels account/i); // newest first
  expect(newLink).not.toBe(oldLink);
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(newLink);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByLabel('Password (repeat)').fill(password);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByTestId('who')).toBeVisible({ timeout: 20_000 });
  await openAccount(page);
  await expect(page.getByTestId('roles')).toHaveText('TECHNICIAN');
  await context.close();
});
