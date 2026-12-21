import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';
// REQ_WW-28 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-28 AC6 UI contract: the vehicle alerts panel on the fleet Overview. Exact wording is checked with a stubbed answer; the
// rules themselves are covered by AlertRulesTest, TelemetryAlertIT and the Cucumber feature telemetry-alerts.feature.
const panel = (page: Page) => page.getByRole('region', { name: /^Vehicle alerts/ });

const answer = (alerts: object[]) => ({ asOf: '2026-12-19T15:00:00Z', window: 'PT24H', alerts });
const OFFLINE = {
  id: null,
  vehicleId: '00000000-0000-4000-8000-000000000001',
  vehicleIdentifier: 'WW-EB-0007',
  kind: 'OFFLINE',
  at: '2026-12-19T14:00:00Z',
  detail: 'No reading for 1 h',
  dismissible: false,
};
const DROP = {
  id: '00000000-0000-4000-8000-0000000000d1',
  vehicleId: '00000000-0000-4000-8000-000000000002',
  vehicleIdentifier: 'WW-EB-0011',
  kind: 'BATTERY_DROP',
  at: '2026-12-19T14:30:00Z',
  detail: 'Battery fell from 80% to 60% in 30 s with no trip',
  dismissible: true,
};

test('offline vehicles and raised alerts are listed, and a dismissed alert leaves the list', async ({ page }) => {
  let dismissed = false;
  await page.route('**/api/v1/telemetry-alerts', (route) =>
    route.fulfill({ json: answer(dismissed ? [OFFLINE] : [OFFLINE, DROP]) }),
  );
  await page.route('**/api/v1/telemetry-alerts/*/dismiss', (route) => {
    dismissed = true;
    return route.fulfill({ status: 204 });
  });
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');

  const alerts = panel(page);
  await expect(alerts.getByText('2 alerts')).toBeVisible();
  await expect(alerts.getByRole('heading', { name: 'Offline: WW-EB-0007' })).toBeVisible();
  await expect(alerts.getByText('No reading for 1 h')).toBeVisible();
  await expect(alerts.getByRole('heading', { name: 'Battery drop: WW-EB-0011' })).toBeVisible();
  // Offline clears itself with a fresh reading, so it has no Dismiss button.
  await expect(alerts.getByRole('button', { name: /Dismiss/ })).toHaveCount(1);

  await alerts.getByRole('button', { name: 'Dismiss the battery drop alert of WW-EB-0011' }).click();
  await expect(alerts.getByText('1 alert')).toBeVisible();
  await expect(alerts.getByRole('heading', { name: 'Battery drop: WW-EB-0011' })).toHaveCount(0);

  const results = await new AxeBuilder({ page }).include('main').analyze();
  expect(results.violations).toEqual([]);
});

test('no alerts says so, and a failing read says the alerts are unavailable, never "no alerts"', async ({ page }) => {
  let fail = false;
  await page.route('**/api/v1/telemetry-alerts', (route) =>
    fail ? route.fulfill({ status: 503, json: { code: 'UNAVAILABLE' } }) : route.fulfill({ json: answer([]) }),
  );
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(panel(page).getByText('No vehicle needs attention.')).toBeVisible();
  await expect(panel(page).getByText('No alerts')).toBeVisible();

  fail = true;
  await panel(page).getByRole('button', { name: 'Refresh alerts' }).click();
  await expect(panel(page).getByRole('alert')).toHaveText('The vehicle alerts are unavailable right now.');
  await expect(panel(page).getByText('No vehicle needs attention.')).toHaveCount(0);
});

test('the real endpoint answers the fleet manager with a list', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(panel(page).getByRole('status')).toHaveText('');
  await expect(panel(page).getByRole('alert')).toHaveCount(0);
});
