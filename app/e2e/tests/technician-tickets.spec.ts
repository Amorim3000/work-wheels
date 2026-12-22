import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { asBearer, personaSession, signInAs } from './support/app';
// REQ_WW-34 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-34 UI contract (specs/WW-34-technician-tickets/spec.md). The technician's tickets are the "My tickets" panel of the
// technician area (/app/technician). Phone first: every test runs at a phone-sized viewport, the way a technician uses it on site.
test.use({ viewport: { width: 390, height: 844 } });

const unique = () => `E2E-MY-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();
const panel = (page: Page) => page.getByRole('main');

async function registerVehicle(request: APIRequestContext, token: string, identifier: string) {
  const response = await request.post('/api/v1/vehicles', { ...asBearer(token),
    data: { identifier, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E' } } });
  expect(response.status(), await response.text()).toBe(201);
  return (await response.json()).id as string;
}

/** The technician's own subject, as the API sees it; the operator assigns by it. */
async function subjectOf(request: APIRequestContext, token: string) {
  const me = await request.get('/api/v1/me', asBearer(token));
  expect(me.status()).toBe(200);
  return (await me.json()).subject as string;
}

async function assignedTicket(request: APIRequestContext, managerToken: string, vehicleId: string, priority: string, category: string, technician: string | null) {
  const opened = await request.post('/api/v1/tickets', { ...asBearer(managerToken),
    data: { vehicleId, kind: 'REPAIR', priority, blocking: true, faultCategory: category, description: `E2E ${category} fault` } });
  expect(opened.status(), await opened.text()).toBe(201);
  const ticket = await opened.json();
  if (technician) {
    const assigned = await request.put(`/api/v1/tickets/${ticket.id}/assignee`, { ...asBearer(managerToken), data: { technician, version: ticket.version } });
    expect(assigned.status(), await assigned.text()).toBe(200);
  }
  return ticket.id as string;
}

test('a technician sees their own tickets, most urgent first, and none that belong to someone else or nobody', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const [low, urgent, notMine] = [unique(), unique(), unique()];
  await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, low), 'P3', 'COSMETIC_BODY', me);
  await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, urgent), 'P1', 'BRAKES', me);
  await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, notMine), 'P1', 'MOTOR', null);

  await tech.page.goto('/app/technician');
  const list = panel(tech.page).getByRole('list', { name: 'Assigned tickets' });
  await expect(list).toBeVisible();
  await expect(list).toContainText(urgent);
  await expect(list).toContainText(low);
  await expect(list).not.toContainText(notMine);
  const order = await list.getByRole('listitem').allInnerTexts();
  expect(order.findIndex((t) => t.includes(urgent))).toBeLessThan(order.findIndex((t) => t.includes(low)));

  // Nothing overflows sideways on a phone.
  const overflow = await tech.page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  await manager.context.close();
  await tech.context.close();
});

test('the ticket detail shows vehicle, location, fault, battery, priority and the SLA deadline', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'P1', 'BRAKES', me);

  await tech.page.goto('/app/technician');
  await panel(tech.page).getByRole('button', { name: new RegExp(`Details for ${identifier}`) }).click();
  const detail = panel(tech.page).getByRole('region', { name: 'Ticket detail' });
  await expect(detail.getByText(identifier)).toBeVisible();
  // The detail opens inside the tapped card, so it is where the finger is on a phone, and it takes the focus.
  await expect(panel(tech.page).getByRole('listitem').filter({ hasText: identifier }).getByRole('region', { name: 'Ticket detail' })).toBeVisible();
  await expect(detail.getByRole('heading', { name: 'Ticket detail' })).toBeFocused();
  await expect(detail.getByText('Brakes').first()).toBeVisible();
  await expect(detail.getByText('P1', { exact: true })).toBeVisible();
  await expect(detail.locator('dl.facts time')).toHaveAttribute('datetime', /^\d{4}-\d{2}-\d{2}T/);
  // A vehicle that has not reported shows unknown location and battery, never a made-up value.
  await expect(detail.getByText('Unknown location')).toBeVisible();
  await expect(detail.getByText('Battery unknown')).toBeVisible();
  await manager.context.close();
  await tech.context.close();
});

test('the list can be grouped by hub', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'P2', 'MOTOR', me);

  await tech.page.goto('/app/technician');
  await panel(tech.page).getByLabel('Group by hub').check();
  const group = panel(tech.page).getByRole('region', { name: 'Hub unknown location' });
  await expect(group.getByRole('heading', { name: 'Unknown location' })).toBeVisible();
  await expect(group).toContainText(identifier);
  await manager.context.close();
  await tech.context.close();
});

test('a ticket that is not the technician\'s answers 404 through the API and the technician route is closed to other roles (the case of another technician\'s ticket is covered by TechnicianTicketApiIT and the Cucumber feature, the demo stack has one technician)', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const id = await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, unique()), 'P2', 'MOTOR', null);

  const refused = await request.get(`/api/v1/technician/tickets/${id}`, asBearer(tech.token));
  expect(refused.status()).toBe(404);
  expect((await refused.json()).code).toBe('TICKET_NOT_FOUND');
  for (const role of ['EMPLOYEE', 'CLIENT_MANAGER'] as const) {
    const other = await personaSession(browser, role);
    expect((await request.get('/api/v1/technician/tickets', asBearer(other.token))).status()).toBe(403);
    await other.context.close();
  }
  await manager.context.close();
  await tech.context.close();
});

test('the technician area has no critical or serious accessibility violations on a phone', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  await assignedTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'P1', 'BRAKES', me);

  await tech.page.goto('/app/technician');
  await panel(tech.page).getByRole('button', { name: new RegExp(`Details for ${identifier}`) }).click();
  await expect(panel(tech.page).getByRole('region', { name: 'Ticket detail' }).getByText(identifier)).toBeVisible();
  const result = await new AxeBuilder({ page: tech.page }).include('main').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
  await manager.context.close();
  await tech.context.close();
});
