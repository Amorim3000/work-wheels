import { expect, test } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';
// REQ_WW-29 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

test('employee searches, sees battery status and hands selection to booking within one page', async ({
  page,
}) => {
  const hubId = '11111111-1111-1111-1111-111111111111';
  await page.route('**/api/v1/hubs', (route) =>
    route.fulfill({ json: [{ id: hubId, name: 'Campus Hub' }] }),
  );
  await page.route('**/api/v1/bookings', (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
  await page.route('**/api/v1/availability?**', (route) => {
    const query = new URL(route.request().url()).searchParams;
    const start = query.get('start') ?? 'now';
    return route.fulfill({
      json: {
        hubId: query.get('hubId') ?? hubId,
        type: query.get('type') ?? 'ELECTRIC_BIKE',
        start,
        end: start,
        evaluatedAt: '2026-12-15T12:00:00Z',
        vehicles: [
          {
            identifier: 'WW-E2E-01',
            type: 'ELECTRIC_BIKE',
            batteryPercent: null,
            batteryUnknown: true,
            batteryObservedAt: null,
          },
        ],
        reason: null,
        alternatives: null,
      },
    });
  });
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee');
  const search = page.getByRole('region', {
    name: 'Search available vehicles',
  });
  await expect(search).toBeVisible();
  await search.getByLabel('Start').fill('2026-12-16T14:00:00Z');
  await search.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(search.getByText('WW-E2E-01 — Battery unknown')).toBeVisible();
  await search.getByLabel('Start').fill('2026-12-16T15:00:00Z');
  await expect(search.getByRole('status')).toHaveText(
    'Search inputs changed. Search again to refresh these results.',
  );
  await expect(
    search.getByRole('button', { name: 'Continue to booking' }),
  ).toBeHidden();
  await search.getByRole('button', { name: 'Search', exact: true }).click();
  await search.getByRole('button', { name: 'Continue to booking' }).click();
  await expect(
    page
      .getByRole('region', { name: 'Bookings' })
      .getByLabel('Start (now or ISO-8601)'),
  ).toHaveValue('2026-12-16T15:00:00Z');
  const axe = await new AxeBuilder({ page })
    .include('[aria-label="Search available vehicles"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(axe.violations).toEqual([]);
});

test('employee sees validation errors beside the invalid field', async ({
  page,
}) => {
  const hubId = '11111111-1111-1111-1111-111111111111';
  await page.route('**/api/v1/hubs', (route) =>
    route.fulfill({ json: [{ id: hubId, name: 'Campus Hub' }] }),
  );
  await page.route('**/api/v1/bookings', (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
  await page.route('**/api/v1/availability?**', (route) =>
    route.fulfill({
      status: 422,
      json: {
        code: 'VALIDATION_FAILED',
        fields: [
          { field: 'start', message: 'Start must include a UTC offset.' },
        ],
      },
    }),
  );
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee');
  const search = page.getByRole('region', {
    name: 'Search available vehicles',
  });
  await search.getByLabel('Start').fill('2026-12-16T14:00:00');
  await search.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(
    search
      .getByRole('alert')
      .filter({ hasText: 'Start must include a UTC offset.' }),
  ).toBeVisible();
  await expect(
    search
      .getByRole('alert')
      .filter({ hasText: 'Check the highlighted fields.' }),
  ).toBeVisible();
});

test('employee can retry an empty search at the suggested next free start', async ({
  page,
}) => {
  const hubId = '11111111-1111-1111-1111-111111111111';
  const nextStart = '2026-12-16T15:10:00Z';
  await page.route('**/api/v1/hubs', (route) =>
    route.fulfill({ json: [{ id: hubId, name: 'Campus Hub' }] }),
  );
  await page.route('**/api/v1/bookings', (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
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
        vehicles: suggested
          ? [
              {
                identifier: 'WW-E2E-02',
                type: 'ELECTRIC_BIKE',
                batteryPercent: 70,
                batteryUnknown: false,
              },
            ]
          : [],
        reason: suggested ? null : 'NO_VEHICLE_AVAILABLE',
        alternatives: suggested
          ? null
          : {
              nextFreeStart: {
                start: nextStart,
                end: '2026-12-16T15:40:00Z',
                vehicleCount: 1,
              },
              otherHubs: [],
            },
      },
    });
  });
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee');
  const search = page.getByRole('region', {
    name: 'Search available vehicles',
  });
  await search.getByLabel('Start').fill('2026-12-16T14:00:00Z');
  await search.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(search.getByText('No vehicles available')).toBeVisible();
  await search
    .getByRole('button', { name: `Try next free start: ${nextStart}` })
    .click();
  await expect(search.getByLabel('Start')).toHaveValue(nextStart);
  await expect(search.getByText('WW-E2E-02 — 70% battery')).toBeVisible();
});
