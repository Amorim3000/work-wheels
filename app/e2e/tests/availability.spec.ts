import { expect, test } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';

test('employee searches, sees battery status and hands selection to booking within one page', async ({ page }) => {
  const hubId = '11111111-1111-1111-1111-111111111111';
  await page.route('**/api/v1/hubs', (route) => route.fulfill({ json: [{ id: hubId, name: 'Campus Hub' }] }));
  await page.route('**/api/v1/bookings', (route) => route.fulfill({ json: { items: [], total: 0 } }));
  await page.route('**/api/v1/availability?**', (route) => route.fulfill({ json: {
    hubId, type: 'ELECTRIC_BIKE', start: '2026-12-16T14:00:00Z', end: '2026-12-16T14:30:00Z',
    evaluatedAt: '2026-12-15T12:00:00Z',
    vehicles: [{ identifier: 'WW-E2E-01', type: 'ELECTRIC_BIKE', batteryPercent: null, batteryUnknown: true, batteryObservedAt: null }],
    reason: null, alternatives: null,
  } }));
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee');
  const search = page.getByRole('region', { name: 'Search available vehicles' });
  await expect(search).toBeVisible();
  await search.getByLabel('Start').fill('2026-12-16T14:00:00Z');
  await search.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(search.getByText('WW-E2E-01 — Battery unknown')).toBeVisible();
  await search.getByRole('button', { name: 'Continue to booking' }).click();
  await expect(page.getByRole('region', { name: 'Bookings' }).getByLabel('Start (now or ISO-8601)'))
    .toHaveValue('2026-12-16T14:00:00Z');
  const axe = await new AxeBuilder({ page }).include('[aria-label="Search available vehicles"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
  expect(axe.violations).toEqual([]);
});
