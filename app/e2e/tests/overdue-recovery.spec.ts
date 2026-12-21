import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs } from './support/app';
// REQ_WW-118 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-118 T035 (FR-006, FR-007): the fleet manager closes an overdue trip from its RECOVERY ticket. The list and the closure are
// stubbed at the network edge, so the screen contract is checked on its own; the closure itself is covered by OverdueRecoveryIT
// and the Cucumber scenarios on the real API.
const TRIP = '1b0a3985-4503-4110-a762-d54e05a3def1';
const panel = (page: Page) => page.getByRole('main');

async function withRecoveryTicket(page: Page) {
  const now = Date.now();
  await page.route('**/api/v1/tickets', (r) => (r.request().method() === 'GET'
    ? r.fulfill({ json: [{ id: '11111111-1111-1111-1111-111111111111', vehicleId: '22222222-2222-2222-2222-222222222222',
        vehicleIdentifier: 'E2E-OVERDUE', kind: 'RECOVERY', priority: 'P1', blocking: true, faultCategory: 'RECOVERY',
        description: `Overdue trip ${TRIP}: recover the vehicle from the user.`, status: 'OPEN', assignee: null, tripId: TRIP,
        createdAt: new Date(now - 600_000).toISOString(), deadline: new Date(now + 4 * 3600_000).toISOString(),
        timeLeftSeconds: 14_000, nearDeadline: false, version: 0 }] })
    : r.continue()));
}

test('a fleet manager closes an overdue trip from its recovery ticket, saying whether the fault caused it', async ({ page }) => {
  await withRecoveryTicket(page);
  let sent: unknown = null;
  await page.route(`**/api/v1/trips/${TRIP}/recovery`, async (r) => {
    sent = r.request().postDataJSON();
    await r.fulfill({ json: { id: TRIP, status: 'RECOVERED' } });
  });
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet/tickets');
  const row = panel(page).getByRole('row').filter({ hasText: 'E2E-OVERDUE' });
  await expect(row.getByText('The deposit is captured.')).toBeVisible();
  await row.getByLabel('The fault the user reported caused this recovery').check();
  await row.getByRole('button', { name: 'Close overdue trip of E2E-OVERDUE' }).click();
  await expect(row.getByRole('status')).toContainText('Trip closed');
  expect(sent).toEqual({ faultConfirmed: true });
});

test('a trip that is no longer overdue is explained, not shown as closed', async ({ page }) => {
  await withRecoveryTicket(page);
  await page.route(`**/api/v1/trips/${TRIP}/recovery`, (r) =>
    r.fulfill({ status: 409, contentType: 'application/problem+json', json: { status: 409, code: 'TRIP_NOT_OVERDUE' } }));
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet/tickets');
  const row = panel(page).getByRole('row').filter({ hasText: 'E2E-OVERDUE' });
  await row.getByRole('button', { name: 'Close overdue trip of E2E-OVERDUE' }).click();
  await expect(row.getByRole('alert')).toContainText('no longer overdue');
  await expect(row.getByText('Trip closed')).toHaveCount(0);
});

test('the recovery closure has no critical or serious accessibility violations', async ({ page }) => {
  await withRecoveryTicket(page);
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet/tickets');
  await expect(panel(page).getByRole('button', { name: 'Close overdue trip of E2E-OVERDUE' })).toBeVisible();
  const result = await new AxeBuilder({ page }).include('main').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
});
