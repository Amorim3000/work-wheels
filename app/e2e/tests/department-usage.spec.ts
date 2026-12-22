import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';
// REQ_WW-24 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-24 (specs/WW-24-department-usage/contracts/department-usage-api.md). Completed trips (WW-88) feed the
// historical section; nothing feeds the current one yet, so the real backend answers "unavailable" for it. The other states are shown by replacing the JSON in the browser, which checks the
// presentation only, not any figure.
const panel = (page: Page) => page.getByRole('region', { name: 'Department usage' });

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-label="Department usage"]')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(result.violations).toEqual([]);
}

test('the client manager sees the section without a source as unavailable, never as zero', async ({ page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  const answer = page.waitForResponse((r) => r.url().includes('/api/v1/department-usage'));
  await page.goto('/app/client');

  expect((await answer).status()).toBe(200);
  await expect(panel(page).getByText('Unavailable — try again later.')).toHaveCount(1);
  // Only the historical section has a table: the unavailable one shows no figure at all.
  await expect(panel(page).getByRole('table')).toHaveCount(1);
  await expect(panel(page).getByRole('columnheader', { name: 'Completed trips' })).toBeVisible();
  await accessible(page);
});

test('every state is said in words, the period is chosen by keyboard and a narrow screen does not overflow', async ({ page }) => {
  const asked: string[] = [];
  const row = (name: string, usage: number, quota: number, percentage: number | null, state: string) =>
    ({ departmentId: name, name, usage, effectiveQuota: quota, configuredQuota: quota, percentage, state });
  await page.route('**/api/v1/department-usage*', (route) => {
    asked.push(new URL(route.request().url()).search);
    return route.fulfill({
      json: {
        asOf: '2026-12-07T10:00:00Z',
        current: {
          available: true,
          departments: [
            row('General', 0, 0, null, 'NO_CAPACITY'),
            row('Logistics', 4, 3, 133.3, 'OVER'),
            row('Pharmacy', 1, 5, 20, 'BELOW'),
            row('Radiology', 3, 3, 100, 'FULL'),
          ],
        },
        historical: {
          available: true,
          departments: [{ departmentId: 'r', name: 'Radiology', vehicleSeconds: 16200, completedTrips: 3 }],
        },
      },
    });
  });
  await page.setViewportSize({ width: 360, height: 800 });
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client');

  for (const state of ['No capacity', 'Over quota', 'Below quota', 'Full quota']) {
    await expect(panel(page).getByRole('cell', { name: new RegExp(state) })).toBeVisible();
  }
  await expect(panel(page).getByRole('cell', { name: '4.5' })).toBeVisible();
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  await accessible(page);

  // Signing in already shows this page once, so the requests made before the key press are not counted.
  const before = asked.length;
  const period = panel(page).getByRole('combobox', { name: /^Period/ });
  await period.focus();
  await page.keyboard.press('ArrowUp'); // Last month -> This month
  await expect(period).toHaveValue('THIS_MONTH');
  await expect.poll(() => asked.length).toBe(before + 1);
  expect(asked[before]).not.toBe(asked[before - 1]);
});
