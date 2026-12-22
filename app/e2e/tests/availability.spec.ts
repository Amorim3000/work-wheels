import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';
import { bookingForm, dayTime, fillBooking, localParts } from './support/booking';
// REQ_WW-29 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-29 availability. WW-302: the search is a secondary "Check availability" action of the one booking form; it uses the
// form's own values, so there is nothing to hand over: "Confirm booking" books exactly what was checked.
const hubId = '11111111-1111-1111-1111-111111111111';
const results = (page: Page) => page.getByRole('region', { name: 'Availability' });

async function stubBase(page: Page) {
  await page.route('**/api/v1/hubs', (route) => route.fulfill({ json: [{ id: hubId, name: 'Campus Hub' }] }));
  await page.route('**/api/v1/bookings', (route) => route.fulfill({ json: { items: [], total: 0 } }));
}

test('employee checks availability, sees type and battery status, and books the same values from one form', async ({ page }) => {
  const asked: URLSearchParams[] = [];
  await stubBase(page);
  await page.route('**/api/v1/availability?**', (route) => {
    const query = new URL(route.request().url()).searchParams;
    asked.push(query);
    const start = query.get('start') ?? 'now';
    return route.fulfill({
      json: {
        hubId: query.get('hubId') ?? hubId,
        type: query.get('type') ?? 'ELECTRIC_BIKE',
        start,
        end: start,
        evaluatedAt: '2026-12-15T12:00:00Z',
        vehicles: [
          { identifier: 'WW-E2E-01', type: 'ELECTRIC_BIKE', batteryPercent: null, batteryUnknown: true, batteryObservedAt: null },
        ],
        reason: null,
        alternatives: null,
      },
    });
  });
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/book');
  const first = '2027-02-16T14:00:00Z';
  await fillBooking(page, { start: first });
  await bookingForm(page).getByRole('button', { name: 'Check availability' }).click();
  const vehicle = results(page).getByRole('listitem').filter({ hasText: 'WW-E2E-01' });
  await expect(vehicle).toContainText('Electric bike');
  await expect(vehicle).toContainText('Battery unknown');
  expect(asked[0].get('start')).toBe(new Date(first).toISOString());

  await fillBooking(page, { start: '2027-02-16T15:00:00Z' });
  await expect(results(page).getByRole('status')).toHaveText('Search inputs changed. Search again to refresh these results.');
  await bookingForm(page).getByRole('button', { name: 'Check availability' }).click();
  await expect(results(page).getByRole('status')).toHaveCount(0);
  await expect(bookingForm(page).getByRole('textbox', { name: /^Time/ })).toHaveValue(localParts('2027-02-16T15:00:00Z').time);
  const axe = await new AxeBuilder({ page })
    .include('[aria-label="Book a vehicle"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(axe.violations).toEqual([]);
});

test('employee sees validation errors beside the invalid field', async ({ page }) => {
  await stubBase(page);
  await page.route('**/api/v1/availability?**', (route) =>
    route.fulfill({
      status: 422,
      json: { code: 'VALIDATION_FAILED', fields: [{ field: 'start', message: 'Start must include a UTC offset.' }] },
    }),
  );
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/book');
  await fillBooking(page, { start: '2027-02-16T14:00:00Z' });
  await bookingForm(page).getByRole('button', { name: 'Check availability' }).click();
  const time = bookingForm(page).getByRole('textbox', { name: /^Time/ });
  await expect(
    // `has` is resolved inside each field, so its locator starts at the page, not at the form.
    bookingForm(page).locator('.field', { has: page.getByRole('textbox', { name: /^Time/ }) }).getByRole('alert').filter({ hasText: 'Start must include a UTC offset.' }),
  ).toBeVisible();
  await expect(time).toHaveAttribute('aria-invalid', 'true');
  await expect(time).toHaveAccessibleDescription(/Start must include a UTC offset\./);
  await expect(results(page).getByRole('alert').filter({ hasText: 'Check the highlighted fields.' })).toBeVisible();
});

test('employee can retry an empty search at the suggested next free start', async ({ page }) => {
  const nextStart = '2027-02-16T15:10:00Z';
  await stubBase(page);
  await page.route('**/api/v1/availability?**', (route) => {
    const query = new URL(route.request().url()).searchParams;
    const start = query.get('start') ?? 'now';
    const suggested = start === nextStart;
    return route.fulfill({
      json: {
        hubId,
        type: 'ELECTRIC_BIKE',
        start,
        end: start,
        evaluatedAt: '2026-12-15T12:00:00Z',
        vehicles: suggested ? [{ identifier: 'WW-E2E-02', type: 'ELECTRIC_BIKE', batteryPercent: 70, batteryUnknown: false }] : [],
        reason: suggested ? null : 'NO_VEHICLE_AVAILABLE',
        alternatives: suggested
          ? null
          : { nextFreeStart: { start: nextStart, end: '2027-02-16T15:40:00Z', vehicleCount: 1 }, otherHubs: [] },
      },
    });
  });
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/book');
  await fillBooking(page, { start: '2027-02-16T14:00:00Z' });
  await bookingForm(page).getByRole('button', { name: 'Check availability' }).click();
  await expect(results(page).getByText('No vehicles available')).toBeVisible();
  await results(page).getByRole('button', { name: `Try next free start: ${dayTime(nextStart)}` }).click();
  // The suggestion becomes the form's start: the exact instant, shown as its local date and time.
  await expect(bookingForm(page).getByRole('textbox', { name: /^Date/ })).toHaveValue(localParts(nextStart).date);
  await expect(bookingForm(page).getByRole('textbox', { name: /^Time/ })).toHaveValue(localParts(nextStart).time);
  const vehicle = results(page).getByRole('listitem').filter({ hasText: 'WW-E2E-02' });
  await expect(vehicle).toContainText('70% battery');
});
