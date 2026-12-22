import { expect, test } from '@playwright/test';
import { akShell, provisionAccount, signIn, signInAs } from './support/app';
import { env, FLEET_MANAGER_ADMIN } from './support/env';
// REQ_WW-86 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-86 through the real stack: Authentik, BFF, PostgreSQL and the backend's real service account. Booking does not exist
// yet (WW-30/31/87), so the deactivation here cancels nothing; the booking effects are covered by fakes in the backend ITs.

// `ak shell` prints a banner first; the answer is its last line.
const isActiveInAuthentik = (email: string) =>
  akShell(`from authentik.core.models import User\nprint(User.objects.get(email=${JSON.stringify(email)}).is_active)`)
    .trim()
    .split('\n')
    .pop();

test('the administrator finds a new employee, deactivates them and Authentik stops their sign-in', async ({ page, browser, request }) => {
  // provisionAccount activates the account: that is the person's first and only sign-in so far.
  const person = await provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE');

  await signIn(page, FLEET_MANAGER_ADMIN.username, env.password);
  await expect(page.getByTestId('who')).toHaveText(FLEET_MANAGER_ADMIN.name);
  await page.goto('/app/admin');
  const accounts = page.getByRole('region', { name: 'Accounts' });
  await accounts.getByLabel('Name or e-mail').fill(person.email);
  await accounts.getByRole('button', { name: 'Search' }).click();
  const row = accounts.getByRole('row').filter({ hasText: person.email });
  await expect(row).toHaveCount(1);
  await expect(row).toContainText('Active');
  // The profile of that first sign-in is already stored (Q16 proposal A).
  await expect(row.getByRole('rowheader')).toHaveText(person.name);

  const theirs = await browser.newContext();
  const theirPage = await theirs.newPage();
  await signIn(theirPage, person.email, person.password);
  await expect(theirPage.getByTestId('who')).toHaveText(person.name);

  await row.getByRole('button', { name: 'Deactivate' }).click();
  await row.getByRole('alertdialog').getByRole('button', { name: 'Confirm deactivation' }).click();
  await expect(row.getByRole('status')).toContainText('Deactivated');

  // Their open session gets nothing on its next request; Authentik has the account disabled.
  expect((await theirPage.request.get('/api/v1/me')).status()).toBe(403);
  await expect.poll(() => isActiveInAuthentik(person.email), { timeout: 60_000 }).toBe('False');
  await theirs.close();

  // The backend's service token reaches only that kind of user: never the Authentik superuser or an administrator.
  const service = { Authorization: `Bearer ${env.akToken}` };
  for (const username of ['akadmin', 'platform.admin']) {
    const found = await request.get(`${env.authentik}/api/v3/core/users/?username=${username}`, { headers: service });
    const [user] = (await found.json()).results;
    const change = await request.patch(`${env.authentik}/api/v3/core/users/${user.pk}/`, {
      headers: service,
      data: { email: 'taken-over@example.test' },
    });
    expect(change.status(), username).toBe(403);
  }

  // A new sign-in is refused by Authentik (the inactive seed user behaves the same, login.spec.ts).
  const again = await browser.newContext();
  const retry = await again.newPage();
  await signIn(retry, person.email, person.password);
  await expect(retry.getByRole('alert')).toBeVisible();
  await expect(retry.getByTestId('who')).toHaveCount(0);
  await expect(retry).not.toHaveURL(/\/app(\/|$)/);
  await again.close();
});

test('a person who is fleet manager and administrator sees both areas', async ({ page }) => {
  await signIn(page, FLEET_MANAGER_ADMIN.username, env.password);
  await expect(page.getByTestId('who')).toHaveText(FLEET_MANAGER_ADMIN.name);
  const nav = page.getByRole('navigation', { name: 'Primary' });
  await expect(nav.getByRole('link')).toHaveCount(2);
  for (const area of FLEET_MANAGER_ADMIN.areas) {
    await page.goto(area);
    await expect(page.getByRole('heading', { name: 'Access denied' })).toHaveCount(0);
  }
  await page.goto('/app/client');
  await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();
});

test('a fleet manager finds a person and is offered only the roles their organization can hold', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  // The role change sits in the People section of the sectioned fleet area.
  await page.goto('/app/fleet/people');
  const panel = page.getByRole('region', { name: 'Change roles' });
  await panel.getByLabel('Name or e-mail of the person').fill('Rui Tavares');
  await panel.getByRole('button', { name: 'Find' }).click();
  const row = panel.getByRole('row').filter({ hasText: 'Rui Tavares' });
  await expect(row.getByRole('checkbox')).toHaveCount(1);
  await expect(row.getByRole('checkbox', { name: 'client manager' })).toBeChecked();
  await expect(panel.getByRole('button', { name: 'Deactivate' })).toHaveCount(0);
  // The administrator's list stays closed to them.
  expect((await page.request.get('/api/v1/admin/accounts')).status()).toBe(403);
});
