import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { asBearer, personaSession } from './support/app';
// REQ_WW-35 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-35 UI contract (specs/WW-35-resolve-tickets/spec.md): the technician starts and resolves their ticket from the detail panel
// of "My tickets" (/app/technician) and sees its history. Phone first: every test runs at a phone-sized viewport.
test.use({ viewport: { width: 390, height: 844 } });

const unique = () => `E2E-RES-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();
const panel = (page: Page) => page.getByRole('main');

async function registerVehicle(request: APIRequestContext, token: string, identifier: string) {
  const response = await request.post('/api/v1/vehicles', { ...asBearer(token),
    data: { identifier, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E' } } });
  expect(response.status(), await response.text()).toBe(201);
  return (await response.json()).id as string;
}

async function subjectOf(request: APIRequestContext, token: string) {
  const me = await request.get('/api/v1/me', asBearer(token));
  expect(me.status()).toBe(200);
  return (await me.json()).subject as string;
}

/** A blocking ticket assigned to the technician; returns its id. */
async function blockingTicket(request: APIRequestContext, managerToken: string, vehicleId: string, category: string, technician: string, priority = 'P2') {
  const opened = await request.post('/api/v1/tickets', { ...asBearer(managerToken),
    data: { vehicleId, kind: 'REPAIR', priority, blocking: true, faultCategory: category, description: `E2E ${category} fault` } });
  expect(opened.status(), await opened.text()).toBe(201);
  const ticket = await opened.json();
  const assigned = await request.put(`/api/v1/tickets/${ticket.id}/assignee`, { ...asBearer(managerToken), data: { technician, version: ticket.version } });
  expect(assigned.status(), await assigned.text()).toBe(200);
  return ticket.id as string;
}

async function vehicleState(request: APIRequestContext, managerToken: string, vehicleId: string) {
  const response = await request.get(`/api/v1/vehicles/${vehicleId}`, asBearer(managerToken));
  expect(response.status()).toBe(200);
  return (await response.json()).state as string;
}

async function openDetail(page: Page, identifier: string) {
  await page.goto('/app/technician');
  await panel(page).getByRole('button', { name: new RegExp(`Details for ${identifier}`) }).click();
  const detail = panel(page).getByRole('region', { name: 'Ticket detail' });
  await expect(detail.getByText(identifier).first()).toBeVisible();
  return detail;
}

test('a technician starts work and resolves the only blocker: the vehicle is available again and the history shows each change', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  const id = await blockingTicket(request, manager.token, vehicleId, 'BRAKES', me);
  expect(await vehicleState(request, manager.token, vehicleId)).toBe('MAINTENANCE');

  const detail = await openDetail(tech.page, identifier);
  await detail.getByRole('button', { name: `Start work: ${identifier}` }).click();
  // Review L2: the outcome takes the focus, and the reload keeps the panel (and the next action) mounted.
  await expect(detail.getByRole('status').filter({ hasText: 'Work started.' })).toBeFocused();
  await expect(detail.getByText('In progress')).toBeVisible();
  await expect(detail.getByRole('button', { name: `Resolve: ${identifier}` })).toBeVisible();
  const history = detail.getByRole('region', { name: 'Ticket history' });
  await expect(history.getByRole('listitem')).toHaveCount(3);
  await expect(history.getByRole('listitem').last()).toContainText('Work started by');

  await detail.getByRole('button', { name: `Resolve: ${identifier}` }).click();
  const notice = panel(tech.page).getByRole('status').filter({ hasText: 'Ticket resolved.' });
  // A newly registered vehicle is inactive (ADR 0013): it is released but stays inactive, and the screen says so.
  await expect(notice).toHaveText('Ticket resolved. The vehicle is available again but inactive, so it is not offered.');
  await expect(notice).toBeFocused();
  // A resolved ticket leaves the technician's list.
  await expect(panel(tech.page).getByRole('button', { name: new RegExp(`Details for ${identifier}`) })).toHaveCount(0);
  expect(await vehicleState(request, manager.token, vehicleId)).toBe('AVAILABLE');

  // The operator reads the same history: every change with time and user.
  const ticketHistory = await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token));
  expect(ticketHistory.status()).toBe(200);
  const rows = (await ticketHistory.json()) as { type: string; actor: string; occurredAt: string }[];
  expect(rows.map((r) => r.type)).toEqual(['OPENED', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED']);
  expect(rows.slice(2).map((r) => r.actor)).toEqual([me, me]);
  for (const r of rows) expect(Number.isNaN(Date.parse(r.occurredAt))).toBe(false);
  await manager.context.close();
  await tech.context.close();
});

test('with two blockers, resolving one keeps the vehicle in maintenance and the screen says why', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  const brakes = await blockingTicket(request, manager.token, vehicleId, 'BRAKES', me, 'P1');
  await blockingTicket(request, manager.token, vehicleId, 'MOTOR', me, 'P2');
  const started = await request.put(`/api/v1/technician/tickets/${brakes}/status`, { ...asBearer(tech.token), data: { status: 'IN_PROGRESS', version: 1 } });
  expect(started.status(), await started.text()).toBe(200);

  await tech.page.goto('/app/technician');
  // The brakes ticket (P1) is the one in progress.
  await panel(tech.page).getByRole('button', { name: `Details for ${identifier}, P1` }).click();
  const detail = panel(tech.page).getByRole('region', { name: 'Ticket detail' });
  await detail.getByRole('button', { name: `Resolve: ${identifier}` }).click();

  await expect(panel(tech.page).getByRole('status').filter({ hasText: 'Ticket resolved.' })).toContainText('another blocking ticket is still open');
  expect(await vehicleState(request, manager.token, vehicleId)).toBe('MAINTENANCE');
  await manager.context.close();
  await tech.context.close();
});

test('a stale screen is refused with a clear message and reloaded, and the history is not changed', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  const id = await blockingTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'BRAKES', me);

  const detail = await openDetail(tech.page, identifier);
  await expect(detail.getByRole('button', { name: `Start work: ${identifier}` })).toBeVisible();
  // Meanwhile the work was started and resolved elsewhere (another device of the same technician).
  const start = await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(tech.token), data: { status: 'IN_PROGRESS', version: 1 } });
  const resolve = await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(tech.token), data: { status: 'RESOLVED', version: (await start.json()).ticket.version } });
  expect(resolve.status()).toBe(200);
  const before = await (await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token))).json();

  await detail.getByRole('button', { name: `Start work: ${identifier}` }).click();
  // The screen's version is stale, so the server answers TICKET_VERSION_CONFLICT before judging the transition; the
  // ticket is reloaded in place and now shows that it is resolved, with no action left.
  await expect(detail.getByRole('alert')).toContainText('Someone else changed this ticket');
  await expect(detail.getByRole('alert')).not.toContainText('list');
  await expect(detail.getByRole('alert')).toBeFocused();
  await expect(detail.getByText('Resolved').first()).toBeVisible();
  await expect(detail.getByRole('button', { name: new RegExp(`(Start work|Resolve): ${identifier}`) })).toHaveCount(0);
  const after = await (await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token))).json();
  expect(after).toEqual(before);
  await manager.context.close();
  await tech.context.close();
});

test('the status route is the assigned technician\'s only: another ticket is 404, other roles 403', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const opened = await request.post('/api/v1/tickets', { ...asBearer(manager.token),
    data: { vehicleId: await registerVehicle(request, manager.token, unique()), kind: 'REPAIR', priority: 'P2', blocking: true, faultCategory: 'MOTOR', description: 'E2E unassigned' } });
  const id = (await opened.json()).id as string;

  const refused = await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(tech.token), data: { status: 'IN_PROGRESS', version: 0 } });
  expect(refused.status()).toBe(404);
  expect((await refused.json()).code).toBe('TICKET_NOT_FOUND');
  expect((await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(manager.token), data: { status: 'IN_PROGRESS', version: 0 } })).status()).toBe(403);
  const history = await (await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token))).json();
  expect(history.map((e: { type: string }) => e.type)).toEqual(['OPENED']);
  await manager.context.close();
  await tech.context.close();
});

test('the detail with its actions and history has no critical or serious accessibility violations on a phone', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  await blockingTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'BRAKES', me);

  const detail = await openDetail(tech.page, identifier);
  await expect(detail.getByRole('region', { name: 'Ticket history' }).getByRole('listitem')).toHaveCount(2);
  const result = await new AxeBuilder({ page: tech.page }).include('main').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
  const overflow = await tech.page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  await manager.context.close();
  await tech.context.close();
});

// Feedback of the manual pass (2026-12-08): the technician should not have to open the details only to start work.
test('start work from the ticket in the list: the ticket stays, shows In progress and the history records who started it', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  const id = await blockingTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'BRAKES', me);

  await tech.page.goto('/app/technician');
  // Never two Start work buttons for one ticket: the card's is hidden while the details (which have their own) are open.
  const startButtons = panel(tech.page).getByRole('button', { name: `Start work: ${identifier}` });
  await expect(startButtons).toHaveCount(1);
  await panel(tech.page).getByRole('button', { name: new RegExp(`Details for ${identifier}`) }).click();
  await expect(panel(tech.page).getByRole('region', { name: 'Ticket detail' }).getByRole('button', { name: `Start work: ${identifier}` })).toBeVisible();
  await expect(startButtons).toHaveCount(1);
  await panel(tech.page).getByRole('button', { name: 'Close' }).click();
  await expect(startButtons).toHaveCount(1);
  await startButtons.click();
  const notice = panel(tech.page).getByRole('status').filter({ hasText: `Work started on ${identifier}.` });
  await expect(notice).toBeFocused();
  // The card stays, now marked In progress, and no longer offers Start work.
  await expect(panel(tech.page).getByRole('button', { name: `Start work: ${identifier}` })).toHaveCount(0);
  const card = panel(tech.page).getByRole('listitem').filter({ hasText: identifier });
  await expect(card.getByText('In progress')).toBeVisible();
  const rows = (await (await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token))).json()) as { type: string; actor: string }[];
  expect(rows.map((r) => r.type)).toEqual(['OPENED', 'ASSIGNED', 'IN_PROGRESS']);
  expect(rows[2].actor).toBe(me);
  // Resolving is still done from the details.
  await card.getByRole('button', { name: new RegExp(`Details for ${identifier}`) }).click();
  await expect(panel(tech.page).getByRole('region', { name: 'Ticket detail' }).getByRole('button', { name: `Resolve: ${identifier}` })).toBeVisible();
  await manager.context.close();
  await tech.context.close();
});

test('start work from a stale list is refused above the list, the list reloads and nothing is overwritten', async ({ browser, request }) => {
  const manager = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const me = await subjectOf(request, tech.token);
  const identifier = unique();
  const id = await blockingTicket(request, manager.token, await registerVehicle(request, manager.token, identifier), 'BRAKES', me);

  await tech.page.goto('/app/technician');
  await expect(panel(tech.page).getByRole('button', { name: `Start work: ${identifier}` })).toBeVisible();
  // Meanwhile the work was started and resolved elsewhere, so the card on screen has an old version.
  const start = await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(tech.token), data: { status: 'IN_PROGRESS', version: 1 } });
  const resolve = await request.put(`/api/v1/technician/tickets/${id}/status`, { ...asBearer(tech.token), data: { status: 'RESOLVED', version: (await start.json()).ticket.version } });
  expect(resolve.status()).toBe(200);
  const before = await (await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token))).json();

  await panel(tech.page).getByRole('button', { name: `Start work: ${identifier}` }).click();
  const alert = panel(tech.page).getByRole('alert');
  await expect(alert).toContainText(`${identifier}: Someone else changed this ticket`);
  await expect(alert).toBeFocused();
  // The reload removed the resolved ticket from the list.
  await expect(panel(tech.page).getByRole('button', { name: new RegExp(`(Start work|Details for) ${identifier}`) })).toHaveCount(0);
  const after = await (await request.get(`/api/v1/tickets/${id}/history`, asBearer(manager.token))).json();
  expect(after).toEqual(before);
  await manager.context.close();
  await tech.context.close();
});
