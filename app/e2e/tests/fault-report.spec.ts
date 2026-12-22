import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { asBearer, personaSession, signInAs } from './support/app';
// REQ_WW-32 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-32 UI contract (specs/WW-32-fault-report/spec.md): the employee reports a fault from "My mobility" (/app/employee/report, "Report an issue" since WW-302).
// Allocation (WW-13) has no API on this branch, so the real backend is used for the refusal path (a vehicle that is not
// the employee's organization's), and the confirmation texts are checked against a stubbed answer of the same shape.
test.use({ viewport: { width: 390, height: 844 } });

const form = (page: Page) => page.getByRole('form', { name: 'Report a fault' });
const unique = () => `E2E-FLT-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();

test('AC6: a vehicle that is not of the employee\'s organization is refused without saying whose it is', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const identifier = unique();
  const created = await request.post('/api/v1/vehicles', { ...asBearer(manager.token),
    data: { identifier, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E' } } });
  expect(created.status(), await created.text()).toBe(201);

  const employee = await personaSession(browser, 'EMPLOYEE');
  await employee.page.goto('/app/employee/report');
  await form(employee.page).getByLabel('Vehicle identifier').fill(identifier);
  await form(employee.page).getByLabel('What is wrong').selectOption('BRAKES');
  await form(employee.page).getByRole('button', { name: 'Report fault' }).click();

  await expect(form(employee.page).getByRole('alert')).toHaveText(/No vehicle of your organization has that identifier/);
  // Nothing was opened for it.
  const tickets = await (await request.get('/api/v1/tickets', asBearer(manager.token))).json();
  expect(tickets.some((t: { vehicleIdentifier?: string }) => t.vehicleIdentifier === identifier)).toBe(false);
  await manager.context.close();
  await employee.context.close();
});

test('AC1 and AC2: the confirmation shows the ticket reference and the vehicle, and says when the vehicle is taken out of service', async ({ page }) => {
  await page.route('**/api/v1/fault-reports', (r) =>
    r.fulfill({ status: 201, json: { ticketId: '11111111-2222-4333-8444-555555555555', vehicleIdentifier: 'bike-007',
      faultCategory: 'BRAKES', blocking: true, status: 'OPEN', reportedAt: '2026-12-13T10:00:00Z', outcome: 'CREATED' } }));
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/report');

  await form(page).getByLabel('Vehicle identifier').fill('bike-007');
  await form(page).getByLabel('What is wrong').selectOption('BRAKES');
  await expect(form(page).getByRole('note')).toHaveText(/taken out of service/);
  await form(page).getByLabel('Note (optional)').fill('Front brake is loose');
  await form(page).getByRole('button', { name: 'Report fault' }).click();

  const status = form(page).getByRole('status');
  await expect(status).toContainText('11111111-2222-4333-8444-555555555555');
  await expect(status).toContainText('bike-007');
  await expect(status).toContainText('out of service');
});

test('AC5: reporting a fault that is already known says so and shows the same reference', async ({ page }) => {
  await page.route('**/api/v1/fault-reports', (r) =>
    r.fulfill({ status: 200, json: { ticketId: 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee', vehicleIdentifier: 'bike-008',
      faultCategory: 'MOTOR', blocking: true, status: 'ASSIGNED', reportedAt: '2026-12-13T09:00:00Z', outcome: 'EXISTING' } }));
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/report');
  await form(page).getByLabel('Vehicle identifier').fill('bike-008');
  await form(page).getByLabel('What is wrong').selectOption('MOTOR');
  await form(page).getByRole('button', { name: 'Report fault' }).click();

  await expect(form(page).getByRole('status')).toHaveText(/already reported.*aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee/);
});

test('the report form has no accessibility violations and fits a phone', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/report');
  await expect(form(page).getByLabel('What is wrong').locator('option')).not.toHaveCount(1);
  const results = await new AxeBuilder({ page }).include('form[aria-label="Report a fault"]').analyze();
  expect(results.violations).toEqual([]);
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  expect(overflow).toBeLessThanOrEqual(0);
});
