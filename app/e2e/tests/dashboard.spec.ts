import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';
// REQ_WW-26 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// A select inside its label is named by the label and the selected option ("Client All clients"), hence the /^Client/ names.
// WW-26 UI contract (specs/WW-26-operator-dashboard/spec.md): the Overview of the Fleet area is the operator dashboard. The e2e
// database is shared by parallel tests, so real-stack tests check relations that hold in any one answer (the states add up to
// the total) and exact wording is checked with a stubbed answer. Exact counts are covered by DashboardApiIT and the Cucumber
// feature @REQ_WW-26.
const main = (page: Page) => page.getByRole('main');
const HOSPITAL = '00000000-0000-4000-8000-0000000000a1';
const CAMPUS = '00000000-0000-4000-8000-0000000000b2';

/** The label and value of every entry of a definition list, in order, as the user reads them. */
async function numbers(page: Page, list: string): Promise<Record<string, string>> {
  await expect(main(page).locator(`dl[aria-label="${list}"]`)).toBeVisible();
  const entries = await main(page).locator(`dl[aria-label="${list}"] > div`).evaluateAll((divs) =>
    divs.map((d) => [d.querySelector('dt')!.textContent!.trim(), d.querySelector('dd')!.textContent!.trim()]),
  );
  return Object.fromEntries(entries);
}

const stubbedFleet = {
  generatedAt: '2026-12-07T10:00:00Z',
  filter: { clientId: null, type: null },
  total: 7,
  byState: [
    { state: 'AVAILABLE', count: 2 }, { state: 'RESERVED', count: 1 }, { state: 'IN_USE', count: 1 },
    { state: 'MAINTENANCE', count: 2 }, { state: 'RETIRED', count: 1 },
  ],
  active: 3,
  inactive: 4,
  byType: [{ type: 'ELECTRIC_BIKE', count: 5 }, { type: 'CARGO_BIKE', count: 2 }],
  clients: [
    { id: HOSPITAL, name: 'Hospital da Ria', total: 4, available: 2, shortage: false },
    { id: CAMPUS, name: 'Universidade de Aveiro', total: 2, available: 0, shortage: true },
  ],
  unallocated: 1,
  otherOrganizations: 0,
  shortages: 1,
  shortageThreshold: 0,
  clientOptions: [{ id: HOSPITAL, name: 'Hospital da Ria' }, { id: CAMPUS, name: 'Universidade de Aveiro' }],
  typeOptions: ['ELECTRIC_BIKE', 'CARGO_BIKE'],
};

test('the Overview shows the fleet by lifecycle state, active flag and type, and the counts add up', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(main(page).getByRole('table', { name: 'Vehicles by client' })).toBeVisible();

  const states = await numbers(page, 'Vehicles by lifecycle state');
  expect(Object.keys(states)).toEqual(['Total', 'Available', 'Reserved', 'In use', 'Maintenance', 'Retired']);
  const total = Number(states.Total);
  const sum = ['Available', 'Reserved', 'In use', 'Maintenance', 'Retired'].reduce((n, k) => n + Number(states[k]), 0);
  expect(sum).toBe(total);
  const active = await numbers(page, 'Vehicles by active flag');
  expect(Number(active.Active) + Number(active.Inactive)).toBe(total);
  const types = await numbers(page, 'Vehicles by type');
  expect(Object.values(types).reduce((n, v) => n + Number(v), 0)).toBe(total);
  // The demonstration panel is gone.
  await expect(main(page).getByText('synthetic demonstration')).toHaveCount(0);
});

test('a client filter counts only that client and says unallocated vehicles are excluded', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  const table = main(page).getByRole('table', { name: 'Vehicles by client' });
  await expect(table.getByRole('rowheader', { name: 'Unallocated' })).toBeVisible();

  const filtered = page.waitForResponse((r) => r.url().includes('/api/v1/dashboard/fleet?clientId='));
  await main(page).getByRole('combobox', { name: /^Client/ }).selectOption({ label: 'Hospital da Ria' });
  expect((await filtered).status()).toBe(200);

  await expect(table.getByRole('rowheader')).toHaveText(['Hospital da Ria']);
  await expect(main(page).getByTestId('unallocated-note')).toHaveText('Unallocated vehicles: Excluded by the client filter.');
  const states = await numbers(page, 'Vehicles by lifecycle state');
  const hospitalTotal = await table.getByRole('row', { name: /Hospital da Ria/ }).getByRole('cell').first().textContent();
  expect(states.Total).toBe(hospitalTotal?.trim());
});

// WW-248 AC1 (Nuno's manual pass, 2026-12-18): with a type filter "By type" lists only that type; it used to list the other
// type with 0, which read like a real count of the filtered view.
test('a type filter is sent to the server and "By type" lists only that type', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(main(page).getByRole('combobox', { name: /^Vehicle type/ }).locator('option', { hasText: 'Cargo bike' })).toHaveCount(1);

  const filtered = page.waitForResponse((r) => r.url().includes('/api/v1/dashboard/fleet?type=CARGO_BIKE'));
  await main(page).getByRole('combobox', { name: /^Vehicle type/ }).selectOption({ label: 'Cargo bike' });
  expect((await filtered).status()).toBe(200);

  const byType = main(page).locator('dl[aria-label="Vehicles by type"] > div');
  await expect(byType.filter({ hasText: 'Cargo bike' })).toHaveCount(1);
  await expect(byType.filter({ hasText: 'Electric bike' })).toHaveCount(0);
  await expect(byType).toHaveCount(1);
});

