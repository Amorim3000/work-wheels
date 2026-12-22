import AxeBuilder from '@axe-core/playwright';
import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import { asBearer, filterList, personaSession } from './support/app';
// REQ_WW-33 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-33 through the real stack: the fleet manager moves a vehicle between two hubs of a client organization, the
// technician starts it, is refused while the destination is full and completes it once there is a place. The in-transit
// phase is proposal XD-13, pending the Product Owner.

const unique = () => `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
const panel = (page: Page) => page.getByRole('main');

async function ok<T>(response: Awaited<ReturnType<APIRequestContext['get']>>, status = 200): Promise<T> {
  expect(response.status(), await response.text()).toBe(status);
  return (await response.json()) as T;
}

/** A client organization of its own, so no other test's figures change, with two hubs and one vehicle parked at each. */
async function setUp(request: APIRequestContext, token: string, tag: string) {
  const { id: organizationId } = await ok<{ id: string }>(
    await request.post('/api/v1/organizations', { ...asBearer(token), data: { name: `E2E Reloc ${tag}` } }),
    201,
  );
  const hub = async (name: string, physicalCapacity: number) =>
    ok<{ id: string; name: string }>(
      await request.post('/api/v1/hubs', {
        ...asBearer(token),
        data: { organizationId, name, location: 'E2E', latitude: 40.6, longitude: -8.6, physicalCapacity },
      }),
      201,
    );
  const origin = await hub(`Reloc origin ${tag}`, 500);
  const destination = await hub(`Reloc destination ${tag}`, 1);
  // Allocation takes any vehicle of the pool, so two of our own are added first.
  for (const n of [1, 2]) {
    await ok(
      await request.post('/api/v1/vehicles', {
        ...asBearer(token),
        data: { identifier: `E2E-REL-${tag}-${n}`, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E' } },
      }),
      201,
    );
  }
  const allocation = await ok<{ allocatedVehicleIds: string[] }>(
    await request.post(`/api/v1/organizations/${organizationId}/vehicle-allocations`, {
      ...asBearer(token),
      data: { vehicleCount: 2 },
    }),
  );
  const [moving, occupant] = allocation.allocatedVehicleIds;
  for (const [vehicle, hubId] of [
    [moving, origin.id],
    [occupant, destination.id],
  ]) {
    await ok(await request.put(`/api/v1/vehicles/${vehicle}/current-hub`, { ...asBearer(token), data: { hubId } }));
  }
  const { identifier } = await ok<{ identifier: string }>(await request.get(`/api/v1/vehicles/${moving}`, asBearer(token)));
  return { origin, destination, moving, identifier };
}

async function count(request: APIRequestContext, token: string, hubId: string) {
  return (await ok<{ currentCount: number }>(await request.get(`/api/v1/hubs/${hubId}`, asBearer(token)))).currentCount;
}

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page }).include('main').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
}

test('a vehicle is relocated between two hubs, waiting while the destination is full', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = (await ok<{ subject: string }>(await request.get('/api/v1/me', asBearer(tech.token)))).subject;
  const { origin, destination, moving, identifier } = await setUp(request, manager.token, unique());

  // The fleet manager creates the relocation and assigns it, from the keyboard.
  await manager.page.goto('/app/fleet/tickets');
  const form = panel(manager.page).getByRole('form', { name: 'Relocate a vehicle' });
  await form.getByLabel('Vehicle to move').selectOption(moving);
  await expect(form.getByLabel('From', { exact: true })).toHaveValue(origin.name);
  await form.getByRole('combobox', { name: 'To', exact: true }).selectOption(destination.id);
  await expect(form).toContainText('This hub is full now.');
  await form.getByLabel('Reason for the move').fill('Rebalance the hubs');
  await form.getByRole('button', { name: 'Create relocation' }).press('Enter');
  await expect(form.getByRole('status')).toContainText(`Relocation of ${identifier}`);
  await filterList(manager.page, 'Filter by vehicle', identifier);
  const row = panel(manager.page).getByRole('table', { name: 'Open tickets' }).getByRole('row').filter({ hasText: origin.name });
  await expect(row).toContainText(`${origin.name} → ${destination.name}`);
  await row.getByLabel(`Technician for ${identifier}, Relocation`).selectOption(me);
  await row.getByRole('button', { name: `Assign technician to ${identifier}, Relocation` }).click();
  await expect(row).toContainText('Assigned');
  await accessible(manager.page);

  // The technician starts it on a phone: the origin place is freed at once.
  await tech.page.setViewportSize({ width: 390, height: 844 });
  await tech.page.goto('/app/technician');
  const card = panel(tech.page).getByRole('listitem').filter({ hasText: destination.name });
  await expect(card).toContainText(`At ${origin.name}`);
  await card.getByRole('button', { name: `Start relocation: ${identifier}` }).click();
  await expect(panel(tech.page).getByRole('status').filter({ hasText: 'is in transit' })).toBeFocused();
  await expect(card).toContainText(`In transit to ${destination.name}`);
  await manager.page.reload();
  await filterList(manager.page, 'Filter by vehicle', identifier); // a reload clears the filter; the row may be on a later page
  await expect(row).toContainText(`In transit to ${destination.name}`);
  expect(await count(request, manager.token, origin.id)).toBe(0);
  expect(await count(request, manager.token, destination.id)).toBe(1);

  // The destination is full: refused, and the screen never says it was done.
  await card.getByRole('button', { name: new RegExp(`Details for ${identifier}`) }).click();
  const detail = panel(tech.page).getByRole('region', { name: 'Ticket detail' });
  await detail.getByRole('button', { name: `Complete relocation: ${identifier}` }).click();
  await expect(detail.getByRole('alert')).toContainText('The destination hub is full.');
  await expect(detail.getByRole('alert')).toBeFocused();
  await expect(detail.getByText('In progress', { exact: true })).toBeVisible();
  await accessible(tech.page);

  // A place opens, and the same button completes it.
  const hubNow = await ok<{ version: number }>(await request.get(`/api/v1/hubs/${destination.id}`, asBearer(manager.token)));
  await ok(
    await request.put(`/api/v1/hubs/${destination.id}/capacity`, {
      ...asBearer(manager.token),
      data: { physicalCapacity: 2, version: hubNow.version },
    }),
  );
  await detail.getByRole('button', { name: `Complete relocation: ${identifier}` }).click();
  await expect(
    panel(tech.page).getByRole('status').filter({ hasText: `Relocation completed. ${identifier} is at ${destination.name}.` }),
  ).toBeFocused();
  const completed = panel(tech.page).getByRole('region', { name: 'Completed relocation' });
  await expect(completed).toContainText(`At ${destination.name}`);
  await expect(panel(tech.page).getByRole('button', { name: new RegExp(`Details for ${identifier}`) })).toHaveCount(0);
  expect(await count(request, manager.token, destination.id)).toBe(2);
  expect(await count(request, manager.token, origin.id)).toBe(0);
  await manager.context.close();
  await tech.context.close();
});
