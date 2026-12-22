import { expect, test } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signIn, signInAs } from './support/app';
import { env, FLEET_MANAGER_ADMIN } from './support/env';
// REQ_WW-86 REQ_WW-117 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-86 AC6 with WW-117: the administration area shows the platform health the backend computes.

test('the administrator sees the platform health in the administration area', async ({ page }) => {
  await signInAs(page, 'ADMIN');
  await page.goto('/app/admin/health');
  const panel = page.getByRole('region', { name: 'Technical metrics' });
  await expect(panel).toContainText('Platform health: Up');
  const scan = await new AxeBuilder({ page }).include('[aria-label="Technical metrics"]').analyze();
  expect(scan.violations).toEqual([]);
});

test('a fleet manager who is also administrator sees it there too', async ({ page }) => {
  await signIn(page, FLEET_MANAGER_ADMIN.username, env.password);
  await expect(page.getByTestId('who')).toHaveText(FLEET_MANAGER_ADMIN.name);
  await page.goto('/app/admin/health');
  await expect(page.getByRole('region', { name: 'Technical metrics' })).toContainText('Platform health: Up');
});

test('a client manager never receives the platform health, and the browser cannot ask the actuator', async ({ page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  const metrics = await page.request.get('/api/v1/reporting/technical-metrics');
  expect(metrics.status()).toBe(200);
  expect(await metrics.json()).not.toHaveProperty('platformHealth');
  // The frontend proxy does not expose the actuator: whatever answers is not a health document.
  const actuator = await page.request.get('/actuator/health');
  expect(await actuator.text()).not.toContain('"status"');
});
