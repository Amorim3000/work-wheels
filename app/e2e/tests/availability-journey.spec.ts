import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { randomBytes } from 'node:crypto';
import { GOOD_PASSWORD, activate, asBearer, bearerFor, provisionAccount, signIn, uniqueEmail } from './support/app';
import { env, PERSONAS } from './support/env';
// REQ_WW-29 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// No route is intercepted here: the browser session, the search, the booking and the database are the real ones.
interface Site { home: string; homeId: string; other: string; email: string; password: string }
let site: Site;

/**
 * A client organization of its own, so no other test's figures change, prepared as its managers would do it: two hubs
 * 600 m apart with two electric bikes and one, all active, a quota for the whole fleet and one invited employee.
 */
test.describe.configure({ mode: 'default' });
test.beforeAll(async ({ browser, request }) => {
  test.setTimeout(240_000);
  const tag = randomBytes(4).toString('hex');
  const operator = asBearer(bearerFor(PERSONAS.FLEET_MANAGER.username, env.password));
  const send = async (method: 'post' | 'put', path: string, data: object, status: number, as = operator) => {
    const response = await request[method](`/api/v1${path}`, { ...as, data });
    expect(response.status(), `${path}: ${await response.text()}`).toBe(status);
    return response;
  };
  const { id: organizationId } = await (await send('post', '/organizations', { name: `E2E Search ${tag}` }, 201)).json();
  const hub = async (name: string, latitude: number): Promise<{ id: string; name: string }> =>
    (await send('post', '/hubs', { organizationId, name, location: 'E2E', latitude, longitude: -8.6, physicalCapacity: 500 }, 201)).json();
  const home = await hub(`Home ${tag}`, 40.6);
  const other = await hub(`Other ${tag}`, 40.6054);
  for (let n = 0; n < 3; n++) {
    await send('post', '/vehicles', { identifier: `E2E-AV-${tag}-${n}`, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E' } }, 201);
  }
  // The pool decides which vehicles are allocated and does not look at the type (it can hand over a cargo bike), so ask
  // for more than needed and place only electric bikes: two at home, one at the other hub.
  const allocation = await send('post', `/organizations/${organizationId}/vehicle-allocations`, { vehicleCount: 8 }, 200);
  const { allocatedVehicleIds }: { allocatedVehicleIds: string[] } = await allocation.json();
  const bikes: { id: string; version: number }[] = [];
  for (const id of allocatedVehicleIds) {
    const vehicle = await (await request.get(`/api/v1/vehicles/${id}`, operator)).json();
    if (vehicle.type === 'ELECTRIC_BIKE') bikes.push({ id, version: vehicle.version });
  }
  expect(bikes.length, 'the pool allocated fewer than three electric bikes').toBeGreaterThanOrEqual(3);
  for (const [n, { id }] of bikes.slice(0, 3).entries()) {
    await send('put', `/vehicles/${id}/current-hub`, { hubId: n < 2 ? home.id : other.id }, 200);
    const { version } = await (await request.get(`/api/v1/vehicles/${id}`, operator)).json();
    await send('post', `/vehicles/${id}/activate`, { version }, 200);
  }

  const manager = await provisionAccount(browser, request, 'FLEET_MANAGER', 'CLIENT_MANAGER', organizationId);
  const client = asBearer(bearerFor(manager.email, manager.password));
  const [department]: { id: string }[] = await (await request.get('/api/v1/departments', client)).json();
  await send('put', `/departments/${department.id}/quota`, { quota: 3 }, 200, client); // it starts at zero
  const employee = { email: uniqueEmail('rider'), password: GOOD_PASSWORD() };
  await send('post', '/invitations', { email: employee.email, name: 'E2E Rider', role: 'EMPLOYEE' }, 201, client);
  await activate(browser, employee.email, employee.password);
  site = { home: home.name, homeId: home.id, other: other.name, ...employee };
});

const signInAsRider = (page: Page) => signIn(page, site.email, site.password);

const searchPanel = (page: Page) => page.getByRole('region', { name: 'Search available vehicles' });
const bookingPanel = (page: Page) => page.getByRole('region', { name: 'Bookings' });

/** Each test works in its own day, inside the 30-day horizon, so that runs on a kept stack do not meet. */
function ownStart(firstDay: number): string {
  const minute = Math.floor(Math.random() * 5 * 24 * 60);
  const start = new Date(Date.now() + (firstDay * 24 * 60 + minute) * 60_000);
  start.setUTCSeconds(0, 0);
  return start.toISOString().replace('.000Z', 'Z');
}

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-label="Search available vehicles"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(result.violations).toEqual([]);
}

async function search(page: Page, values: { hub: string; start: string; minutes: number }) {
  const panel = searchPanel(page);
  await panel.getByLabel('Hub').selectOption({ label: values.hub });
  await panel.getByLabel('Vehicle type').selectOption('ELECTRIC_BIKE');
  await panel.getByLabel('Start').fill(values.start);
  await panel.getByLabel('Duration (minutes)').fill(String(values.minutes));
  await panel.getByRole('button', { name: 'Search', exact: true }).click();
}

const listed = async (page: Page) =>
  (await searchPanel(page).getByRole('listitem').allTextContents()).map((text) => text.split(' — ')[0].trim());

async function confirmBooking(page: Page): Promise<string> {
  await searchPanel(page).getByRole('button', { name: 'Continue to booking' }).click();
  await bookingPanel(page).getByRole('button', { name: 'Confirm booking' }).click();
  const confirmation = bookingPanel(page).getByRole('status');
  await expect(confirmation).toHaveText(/^Booking confirmed on \S+ \(CONFIRMED\)\.$/);
  return (await confirmation.textContent())!.split(' ')[3];
}

/** Books every electric bike at the hub for the interval, through the public API. */
async function bookAll(request: APIRequestContext, hubId: string, start: string, minutes: number): Promise<number> {
  const bearer = asBearer(bearerFor(site.email, site.password));
  for (let booked = 0; booked < 5; booked++) {
    const response = await request.post('/api/v1/bookings', {
      ...bearer,
      data: { hubId, type: 'ELECTRIC_BIKE', start, durationMinutes: minutes },
    });
    if (response.status() === 409) return booked;
    expect(response.status(), await response.text()).toBe(201);
  }
  throw new Error('the hub never ran out of vehicles');
}

test('SLO8: from opening the app to a confirmed booking in at most three screens', async ({ page }) => {
  // A screen is a page the person sees. "/" and "/app" only replace themselves with the right page (App.tsx), and the
  // server-side steps of the sign-in show nothing; the Authentik sign-in form (/if/flow/...) is a screen and counts.
  const screens = new Set<string>();
  page.on('framenavigated', (frame) => {
    const path = new URL(frame.url()).pathname;
    if (frame === page.mainFrame() && /^\/(login|if\/flow\/[^/]+|app\/.+)\/?$/.test(path)) screens.add(path);
  });
  const start = ownStart(2);
  await signInAsRider(page);
  await expect(searchPanel(page)).toBeVisible();

  await search(page, { hub: site.home, start, minutes: 45 });
  await expect(searchPanel(page).getByRole('heading', { name: '2 vehicles available' })).toBeVisible();
  const offered = await listed(page);
  expect(offered).toHaveLength(2);
  await accessible(page);

  const assigned = await confirmBooking(page);
  expect(assigned, 'the first vehicle of the list is the one assigned').toBe(offered[0]);
  const row = bookingPanel(page).getByRole('row').filter({ hasText: start });
  await expect(row).toContainText(assigned);
  await expect(row).toContainText('CONFIRMED');
  test.info().annotations.push({ type: 'SLO8 screens', description: [...screens].join(' -> ') });
  expect([...screens], 'the count includes the last page').toContain('/app/employee');
  expect(screens.size, [...screens].join(', ')).toBeLessThanOrEqual(3);

  await searchPanel(page).getByRole('button', { name: 'Search', exact: true }).click();
  await expect(searchPanel(page).getByRole('heading', { name: '1 vehicle available' })).toBeVisible();
  expect(await listed(page)).toEqual(offered.slice(1));
});

test('when the hub has nothing free, its alternatives are real and can be booked', async ({ page, request }) => {
  const start = ownStart(9);
  expect(await bookAll(request, site.homeId, start, 60)).toBe(2);

  await signInAsRider(page);
  await search(page, { hub: site.home, start, minutes: 60 });
  const panel = searchPanel(page);
  await expect(panel.getByRole('heading', { name: 'No vehicles available' })).toBeVisible();
  await expect(panel.getByText('No vehicle can be booked for the full interval.')).toBeVisible();
  await expect(panel.getByRole('button', { name: 'Continue to booking' })).toBeHidden();
  const next = new Date(Date.parse(start) + 70 * 60_000).toISOString().replace('.000Z', 'Z');
  const nextStart = panel.getByRole('button', { name: `Try next free start: ${next}` });
  await expect(nextStart, 'one hour plus the ten minutes of turnaround').toBeVisible();
  const otherHub = panel.getByRole('button', { name: new RegExp(`^Try ${site.other} \\(60\\d m\\)$`) });
  await expect(otherHub).toBeVisible();
  await accessible(page);

  await otherHub.click();
  await expect(panel.getByRole('heading', { name: '1 vehicle available' })).toBeVisible();
  await expect(panel.getByLabel('Hub').locator('option:checked')).toHaveText(site.other);

  await search(page, { hub: site.home, start, minutes: 60 });
  await nextStart.click();
  await expect(panel.getByRole('heading', { name: '2 vehicles available' })).toBeVisible();
  await confirmBooking(page);
  await expect(bookingPanel(page).getByRole('row').filter({ hasText: next })).toContainText('CONFIRMED');
});

test('a refused search explains the field and stays accessible', async ({ page }) => {
  await signInAsRider(page);
  const panel = searchPanel(page);
  await search(page, { hub: site.home, start: '2030-01-01T10:00:00', minutes: 5000 });
  await expect(panel.getByRole('alert').filter({ hasText: 'Check the highlighted fields.' })).toBeVisible();
  await expect(panel.locator('label', { hasText: 'Start' }).getByRole('alert')).toBeVisible();
  await expect(panel.locator('label', { hasText: 'Duration' }).getByRole('alert')).toBeVisible();
  await expect(panel.getByRole('heading', { name: /vehicles? available/i })).toBeHidden();
  await accessible(page);
});
