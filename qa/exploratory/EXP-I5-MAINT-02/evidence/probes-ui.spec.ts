// EXP-I5-MAINT-02 probes (exploratory, run from app/e2e/tests; not a regression test).
import { test, Page, APIRequestContext } from '@playwright/test';
import { personaSession, asBearer, provisionAccount, signInAs, signIn } from './support/app';
import type { RoleName } from './support/env';

const uid = () => `EXP52-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 5)}`.toUpperCase();
const log = (id: string, what: string, data: unknown) => console.log(`OBS ${id} | ${what} | ${JSON.stringify(data).slice(0, 700)}`);
const main = (p: Page) => p.getByRole('main');
const msgs = async (p: Page) => (await main(p).locator('[role=status],[role=alert]').allInnerTexts()).filter((t) => t.trim());
async function api(r: APIRequestContext, method: string, url: string, token: string, data?: unknown) {
  const res = await r.fetch(url, { method, ...asBearer(token), data }); const t = await res.text();
  try { return { status: res.status(), body: JSON.parse(t) }; } catch { return { status: res.status(), body: t.slice(0, 200) }; }
}

test('EXP5-2 UI probes', async ({ browser, request }) => {
  test.setTimeout(300_000);
  const fm = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const carlos = (await api(request, 'GET', '/api/v1/me', tech.token)).body.subject;
  const tech2 = await provisionAccount(browser, request, 'FLEET_MANAGER', 'TECHNICIAN');
  const t2ctx = await browser.newContext(); const t2page = await t2ctx.newPage();
  await signIn(t2page, tech2.email, tech2.password);
  const techs = (await api(request, 'GET', '/api/v1/technicians', fm.token)).body;
  const t2sub = (techs as any[]).find((t) => t.subject !== carlos)?.subject;
  log('S2', 'technicians in the picker', { count: techs.length, haveSecond: !!t2sub, t2url: t2page.url() });

  const newTicket = async () => {
    const identifier = uid();
    const v = (await api(request, 'POST', '/api/v1/vehicles', fm.token, { identifier, type: 'ELECTRIC_BIKE', attributes: { model: 'EXP' } })).body;
    const t = (await api(request, 'POST', '/api/v1/tickets', fm.token, { vehicleId: v.id, kind: 'REPAIR', priority: 'P2', blocking: true, faultCategory: 'BRAKES', description: 'exp5-2' })).body;
    return { identifier, id: t.id as string, version: t.version as number };
  };
  const ticket = async (id: string) => ((await api(request, 'GET', '/api/v1/tickets', fm.token)).body as any[]).find((t) => t.id === id);

  // S1a: two fleet-manager tabs; tab A assigns carlos, stale tab B then assigns the second technician.
  const a = await newTicket();
  const tabA = fm.page; const tabB = await fm.context.newPage();
  for (const p of [tabA, tabB]) await p.goto('/app/fleet/tickets');
  const rowOf = (p: Page) => main(p).getByRole('table', { name: 'Open tickets' }).getByRole('row').filter({ hasText: a.identifier });
  await rowOf(tabA).getByLabel(`Technician for ${a.identifier}`).selectOption(carlos);
  await rowOf(tabA).getByRole('button', { name: `Assign technician to ${a.identifier}` }).click();
  await tabA.waitForTimeout(1500);
  const optsB = await rowOf(tabB).getByLabel(`Technician for ${a.identifier}`).locator('option').evaluateAll((o) => o.map((x) => (x as HTMLOptionElement).value));
  if (t2sub && optsB.includes(t2sub)) {
    await rowOf(tabB).getByLabel(`Technician for ${a.identifier}`).selectOption(t2sub);
    await rowOf(tabB).getByRole('button', { name: `Assign technician to ${a.identifier}` }).click();
    await tabB.waitForTimeout(1500);
  }
  const s1 = await ticket(a.id);
  log('S1', 'stale tab B assigns another technician after tab A', { finalAssigneeIsCarlos: s1.assignee === carlos, version: s1.version, tabBMessages: await msgs(tabB), tabBRow: (await rowOf(tabB).innerText()).replace(/\s+/g, ' ').slice(0, 160) });

  // S1b: technician in two tabs; A starts, stale B starts, A resolves, stale B resolves.
  const b = await newTicket();
  await api(request, 'PUT', `/api/v1/tickets/${b.id}/assignee`, fm.token, { technician: carlos, version: b.version });
  const tA = tech.page; const tB = await tech.context.newPage();
  const detailIn = async (p: Page) => { await p.goto('/app/technician'); await main(p).getByRole('button', { name: new RegExp(`Details for ${b.identifier}`) }).click(); return main(p).getByRole('region', { name: 'Ticket detail' }); };
  const dA = await detailIn(tA); const dB = await detailIn(tB);
  await dA.getByRole('button', { name: `Start work: ${b.identifier}` }).click(); await tA.waitForTimeout(1000);
  await dB.getByRole('button', { name: `Start work: ${b.identifier}` }).click(); await tB.waitForTimeout(1000);
  log('S1', 'stale tab starts work already started', { messages: await msgs(tB), buttons: await dB.getByRole('button').allInnerTexts() });
  await dA.getByRole('button', { name: `Resolve: ${b.identifier}` }).click(); await tA.waitForTimeout(1000);
  const resolveB = dB.getByRole('button', { name: `Resolve: ${b.identifier}` });
  if (await resolveB.count()) { await resolveB.click(); await tB.waitForTimeout(1000); }
  const hist = (await api(request, 'GET', `/api/v1/tickets/${b.id}/history`, fm.token)).body as any[];
  log('S1', 'stale tab resolves an already resolved ticket', { messages: await msgs(tB), historyTypes: hist.map((h) => h.type) });

  // S2: reassignment ASSIGNED carlos -> tech2, and IN_PROGRESS -> tech2.
  if (t2sub) {
    const c = await newTicket();
    const a1 = (await api(request, 'PUT', `/api/v1/tickets/${c.id}/assignee`, fm.token, { technician: carlos, version: c.version })).body;
    const r = await api(request, 'PUT', `/api/v1/tickets/${c.id}/assignee`, fm.token, { technician: t2sub, version: a1.version });
    const carlosSees = ((await api(request, 'GET', '/api/v1/technician/tickets', tech.token)).body as any[]).some?.((t) => t.id === c.id);
    log('S2', 'reassign ASSIGNED carlos -> tech2', { status: r.status, assigneeIsT2: r.body.assignee === t2sub, carlosStillSees: carlosSees, carlosById: (await api(request, 'GET', `/api/v1/technician/tickets/${c.id}`, tech.token)).status });
    await t2page.goto('/app/technician'); await t2page.waitForTimeout(1500);
    log('S2', 'tech2 screen lists it', { listed: (await main(t2page).innerText()).includes(c.identifier) });
    const d = await newTicket();
    const d1 = (await api(request, 'PUT', `/api/v1/tickets/${d.id}/assignee`, fm.token, { technician: carlos, version: d.version })).body;
    const d2 = (await api(request, 'PUT', `/api/v1/technician/tickets/${d.id}/status`, tech.token, { status: 'IN_PROGRESS', version: d1.version })).body;
    const rr = await api(request, 'PUT', `/api/v1/tickets/${d.id}/assignee`, fm.token, { technician: t2sub, version: d2.ticket?.version });
    log('S2', 'reassign IN_PROGRESS carlos -> tech2', { status: rr.status, body: rr.status === 200 ? { status: rr.body.status, assigneeIsT2: rr.body.assignee === t2sub } : rr.body });
  }

  // S3: phone width in every area and fleet section.
  const pages: [RoleName, string][] = [['FLEET_MANAGER', '/app/fleet'], ['FLEET_MANAGER', '/app/fleet/vehicles'], ['FLEET_MANAGER', '/app/fleet/tickets'], ['FLEET_MANAGER', '/app/fleet/hubs'], ['FLEET_MANAGER', '/app/fleet/dashboard'],
    ['CLIENT_MANAGER', '/app/client'], ['EMPLOYEE', '/app/employee'], ['TECHNICIAN', '/app/technician'], ['ADMIN', '/app/admin'], ['TECHNICIAN', '/app/account']];
  for (const [role, path] of pages) {
    const ctx = await browser.newContext({ viewport: { width: 360, height: 740 } }); const p = await ctx.newPage();
    await signInAs(p, role); await p.goto(path); await p.waitForTimeout(1500);
    const over = await p.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    log('S3', `phone overflow ${role} ${path}`, { overflowPx: over, h1: await p.getByRole('heading', { level: 1 }).first().innerText().catch(() => null) });
    await ctx.close();
  }

  // S4: keyboard walk through the fleet tickets page; unnamed controls and focus without a visible indicator.
  const k = fm.page; await k.goto('/app/fleet/tickets'); await k.waitForTimeout(1000);
  const seen: any[] = [];
  for (let i = 0; i < 45; i++) {
    await k.keyboard.press('Tab');
    seen.push(await k.evaluate(() => { const e = document.activeElement as HTMLElement; const cs = getComputedStyle(e);
      const name = e.getAttribute('aria-label') || (e as any).labels?.[0]?.innerText || e.innerText || e.getAttribute('title') || '';
      return { tag: e.tagName, name: name.trim().slice(0, 40), visible: cs.outlineStyle !== 'none' && cs.outlineWidth !== '0px' || cs.boxShadow !== 'none' }; }));
  }
  log('S4', 'unnamed focus stops', seen.filter((s) => !s.name));
  log('S4', 'focus stops without outline/box-shadow', seen.filter((s) => !s.visible));
  log('S4', 'first focus stops', seen.slice(0, 12).map((s) => `${s.tag}:${s.name}`));
});
