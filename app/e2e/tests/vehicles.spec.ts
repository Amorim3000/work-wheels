import { expect, test, type Page } from '@playwright/test';
import { randomBytes } from 'node:crypto';
import { asBearer, dbSql, personaSession, signInAs } from './support/app';

// US05 / WW-25 through the real UI: frontend, backend, PostgreSQL and Authentik (no mocks). The database persists between runs,
// so every vehicle uses a fresh identifier. The API rules themselves are covered by the backend Cucumber suite (WW-60...WW-101);
// these tests prove the screens drive them correctly and enforce the input formats the browser is responsible for.

// Synthetic organizations of the demo seed (DevSeeder): Rui Tavares manages HOSPITAL.
const HOSPITAL = 'c5a995de-49f9-4541-9e48-57186f68e851';
const UNIVERSITY = '7d2f4c9e-5b1a-4f6e-9c3d-1e8a0b7c4d22';

// Every identifier a test may create is recorded and deleted after the test (attributes and telemetry state cascade), so runs
// against the long-lived development stack leave no vehicles behind. There is no delete endpoint, hence test-only SQL.
let created: string[] = [];
const track = (identifier: string) => (created.push(identifier), identifier);
const uniqueId = (prefix = 'E2E') => track(`${prefix}-${randomBytes(4).toString('hex').toUpperCase()}`);
test.afterEach(() => {
  if (created.length === 0) return;
  const list = created.map((id) => `'${id.toLowerCase().replace(/'/g, "''")}'`).join(', ');
  dbSql(`DELETE FROM vehicle WHERE lower(identifier) IN (${list})`);
  created = [];
});

async function openVehicles(page: Page) {
  await page.getByRole('navigation', { name: 'Fleet operations sections' }).getByRole('link', { name: 'Vehicles' }).click();
  await expect(page).toHaveURL(/\/app\/fleet\/vehicles$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Vehicles' })).toBeVisible();
}

async function register(page: Page, identifier: string, model: string, type = 'Electric bike') {
  await page.getByRole('button', { name: 'Register vehicle' }).click();
  const form = page.getByRole('form', { name: 'Register a vehicle' });
  await form.getByLabel('Identifier').fill(identifier);
  await form.getByLabel('Type').selectOption({ label: type });
  await form.getByLabel('Model').fill(model);
  return form;
}

const row = (page: Page, identifier: string) => page.getByRole('row').filter({ hasText: identifier });

test('a Fleet Manager registers a vehicle and it is listed once, available, not offered and unallocated', async ({ page }) => {
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  const form = await register(page, id, 'Urban 500');
  await form.getByRole('button', { name: 'Add detail' }).click();
  await form.getByLabel('Name').fill('colour');
  await form.getByLabel('Value').fill('teal');
  await form.getByRole('button', { name: 'Save vehicle' }).click();

  await expect(page.getByRole('status')).toHaveText(`Vehicle ${id} registered (inactive).`);
  await expect(form).toBeHidden();
  await expect(row(page, id)).toHaveCount(1);
  await expect(row(page, id).getByRole('cell')).toHaveText([id, 'Electric bike', 'Urban 500', 'Available', 'No', 'Unallocated', 'Edit']);

  // Persisted by the backend, not only held in the page: a fresh load still lists it once.
  await page.reload();
  await expect(row(page, id)).toHaveCount(1);
});

test('a Fleet Manager edits type, model and details; the identifier stays locked', async ({ page }) => {
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  await (await register(page, id, 'Urban 500')).getByRole('button', { name: 'Save vehicle' }).click();
  await expect(row(page, id)).toHaveCount(1);

  await page.getByRole('button', { name: `Edit ${id}` }).click();
  const form = page.getByRole('form', { name: `Edit ${id}` });
  await expect(form.getByRole('heading', { name: `Edit ${id}` })).toBeFocused();
  await expect(form.getByLabel('Identifier')).toBeDisabled();
  await form.getByLabel('Type').selectOption({ label: 'Cargo bike' });
  await form.getByLabel('Model').fill('Cargo 2');
  await form.getByRole('button', { name: 'Add detail' }).click();
  await form.getByLabel('Name').fill('max_load_kg');
  await form.getByLabel('Value').fill('100');
  await form.getByRole('button', { name: 'Save changes' }).click();

  await expect(page.getByRole('status')).toHaveText(`Vehicle ${id} updated.`);
  await expect(form).toHaveCount(0);
  await page.reload();
  await expect(row(page, id).getByRole('cell')).toHaveText([id, 'Cargo bike', 'Cargo 2', 'Available', 'No', 'Unallocated', 'Edit']);
  await page.getByRole('button', { name: `Edit ${id}` }).click();
  const reopened = page.getByRole('form', { name: `Edit ${id}` });
  await expect(reopened.getByLabel('Name')).toHaveValue('max_load_kg');
  await expect(reopened.getByLabel('Value')).toHaveValue('100');
});

test('a duplicate identifier in another letter case is refused and the original is unchanged', async ({ page }) => {
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  await (await register(page, id, 'Original')).getByRole('button', { name: 'Save vehicle' }).click();
  await expect(row(page, id)).toHaveCount(1);

  const form = await register(page, id.toLowerCase(), 'Impostor');
  await form.getByRole('button', { name: 'Save vehicle' }).click();
  await expect(form.getByRole('alert')).toHaveText('A vehicle with this identifier already exists.');
  await expect(form.getByLabel('Identifier')).toHaveValue(id.toLowerCase());
  await page.reload();
  await expect(page.getByRole('row').filter({ hasText: new RegExp(id, 'i') })).toHaveCount(1);
  await expect(row(page, id).getByRole('cell').nth(2)).toHaveText('Original');
});

test('the browser blocks identifiers and detail names the backend would reject, before any request', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  const posts: string[] = [];
  page.on('request', (r) => {
    if (r.method() === 'POST' && r.url().endsWith('/api/v1/vehicles')) posts.push(r.url());
  });

  for (const bad of ['ab', '-starts-with-dash', 'has space', 'bad/slash']) {
    const form = await register(page, bad, 'Urban 500');
    await form.getByRole('button', { name: 'Save vehicle' }).click();
    expect(await form.getByLabel('Identifier').evaluate((el: HTMLInputElement) => el.validity.valid), bad).toBe(false);
    await form.getByRole('button', { name: 'Cancel' }).click();
  }

  const form = await register(page, 'never-saved', 'Urban 500');
  await form.getByRole('button', { name: 'Add detail' }).click();
  for (const bad of ['Colour', '1st', 'battery-wh']) {
    await form.getByLabel('Name').fill(bad);
    await form.getByRole('button', { name: 'Save vehicle' }).click();
    expect(await form.getByLabel('Name').evaluate((el: HTMLInputElement) => el.validity.valid), bad).toBe(false);
  }
  expect(posts).toEqual([]);

  // The browser must not be stricter than the backend: the edge of what it accepts is registered.
  await form.getByLabel('Name').fill('battery_wh2');
  const edge = track(`1a.b_c-${randomBytes(4).toString('hex')}`);
  await form.getByLabel('Identifier').fill(edge);
  const [created] = await Promise.all([
    page.waitForResponse((r) => r.request().method() === 'POST' && r.url().endsWith('/api/v1/vehicles')),
    form.getByRole('button', { name: 'Save vehicle' }).click(),
  ]);
  expect(created.status()).toBe(201);
  await expect(row(page, edge)).toHaveCount(1);
});

