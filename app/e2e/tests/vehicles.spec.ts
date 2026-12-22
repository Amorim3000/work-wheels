import { expect, test, type Page } from '@playwright/test';
import { randomBytes } from 'node:crypto';
import { asBearer, dbSql, filterList, personaSession, signInAs } from './support/app';
// REQ_WW-25 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// US05 / WW-25 through the real UI: frontend, backend, PostgreSQL and Authentik (no mocks). These tests prove only that the
// pieces work together. Business rules (initial state, uniqueness, version conflicts, validation) belong to the backend tests
// (VehicleTest, VehicleApiIT, Cucumber WW-60...WW-101); screen behaviour (messages, locked fields, focus, read-only mode,
// browser formats) to the component tests in app/frontend/src/pages/Vehicles.test.ts. The one deliberate overlap is tenant
// isolation (last test): it is security, and only here does a real Authentik identity decide the organization.

// Synthetic organizations of the demo seed (DevSeeder): Rui Tavares manages HOSPITAL.
const HOSPITAL = 'c5a995de-49f9-4541-9e48-57186f68e851';
const UNIVERSITY = '7d2f4c9e-5b1a-4f6e-9c3d-1e8a0b7c4d22';

// Every identifier a test may create is recorded and deleted after the test (attributes and telemetry state cascade), so runs
// against the long-lived development stack leave no vehicles behind. There is no delete endpoint, hence test-only SQL.
let created: string[] = [];
const track = (identifier: string) => (created.push(identifier), identifier);
const uniqueId = (prefix = 'E2E') => track(`${prefix}-${randomBytes(4).toString('hex').toUpperCase()}`);
test.afterEach(() => {
  const ids = created;
  created = []; // reset first, so a failed delete cannot leak identifiers into the next test
  if (ids.length === 0) return;
  const list = ids.map((id) => `'${id.toLowerCase().replace(/'/g, "''")}'`).join(', ');
  // The lifecycle history (V19) is append-only and references the vehicle: test cleanup lifts that protection for its own
  // fixtures only (one psql call is one transaction, so the trigger is never left disabled).
  const mine = `SELECT id FROM vehicle WHERE lower(identifier) IN (${list})`;
  dbSql(
    `ALTER TABLE vehicle_lifecycle_change DISABLE TRIGGER USER; DELETE FROM vehicle_lifecycle_change WHERE vehicle_id IN (${mine});` +
      ` ALTER TABLE vehicle_lifecycle_change ENABLE TRIGGER USER; DELETE FROM vehicle WHERE lower(identifier) IN (${list})`,
  );
});

