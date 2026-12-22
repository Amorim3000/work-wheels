import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { asBearer, filterList, personaSession, signInAs } from './support/app';
import { PERSONAS, type RoleName } from './support/env';

// WW-241 (F-02 of EXP-I5-MAINT-02), WW-242 (O-01) and WW-243 (O-02): the areas on a 360 px phone. Found in the exploratory
// session and reproduced by Nuno Costa on 2026-12-18. Layout only; the screens' behaviour is covered by their own specs.
const PHONE = { width: 360, height: 740 };
const FLEET_SECTIONS = ['Overview', 'Vehicles', 'Maintenance', 'Organizations', 'Allocation', 'Hubs', 'People'];
const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];

const overflow = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);

// Tickets keep their vehicle (no cascade), so like tickets.spec.ts the data stays on the isolated E2E stack.
async function vehicleWithTicket(request: any, token: string) {
  const identifier = `E2E-PHONE-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();
  const vehicle = await request.post('/api/v1/vehicles', { ...asBearer(token),
    data: { identifier, type: 'ELECTRIC_BIKE', attributes: { model: 'E2E phone layout model' } } });
  expect(vehicle.status(), await vehicle.text()).toBe(201);
  const ticket = await request.post('/api/v1/tickets', { ...asBearer(token),
    data: { vehicleId: (await vehicle.json()).id, kind: 'REPAIR', priority: 'P2', blocking: false, faultCategory: 'COSMETIC_BODY', description: 'E2E phone layout' } });
  expect(ticket.status(), await ticket.text()).toBe(201);
  return identifier;
}


// WW-247: the allocation panel's actions share one row (when the width allows) and the note never sits under them.
async function allocationPanelIsTidy(page: Page, oneRow: boolean) {
  await page.goto('/app/fleet/allocation');
  const panel = page.getByRole('region', { name: 'Allocate vehicles' });
  const picker = panel.getByLabel('Client organization');
  await picker.selectOption({ index: 1 });
  const invite = panel.getByRole('button', { name: 'Invite a Client Manager' });
  await expect(invite).toBeVisible();
  const boxes = await Promise.all(
    ['Allocate', 'Register its hubs', 'Invite a Client Manager'].map(async (name) =>
      (await panel.getByRole('button', { name, exact: true }).boundingBox())!),
  );
  if (oneRow) expect(new Set(boxes.map((b) => Math.round(b.y))).size, 'the three actions share one row').toBe(1);
  const note = (await panel.getByText('Counted when the figures were read').boundingBox())!;
  const lowest = Math.max(...boxes.map((b) => b.y + b.height));
  expect(note.y, 'the note starts below the buttons, not under their borders').toBeGreaterThanOrEqual(lowest);
}

test.describe('on a 360 px phone', () => {
  test.use({ viewport: PHONE });

  test('WW-241 AC1, WW-242 AC1: every fleet section fits the screen and the menu is one dropdown with every section', async ({ browser, page, request }) => {
    const manager = await personaSession(browser, 'FLEET_MANAGER');
    await vehicleWithTicket(request, manager.token);
    await manager.context.close();
    await signInAs(page, 'FLEET_MANAGER');
    const menu = page.getByRole('navigation', { name: 'Fleet sections' });
    const picker = menu.getByRole('combobox', { name: 'Section' });

    // The desktop links are not shown (nor in the accessibility tree) on a phone; the dropdown is.
    await expect(menu.getByRole('link')).toHaveCount(0);
    await expect(picker).toBeVisible();
    expect((await picker.boundingBox())!.height, 'the dropdown is a touch target').toBeGreaterThanOrEqual(44);
    await expect(picker.locator('option')).toHaveText(FLEET_SECTIONS);

    for (const name of FLEET_SECTIONS) {
      await picker.selectOption({ label: name });
      await expect(page.getByRole('heading', { level: 1, name })).toBeVisible();
      await expect(picker.locator('option:checked')).toHaveText(name);
      await page.waitForLoadState('networkidle');
      expect(await overflow(page), `${name}: the page must not scroll sideways`).toBeLessThanOrEqual(0);
      const box = (await picker.boundingBox())!;
      expect(box.x + box.width).toBeLessThanOrEqual(PHONE.width);
    }
  });


  test('WW-248 AC2: the dashboard counts sit two per row, and WW-247 AC2: the allocation note clears its buttons', async ({ page }) => {
    await signInAs(page, 'FLEET_MANAGER');
    await page.goto('/app/fleet');
    const states = page.getByRole('main').getByLabel('Vehicles by lifecycle state');
    await expect(states.locator('dd').nth(1)).toBeVisible();
    const [first, second] = [(await states.locator('dt').nth(0).boundingBox())!, (await states.locator('dt').nth(1).boundingBox())!];
    expect(Math.round(second.y), 'the second count sits beside the first, not under it').toBe(Math.round(first.y));
    expect(await overflow(page)).toBeLessThanOrEqual(0);
    await allocationPanelIsTidy(page, false);
    expect(await overflow(page)).toBeLessThanOrEqual(0);
  });

  for (const role of ['CLIENT_MANAGER', 'EMPLOYEE', 'TECHNICIAN', 'ADMIN'] as RoleName[]) {
    test(`WW-241 AC2: the ${role.toLowerCase().replace('_', ' ')} area fits the screen`, async ({ page }) => {
      await signInAs(page, role);
      await page.goto(PERSONAS[role].area);
      await expect(page.getByRole('main')).toBeVisible();
      await page.waitForLoadState('networkidle');
      expect(await overflow(page)).toBeLessThanOrEqual(0);
    });
  }

  // WW-302: the areas are now several pages each; every page fits, not only the landing one.
  for (const [role, pages] of [
    ['EMPLOYEE', ['/app/employee/book', '/app/employee/trips', '/app/employee/history', '/app/employee/report']],
    ['CLIENT_MANAGER', ['/app/client/departments', '/app/client/members', '/app/client/rules', '/app/client/vehicles', '/app/client/metrics']],
    ['ADMIN', ['/app/admin/health']],
  ] as [RoleName, string[]][]) {
    test(`WW-302: every page of the ${role.toLowerCase().replace('_', ' ')} area fits the screen`, async ({ page }) => {
      await signInAs(page, role);
      for (const path of pages) {
        await page.goto(path);
        await expect(page.getByRole('main').getByRole('heading', { level: 1 })).toBeVisible();
        await page.waitForLoadState('networkidle');
        expect(await overflow(page), path).toBeLessThanOrEqual(0);
      }
    });
  }

  test('WW-243 AC1, AC2, AC4: each vehicle and each ticket is one labelled card, still a table for screen readers', async ({ browser, page, request }) => {
    const manager = await personaSession(browser, 'FLEET_MANAGER');
    const identifier = await vehicleWithTicket(request, manager.token);
    await manager.context.close();
    await signInAs(page, 'FLEET_MANAGER');

    await page.goto('/app/fleet/vehicles');
    await filterList(page, 'Filter by identifier', identifier);
    const row = page.getByRole('main').getByRole('row').filter({ hasText: identifier });
    await expect(row).toHaveCount(1);
    const card = (await row.boundingBox())!;
    expect(card.x).toBeGreaterThanOrEqual(0);
    expect(card.x + card.width).toBeLessThanOrEqual(PHONE.width);
    for (const label of ['Type', 'Model', 'State', 'Activation status', 'Organization']) {
      const cell = row.locator(`td[data-label="${label}"]`);
      await expect(cell).toBeVisible();
      expect(await cell.evaluate((td) => getComputedStyle(td, '::before').content)).toContain(label);
    }
    await expect(row.getByRole('cell', { name: identifier, exact: true })).toBeVisible();
    const edit = row.getByRole('button', { name: `Edit ${identifier}` });
    await edit.scrollIntoViewIfNeeded();
    await expect(edit).toBeInViewport();
    await expect(page.getByRole('main').getByRole('columnheader', { name: 'Model' })).toBeAttached();
    expect(await overflow(page)).toBeLessThanOrEqual(0);
    expect((await new AxeBuilder({ page }).include('main').withTags(TAGS).analyze()).violations).toEqual([]);

    await page.goto('/app/fleet/tickets');
    await filterList(page, 'Filter by vehicle', identifier);
    const ticket = page.getByRole('table', { name: 'Open tickets' }).getByRole('row').filter({ hasText: identifier });
    await expect(ticket).toHaveCount(1);
    const box = (await ticket.boundingBox())!;
    expect(box.x + box.width).toBeLessThanOrEqual(PHONE.width);
    for (const label of ['Priority', 'Kind', 'Status', 'Deadline', 'Time left', 'Assignee']) {
      await expect(ticket.locator(`td[data-label="${label}"]`)).toBeVisible();
    }
    const assign = ticket.getByRole('button', { name: `Assign technician to ${identifier}` });
    await assign.scrollIntoViewIfNeeded();
    await expect(assign).toBeInViewport();
    expect(await overflow(page)).toBeLessThanOrEqual(0);
    expect((await new AxeBuilder({ page }).include('main').withTags(TAGS).analyze()).violations).toEqual([]);
  });
});

test.describe('on a desktop', () => {
  test.use({ viewport: { width: 1280, height: 800 } });

  test('WW-243 AC3, WW-242 AC2, AC3: the tables keep their columns, the Edit action is not cut, and the menu marks the current section', async ({ browser, page, request }) => {
    const manager = await personaSession(browser, 'FLEET_MANAGER');
    const identifier = await vehicleWithTicket(request, manager.token);
    await manager.context.close();
    await signInAs(page, 'FLEET_MANAGER');
    await page.goto('/app/fleet/vehicles');
    await filterList(page, 'Filter by identifier', identifier);

    await expect(page.getByRole('main').getByRole('columnheader', { name: 'Model' })).toBeVisible();
    const row = page.getByRole('main').getByRole('row').filter({ hasText: identifier });
    const cells = await row.getByRole('cell').all();
    const tops = await Promise.all(cells.map(async (c) => Math.round((await c.boundingBox())!.y)));
    expect(new Set(tops).size, 'one line per vehicle: every cell on the same row').toBe(1);

    // The last column (Edit) is not cut by the panel: the table fits and its wrapper does not scroll.
    const edit = row.getByRole('button', { name: `Edit ${identifier}` });
    const wrap = page.getByRole('main').locator('.table-wrap').filter({ hasText: identifier });
    const [e, w] = [(await edit.boundingBox())!, (await wrap.boundingBox())!];
    expect(e.x + e.width, 'Edit ends inside the table area').toBeLessThanOrEqual(w.x + w.width);
    expect(await wrap.evaluate((d) => d.scrollWidth - d.clientWidth), 'the table does not scroll sideways').toBeLessThanOrEqual(0);

    const menu = page.getByRole('navigation', { name: 'Fleet sections' });
    await expect(menu.getByRole('combobox')).toHaveCount(0);
    const current = menu.getByRole('link', { name: 'Vehicles' });
    await expect(current).toHaveAttribute('aria-current', 'page');
    // Not by colour alone: the current section also carries a bar and a heavier weight.
    expect(await current.evaluate((a) => getComputedStyle(a, '::before').width)).toBe('3px');
    expect(Number(await current.evaluate((a) => getComputedStyle(a).fontWeight))).toBeGreaterThan(
      Number(await menu.getByRole('link', { name: 'Overview' }).evaluate((a) => getComputedStyle(a).fontWeight)),
    );
    expect((await new AxeBuilder({ page }).include('nav[aria-label="Fleet sections"]').withTags(TAGS).analyze()).violations).toEqual([]);
  });
  test('WW-246: a row whose actions are Edit, Activate or Deactivate, and Retire keeps them on one line, and WW-247 AC1: the allocation actions share one row', async ({ browser, page, request }) => {
    // A new vehicle is registered inactive, so its row offers "Activate"; the synthetic inventory's active vehicles offer "Deactivate".
    const manager = await personaSession(browser, 'FLEET_MANAGER');
    const inactive = await vehicleWithTicket(request, manager.token);
    await manager.context.close();
    await signInAs(page, 'FLEET_MANAGER');
    await page.goto('/app/fleet/vehicles');
    const rows = page.getByRole('main').getByRole('row');
    for (const [what, row] of [
      ['Activate', rows.filter({ hasText: inactive }).filter({ has: page.getByRole('button', { name: /^Activate / }) })],
      // Retire is offered only to available or in-maintenance vehicles; a reserved one (left by other specs) has no Retire.
      ['Deactivate', rows.filter({ has: page.getByRole('button', { name: /^Deactivate / }) }).filter({ has: page.getByRole('button', { name: /^Retire / }) }).first()],
    ] as const) {
      // WW-302: the new inactive vehicle is found through the filter; the synthetic rows are on the first page.
      await filterList(page, 'Filter by identifier', what === 'Activate' ? inactive : '');
      await expect(row, `a row with ${what}`).toBeVisible();
      const buttons = await row.getByRole('button').all();
      expect(buttons.length, `Edit, ${what} and Retire`).toBeGreaterThanOrEqual(3);
      const tops = await Promise.all(buttons.map(async (b) => Math.round((await b.boundingBox())!.y)));
      expect(new Set(tops).size, `${what}: every action on the same line`).toBe(1);
      const wrap = page.getByRole('main').locator('.table-wrap').filter({ has: page.getByRole('button', { name: new RegExp(`^${what} `) }) });
      expect(await wrap.evaluate((d) => d.scrollWidth - d.clientWidth), `${what}: the table does not scroll sideways`).toBeLessThanOrEqual(0);
    }
    await allocationPanelIsTidy(page, true);
  });
});

test.describe('on a small laptop', () => {
  test.use({ viewport: { width: 1024, height: 768 } });

  test('WW-241: with several row actions (Edit, Activate, Retire) the vehicle table still fits its panel, and WW-246: they stack evenly', async ({ browser, page, request }) => {
    const manager = await personaSession(browser, 'FLEET_MANAGER');
    const identifier = await vehicleWithTicket(request, manager.token);
    await manager.context.close();
    await signInAs(page, 'FLEET_MANAGER');
    await page.goto('/app/fleet/vehicles');
    await filterList(page, 'Filter by identifier', identifier);
    const wrap = page.getByRole('main').locator('.table-wrap').filter({ hasText: identifier });
    await expect(wrap).toBeVisible();
    expect(await wrap.evaluate((d) => d.scrollWidth - d.clientWidth), 'the table does not scroll sideways').toBeLessThanOrEqual(0);
    expect(await overflow(page)).toBeLessThanOrEqual(0);
    // WW-246: too narrow for one line, so the actions stack in one column of equal-width buttons, never split unevenly.
    const boxes = await Promise.all((await page.getByRole('main').getByRole('row').filter({ hasText: identifier }).getByRole('button').all())
      .map(async (b) => (await b.boundingBox())!));
    expect(boxes.length, 'Edit, Activate and Retire').toBeGreaterThanOrEqual(3);
    expect(new Set(boxes.map((b) => Math.round(b.y))).size, 'one button per line').toBe(boxes.length);
    expect(new Set(boxes.map((b) => `${Math.round(b.x)}:${Math.round(b.width)}`)).size, 'same left edge and width').toBe(1);
  });
});

// WW-266: the visually hidden "Actions" header (.sr-only, absolutely positioned) escaped the table's scroll container
// and widened the page between 521 and 560 px. Reproduced by Nuno Costa on 2026-12-18.
test.describe('between a phone and a tablet', () => {
  for (const width of [521, 540, 600, 768]) {
    test(`WW-266 AC1: at ${width} px no fleet section scrolls sideways`, async ({ browser, page, request }) => {
      const manager = await personaSession(browser, 'FLEET_MANAGER');
      await vehicleWithTicket(request, manager.token);
      await manager.context.close();
      await page.setViewportSize({ width, height: 900 });
      await signInAs(page, 'FLEET_MANAGER');
      for (const section of ['vehicles', 'tickets', 'organizations', 'allocation', 'hubs', 'people']) {
        await page.goto(`/app/fleet/${section}`);
        await page.waitForLoadState('networkidle');
        await expect(page.getByRole('main')).toBeVisible();
        expect(await overflow(page), `${section} at ${width} px`).toBe(0);
      }
    });
  }
});
