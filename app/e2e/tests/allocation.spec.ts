import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { asBearer, personaSession, signInAs } from './support/app';
// REQ_WW-13 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-13: the staged set-up of a client organization through the real stack (create, hub, allocate, invite).
test('the fleet manager sets up a new client organization and allocates vehicles to it', async ({ page, browser, request }) => {
  const tag = Date.now().toString(36);
  const name = `E2E Client ${tag}`;
  // Two pool vehicles of our own: this stack's inventory may hold none that is unallocated.
  const operator = await personaSession(browser, 'FLEET_MANAGER');
  for (const n of [1, 2]) {
    const vehicle = await request.post('/api/v1/vehicles', {
      ...asBearer(operator.token),
      data: { identifier: `e2e-pool-${tag}-${n}`, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E' } },
    });
    expect(vehicle.status(), await vehicle.text()).toBe(201);
  }
  await operator.context.close();
  await signInAs(page, 'FLEET_MANAGER');
  // WW-302: organizations are created on their own page, which then opens Allocation with the new one selected.
  await page.goto('/app/fleet/organizations');
  const create = page.getByRole('form', { name: 'Create organization' });
  await create.getByLabel('Name').fill(name);
  await create.getByRole('button', { name: 'Create' }).click();
  await expect(page).toHaveURL(/\/app\/fleet\/allocation$/);

  // The new organization is selected, and without hubs no vehicle can be allocated to it (BR23).
  const panel = page.getByRole('region', { name: 'Allocate vehicles' });
  await expect(panel.getByLabel('Client organization').locator('option:checked')).toHaveText(name);
  const count = panel.getByLabel('Number of vehicles');
  const submit = panel.getByRole('button', { name: 'Allocate' });
  await expect(panel).toContainText('0 in 0 hubs');
  await count.fill('1');
  await submit.click();
  await expect(panel.getByRole('alert')).toContainText('HUB_CAPACITY_BELOW_FLEET');

  // Its hubs are registered with the organization already chosen.
  await panel.getByRole('button', { name: 'Register its hubs' }).click();
  const hub = page.getByRole('form', { name: 'Register a hub' });
  await expect(hub.getByLabel('Organization').locator('option:checked')).toHaveText(name);
  await hub.getByLabel('Name').fill('Main');
  await hub.getByLabel('Location').fill('E2E car park');
  await hub.getByLabel('Latitude').fill('40.6345');
  await hub.getByLabel('Longitude').fill('-8.6502');
  await hub.getByLabel('Physical capacity').fill('200');
  await hub.getByRole('button', { name: 'Register hub' }).click();
  await expect(hub.getByRole('status')).toContainText('Main');

  // Keyboard only from the count to the submission.
  await page.goto('/app/fleet/allocation');
  await panel.getByLabel('Client organization').selectOption({ label: name });
  await expect(panel).toContainText('200 in 1 hub');
  await count.fill('1');
  await count.press('Enter');
  await expect(panel.getByRole('status')).toContainText(`1 vehicle allocated to ${name}, which now has 1.`);
  await expect(panel.locator('dl')).toContainText('Allocated vehicles1');

  // More than the pool holds: nothing is allocated and the available number is shown.
  await count.fill('150');
  await submit.click();
  await expect(panel.getByRole('alert')).toContainText(/only \d+ vehicles can be allocated/);
  await expect(panel.locator('dl')).toContainText('Allocated vehicles1');

  const accessibility = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
  expect(accessibility.violations).toEqual([]);
  await page.setViewportSize({ width: 360, height: 800 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await expect(submit).toBeVisible();

  // The first Client Manager is invited through the existing flow, with the organization preselected.
  await panel.getByRole('button', { name: 'Invite a Client Manager' }).click();
  const invite = page.getByRole('form', { name: 'Invite a user' });
  await expect(invite.getByLabel('Organization').locator('option:checked')).toHaveText(name);
  await invite.getByLabel('Full name').fill('E2E First Manager');
  await invite.getByLabel('Email').fill(`e2e-first-${Date.now().toString(36)}@example.test`);
  await invite.getByRole('button', { name: 'Send invitation' }).click();
  await expect(invite.getByRole('status')).toContainText('Invitation sent');
});