async function openVehicles(page: Page) {
  await page.getByRole('navigation', { name: 'Fleet sections' }).getByRole('link', { name: 'Vehicles' }).click();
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

test('a Fleet Manager registers a vehicle and it is still listed after a reload', async ({ page }) => {
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  const form = await register(page, id, 'Urban 500');
  await form.getByRole('button', { name: 'Add detail' }).click();
  await form.getByLabel('Name').fill('colour');
  await form.getByLabel('Value').fill('teal');
  await form.getByRole('button', { name: 'Save vehicle' }).click();
  await filterList(page, 'Filter by identifier', id);
  await expect(row(page, id)).toHaveCount(1);

  await page.reload();
  await filterList(page, 'Filter by identifier', id);
  await expect(row(page, id)).toHaveCount(1);
  await expect(row(page, id).getByRole('cell').nth(2)).toHaveText('Urban 500');
});

test('a Fleet Manager edits a vehicle and the changes come back from the server', async ({ page }) => {
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  await (await register(page, id, 'Urban 500')).getByRole('button', { name: 'Save vehicle' }).click();
  await filterList(page, 'Filter by identifier', id);
  await expect(row(page, id)).toHaveCount(1);

  await page.getByRole('button', { name: `Edit ${id}` }).click();
  const form = page.getByRole('form', { name: `Edit ${id}` });
  await form.getByLabel('Type').selectOption({ label: 'Cargo bike' });
  await form.getByLabel('Model').fill('Cargo 2');
  await form.getByRole('button', { name: 'Add detail' }).click();
  await form.getByLabel('Name').fill('max_load_kg');
  await form.getByLabel('Value').fill('100');
  await form.getByRole('button', { name: 'Save changes' }).click();
  // A wrong or missing version would be refused here (409 / 422), so this also proves the version round trip.
  // Scoped to the inventory: while the save is in flight the section menu shows its own "Saving…" status, so a page-wide
  // status locator could match two elements.
  await expect(page.getByRole('region', { name: 'Vehicles' }).getByRole('status')).toHaveText(`Vehicle ${id} updated.`);

  await page.reload();
  await filterList(page, 'Filter by identifier', id);
  await expect(row(page, id).getByRole('cell').nth(1)).toHaveText('Cargo bike');
  await expect(row(page, id).getByRole('cell').nth(2)).toHaveText('Cargo 2');
  await page.getByRole('button', { name: `Edit ${id}` }).click();
  const reopened = page.getByRole('form', { name: `Edit ${id}` });
  await expect(reopened.getByLabel('Name')).toHaveValue('max_load_kg');
  await expect(reopened.getByLabel('Value')).toHaveValue('100');
});

test('backend refusals reach the user as readable messages', async ({ page }) => {
  // The real error bodies (Problem Details with `code`, and `fields` for 422) must be what the screen parses; the rules
  // themselves are WW-61 (uniqueness) and WW-64 (validation).
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  await (await register(page, id, 'Original')).getByRole('button', { name: 'Save vehicle' }).click();
  await filterList(page, 'Filter by identifier', id);
  await expect(row(page, id)).toHaveCount(1);

  const form = await register(page, id, 'Duplicate');
  await form.getByRole('button', { name: 'Save vehicle' }).click();
  await expect(form.getByRole('alert')).toHaveText('A vehicle with this identifier already exists.');

  // A blank model passes the browser's `required` but not the backend (422 with the invalid field).
  await form.getByLabel('Identifier').fill(uniqueId());
  await form.getByLabel('Model').fill('   ');
  await form.getByRole('button', { name: 'Save vehicle' }).click();
  await expect(form.getByRole('alert')).toContainText('Check the form:');
  await expect(form.getByRole('alert').getByRole('listitem')).toHaveText(['model: is required']);
});

test('a Fleet Manager activates, deactivates and retires a vehicle', async ({ page }) => {
  // The rules of the matrix are backend tests (VehicleLifecycleTest, VehicleLifecycleApiIT); this proves the buttons,
  // confirmations and versions work against the real stack.
  const id = uniqueId();
  await signInAs(page, 'FLEET_MANAGER');
  await openVehicles(page);
  await (await register(page, id, 'Urban 500')).getByRole('button', { name: 'Save vehicle' }).click();
  await filterList(page, 'Filter by identifier', id);
  const activation = row(page, id).getByRole('cell').nth(4);
  await expect(activation).toHaveText('Inactive');

  for (const [button, status] of [
    ['Activate', 'Active'],
    ['Deactivate', 'Inactive'],
    ['Retire', 'Inactive'],
  ]) {
    await page.getByRole('button', { name: `${button} ${id}` }).click();
    await page.getByRole('group', { name: `${button} ${id}?` }).getByRole('button', { name: button }).click();
    await expect(page.getByRole('group', { name: `${button} ${id}?` })).toHaveCount(0);
    await expect(activation).toHaveText(status);
  }

  await page.reload();
  await filterList(page, 'Filter by identifier', id);
  await expect(row(page, id).getByRole('cell').nth(3)).toHaveText('Retired');
  // An unallocated retired vehicle has nothing left to do.
  await expect(row(page, id).getByRole('button')).toHaveCount(0);
});

test('a Client Manager sees only their own organization\'s vehicles', async ({ browser, page, request }) => {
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
  try {
    dbSql(`UPDATE vehicle SET organization_id = '${HOSPITAL}' WHERE id = '${await create(own)}'`);
    dbSql(`UPDATE vehicle SET organization_id = '${UNIVERSITY}' WHERE id = '${await create(other)}'`);
    await create(pool);
  } finally {
    await fleet.context.close();
  }

  await signInAs(page, 'CLIENT_MANAGER'); // Rui Tavares, Hospital da Ria
  await page.goto('/app/client/vehicles'); // WW-302: the organization's vehicles have their own page
  const inventory = page.getByRole('region', { name: 'Vehicles' });
  await filterList(page, 'Filter by identifier', own);
  await expect(inventory.getByRole('row').filter({ hasText: own })).toHaveCount(1);
  await filterList(page, 'Filter by identifier', other);
  await expect(inventory.getByRole('row').filter({ hasText: other })).toHaveCount(0);
  await filterList(page, 'Filter by identifier', pool);
  await expect(inventory.getByRole('row').filter({ hasText: pool })).toHaveCount(0);
});