test('a client without an available vehicle is highlighted as a shortage, with text and not colour alone', async ({ page }) => {
  await page.route('**/api/v1/dashboard/fleet*', (r) => r.fulfill({ json: stubbedFleet }));
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  const table = main(page).getByRole('table', { name: 'Vehicles by client' });

  const short = table.getByRole('row', { name: /Universidade de Aveiro/ });
  await expect(short.getByText('Shortage')).toBeVisible();
  await expect(short).toHaveClass(/shortage/);
  const served = table.getByRole('row', { name: /Hospital da Ria/ });
  await expect(served.getByText('No shortage')).toBeVisible();
  await expect(served).not.toHaveClass(/shortage/);
  await expect(main(page).getByText('1 client has no available vehicle.')).toBeVisible();
});

test('the ticket panel shows open, unassigned and near-deadline counts and links to the ticket list', async ({ page }) => {
  await page.route('**/api/v1/dashboard/tickets', (r) =>
    r.fulfill({ json: { generatedAt: '2026-12-07T10:00:00Z', open: 7, unassigned: 3, nearDeadline: 2 } }));
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');

  expect(await numbers(page, 'Ticket counts')).toEqual({ Open: '7', Unassigned: '3', 'Near deadline': '2' });
  await main(page).getByRole('link', { name: 'View the ticket list' }).click();
  await expect(page).toHaveURL(/\/app\/fleet\/tickets$/);
  await expect(main(page).getByRole('form', { name: 'Open a ticket' })).toBeVisible();
});

test('the real ticket counts are numbers that agree with each other', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  const tickets = await numbers(page, 'Ticket counts');
  for (const value of Object.values(tickets)) expect(value).toMatch(/^\d+$/);
  expect(Number(tickets.Unassigned)).toBeLessThanOrEqual(Number(tickets.Open));
  expect(Number(tickets['Near deadline'])).toBeLessThanOrEqual(Number(tickets.Open));
});

test('when the fleet counts cannot be read they say Unavailable, never 0, and the ticket panel still loads', async ({ page }) => {
  await page.route('**/api/v1/dashboard/fleet*', (r) => r.fulfill({ status: 500, json: { code: 'INTERNAL' } }));
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');

  await expect(main(page).getByRole('alert').filter({ hasText: 'fleet counts are unavailable' })).toBeVisible();
  const states = await numbers(page, 'Vehicles by lifecycle state');
  expect(states.Total).toBe('Unavailable');
  expect(await numbers(page, 'Vehicles by active flag')).toEqual({ Active: 'Unavailable', Inactive: 'Unavailable' });
  await expect(main(page).locator('dl[aria-label^="Vehicles"] dd', { hasText: /^0$/ })).toHaveCount(0);
  for (const value of Object.values(await numbers(page, 'Ticket counts'))) expect(value).toMatch(/^\d+$/);
});

test('when the ticket counts cannot be read they say Unavailable, never 0, and the fleet counts still load', async ({ page }) => {
  await page.route('**/api/v1/dashboard/tickets', (r) => r.fulfill({ status: 503, json: { code: 'UNAVAILABLE' } }));
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');

  await expect(main(page).getByRole('alert').filter({ hasText: 'ticket counts are unavailable' })).toBeVisible();
  expect(await numbers(page, 'Ticket counts')).toEqual({ Open: 'Unavailable', Unassigned: 'Unavailable', 'Near deadline': 'Unavailable' });
  expect((await numbers(page, 'Vehicles by lifecycle state')).Total).toMatch(/^\d+$/);
});

test('a slow answer shows a loading status', async ({ page }) => {
  let release: () => void = () => {};
  const held = new Promise<void>((resolve) => (release = resolve));
  await page.route('**/api/v1/dashboard/fleet*', async (r) => {
    await held;
    await r.fulfill({ json: stubbedFleet });
  });
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(main(page).getByRole('status').filter({ hasText: 'Loading the fleet counts' })).toBeVisible();
  release();
  await expect(main(page).getByRole('table', { name: 'Vehicles by client' })).toBeVisible();
  await expect(main(page).getByRole('status').filter({ hasText: 'Loading the fleet counts' })).toHaveCount(0);
});

test('the dashboard has no critical or serious accessibility violations', async ({ page }) => {
  await page.route('**/api/v1/dashboard/fleet*', (r) => r.fulfill({ json: stubbedFleet }));
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(main(page).getByRole('table', { name: 'Vehicles by client' })).toBeVisible();
  await expect(main(page).locator('dl[aria-label="Ticket counts"]')).toBeVisible();
  const result = await new AxeBuilder({ page }).include('main').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
});

test('on a phone the dashboard fits the screen width', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 740 });
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(main(page).getByRole('table', { name: 'Vehicles by client' })).toBeVisible();
  await expect(main(page).locator('dl[aria-label="Ticket counts"]')).toBeVisible();
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  await expect(main(page).getByRole('combobox', { name: /^Client/ })).toBeInViewport({ ratio: 0.5 });
});

test('other roles cannot reach the dashboard', async ({ browser }) => {
  for (const role of ['EMPLOYEE', 'TECHNICIAN', 'CLIENT_MANAGER'] as const) {
    const context = await browser.newContext();
    const page = await context.newPage();
    await signInAs(page, role);
    await page.goto('/app/fleet');
    await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();
    await expect(page.getByRole('table', { name: 'Vehicles by client' })).toHaveCount(0);
    expect((await page.request.get('/api/v1/dashboard/fleet')).status()).toBe(403);
    expect((await page.request.get('/api/v1/dashboard/tickets')).status()).toBe(403);
    await context.close();
  }
});
