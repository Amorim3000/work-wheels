import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { asBearer, personaSession, signInAs } from './support/app';
// REQ_WW-90 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-90 Q-06 (PO decision, 20 Dec 2026): the operator sets each client's contract availability target, 90 % by default.
test('the fleet manager sees the 90 % default of a new client and changes its target', async ({ page }) => {
  const name = `E2E Target ${Date.now().toString(36)}`;
  await signInAs(page, 'FLEET_MANAGER');
  // WW-302: organizations are created on their own page, which then opens Allocation with the new one selected.
  await page.goto('/app/fleet/organizations');
  const create = page.getByRole('form', { name: 'Create organization' });
  await create.getByLabel('Name').fill(name);
  await create.getByRole('button', { name: 'Create' }).click();
  await expect(page).toHaveURL(/\/app\/fleet\/allocation$/);

  const panel = page.getByRole('region', { name: 'Availability target' });
  await expect(panel).toContainText('90 %');
  const form = panel.getByRole('form', { name: `Availability target of ${name}` });
  await form.getByLabel('Target (%)').fill('101');
  await form.getByRole('button', { name: 'Save target' }).click();
  await expect(panel.getByRole('alert')).toContainText('from 0 to 100');

  await form.getByLabel('Target (%)').fill('92.5');
  await form.getByRole('button', { name: 'Save target' }).click();
  await expect(panel.getByRole('status')).toHaveText('Saved.');
  await expect(panel).toContainText('92.5 %');

  await form.getByLabel('Target (%)').fill('');
  await form.getByRole('button', { name: 'Save target' }).click();
  await expect(panel).toContainText('target unavailable');

  const result = await new AxeBuilder({ page }).include('[aria-label="Availability target"]').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
});

test('a client manager cannot read or set the target of their own contract', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const orgs = await request.get('/api/v1/organizations', asBearer(client.token));
  expect(orgs.status()).toBe(200);
  const own = (await orgs.json())[0].id as string;
  const read = await request.get(`/api/v1/organizations/${own}/availability-target`, asBearer(client.token));
  expect(read.status()).toBe(403);
  const write = await request.put(`/api/v1/organizations/${own}/availability-target`, {
    ...asBearer(client.token),
    data: { targetPercent: 50 },
  });
  expect(write.status()).toBe(403);
  await client.context.close();
});