test('an edit based on a stale version is refused, the editor closes and the list shows the newer data', async ({ browser, page, request }) => {
  const id = uniqueId();
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const created = await request.post('/api/v1/vehicles', {
    ...asBearer(fleet.token),
    data: { identifier: id, type: 'ELECTRIC_BIKE', attributes: { model: 'Urban 500' } },
  });
  expect(created.status(), await created.text()).toBe(201);
  const vehicle = await created.json();

  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  await page.getByRole('button', { name: `Edit ${id}` }).click();
  const form = page.getByRole('form', { name: `Edit ${id}` });
  await form.getByLabel('Model').fill('From the page');

  // Someone else saves first.
  const other = await request.put(`/api/v1/vehicles/${vehicle.id}`, {
    ...asBearer(fleet.token),
    data: { type: 'ELECTRIC_BIKE', attributes: { model: 'From elsewhere' }, version: vehicle.version },
  });
  expect(other.status(), await other.text()).toBe(200);

  await form.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByRole('region', { name: 'Vehicles' }).getByRole('alert')).toContainText('Someone else changed this vehicle');
  await expect(form).toHaveCount(0);
  await expect(row(page, id).getByRole('cell').nth(2)).toHaveText('From elsewhere');
  await fleet.context.close();
});

test('a Client Manager sees only their own organization\'s vehicles, read-only', async ({ browser, page, request }) => {
  // No endpoint allocates vehicles yet (US01 / WW-13), so the allocation is a test-only SQL fixture, like aging an invitation.
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const create = async (identifier: string) => {
    const r = await request.post('/api/v1/vehicles', {
      ...asBearer(fleet.token),
      data: { identifier, type: 'CARGO_BIKE', attributes: { model: 'Cargo 2' } },
    });
    expect(r.status(), await r.text()).toBe(201);
    return (await r.json()).id as string;
  };
  const own = uniqueId('OWN'), other = uniqueId('OTHER'), pool = uniqueId('POOL');
  dbSql(`UPDATE vehicle SET organization_id = '${HOSPITAL}' WHERE id = '${await create(own)}'`);
  dbSql(`UPDATE vehicle SET organization_id = '${UNIVERSITY}' WHERE id = '${await create(other)}'`);
  await create(pool);
  await fleet.context.close();

  await signInAs(page, 'CLIENT_MANAGER'); // Rui Tavares, Hospital da Ria
  const inventory = page.getByRole('region', { name: 'Vehicles' });
  await expect(inventory.getByRole('row').filter({ hasText: own })).toHaveCount(1);
  await expect(inventory.getByRole('row').filter({ hasText: other })).toHaveCount(0);
  await expect(inventory.getByRole('row').filter({ hasText: pool })).toHaveCount(0);
  await expect(inventory.getByRole('row').filter({ hasText: own }).getByRole('button')).toHaveCount(0);
  await expect(inventory.getByRole('button', { name: 'Register vehicle' })).toHaveCount(0);
  await expect(page.getByRole('form', { name: 'Register a vehicle' })).toHaveCount(0);
  await expect(inventory.getByRole('columnheader', { name: 'Organization' })).toHaveCount(0);
});
