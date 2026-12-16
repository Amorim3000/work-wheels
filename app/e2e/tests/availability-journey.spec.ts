import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { asBearer, bearerFor, signInAs } from './support/app';
import { env, PERSONAS } from './support/env';

// No route is intercepted here: the browser session, the search, the booking and the database are the real ones.
const HOME = 'Hospital - Main Entrance';
const OTHER = 'Hospital - Outpatient Wing';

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

async function search(page: Page, values: { hub?: string; type?: string; start: string; minutes: number }) {
  const panel = searchPanel(page);
  await panel.getByLabel('Hub').selectOption({ label: values.hub ?? HOME });
  await panel.getByLabel('Vehicle type').selectOption(values.type ?? 'ELECTRIC_BIKE');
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

/** Books every bike of one type at the hub for the interval, through the public API. */
async function bookAll(request: APIRequestContext, type: string, start: string, minutes: number): Promise<number> {
  const bearer = asBearer(bearerFor(PERSONAS.EMPLOYEE.username, env.password));
  const hubs = await (await request.get('/api/v1/hubs', bearer)).json();
  const hubId = hubs.find((hub: { name: string }) => hub.name === HOME).id;
  for (let booked = 0; booked < 40; booked++) {
    const response = await request.post('/api/v1/bookings', {
      ...bearer,
      data: { hubId, type, start, durationMinutes: minutes },
    });
    if (response.status() === 409) return booked;
    expect(response.status(), await response.text()).toBe(201);
  }
  throw new Error('the hub never ran out of vehicles');
}

test('SLO8: from opening the app to a confirmed booking in at most three screens', async ({ page }) => {
  const screens = new Set<string>();
  page.on('framenavigated', (frame) => {
    const path = new URL(frame.url()).pathname;
    if (frame === page.mainFrame() && path.startsWith('/') && !/^\/(api|oauth2|login\/oauth2|application|if)\//.test(path)) {
      screens.add(path);
    }
  });
  const start = ownStart(2);
  await signInAs(page, 'EMPLOYEE');
  await expect(searchPanel(page)).toBeVisible();

  await search(page, { start, minutes: 45 });
  await expect(searchPanel(page).getByRole('heading', { name: /^\d+ vehicles available$/ })).toBeVisible();
  const offered = await listed(page);
  expect(offered.length).toBeGreaterThan(1);
  await accessible(page);

  const assigned = await confirmBooking(page);
  expect(assigned, 'the first vehicle of the list is the one assigned').toBe(offered[0]);
  const row = bookingPanel(page).getByRole('row').filter({ hasText: start });
  await expect(row).toContainText(assigned);
  await expect(row).toContainText('CONFIRMED');
  test.info().annotations.push({ type: 'SLO8 screens', description: [...screens].join(' -> ') });
  expect(screens.size, [...screens].join(', ')).toBeLessThanOrEqual(3);

  await searchPanel(page).getByRole('button', { name: 'Search', exact: true }).click();
  await expect.poll(() => listed(page)).toEqual(offered.slice(1));
});

test('when the hub has nothing free, its alternatives are real and can be booked', async ({ page, request }) => {
  const start = ownStart(9);
  const taken = await bookAll(request, 'CARGO_BIKE', start, 60);
  expect(taken).toBeGreaterThan(0);

  await signInAs(page, 'EMPLOYEE');
  await search(page, { type: 'CARGO_BIKE', start, minutes: 60 });
  const panel = searchPanel(page);
  await expect(panel.getByRole('heading', { name: 'No vehicles available' })).toBeVisible();
  await expect(panel.getByText('No vehicle can be booked for the full interval.')).toBeVisible();
  await expect(panel.getByRole('button', { name: 'Continue to booking' })).toBeHidden();
  const next = new Date(Date.parse(start) + 70 * 60_000).toISOString().replace('.000Z', 'Z');
  const nextStart = panel.getByRole('button', { name: `Try next free start: ${next}` });
  await expect(nextStart, 'one hour plus the ten minutes of turnaround').toBeVisible();
  const otherHub = panel.getByRole('button', { name: new RegExp(`^Try ${OTHER} \\(\\d+ m\\)$`) });
  await expect(otherHub).toBeVisible();
  await accessible(page);

  await otherHub.click();
  await expect(panel.getByRole('heading', { name: /^\d+ vehicles available$/ })).toBeVisible();
  await expect(panel.getByLabel('Hub').locator('option:checked')).toHaveText(OTHER);

  await search(page, { type: 'CARGO_BIKE', start, minutes: 60 });
  await nextStart.click();
  await expect(panel.getByRole('heading', { name: `${taken} vehicles available` })).toBeVisible();
  await confirmBooking(page);
  await expect(bookingPanel(page).getByRole('row').filter({ hasText: next })).toContainText('CONFIRMED');
});

test('a refused search explains the field and stays accessible', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  const panel = searchPanel(page);
  await search(page, { start: '2030-01-01T10:00:00', minutes: 5000 });
  await expect(panel.getByRole('alert').filter({ hasText: 'Check the highlighted fields.' })).toBeVisible();
  await expect(panel.locator('label', { hasText: 'Start' }).getByRole('alert')).toBeVisible();
  await expect(panel.locator('label', { hasText: 'Duration' }).getByRole('alert')).toBeVisible();
  await expect(panel.getByRole('heading', { name: /vehicles available/i })).toBeHidden();
  await accessible(page);
});
