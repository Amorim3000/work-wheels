// EXP-I5-MAINT-01 probes (exploratory, not a regression test; not committed as a test).
import { test, APIRequestContext } from '@playwright/test';
import { personaSession, asBearer } from './support/app';

const uid = () => `EXP5-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 5)}`.toUpperCase();
const log = (id: string, what: string, data: unknown) => console.log(`OBS ${id} | ${what} | ${JSON.stringify(data).slice(0, 600)}`);

async function call(r: APIRequestContext, method: string, url: string, token: string, data?: unknown) {
  const res = await r.fetch(url, { method, ...asBearer(token), data });
  let body: any = null; const text = await res.text();
  try { body = JSON.parse(text); } catch { body = text.slice(0, 200); }
  return { status: res.status(), type: res.headers()['content-type'], body };
}

test('EXP5 probes', async ({ browser, request }) => {
  test.setTimeout(240_000);
  const fm = await personaSession(browser, 'FLEET_MANAGER');
  const tech = await personaSession(browser, 'TECHNICIAN');
  const cm = await personaSession(browser, 'CLIENT_MANAGER');
  const emp = await personaSession(browser, 'EMPLOYEE');
  const me = (await call(request, 'GET', '/api/v1/me', tech.token)).body.subject;
  const fmSub = (await call(request, 'GET', '/api/v1/me', fm.token)).body.subject;
  const vehicle = async () => (await call(request, 'POST', '/api/v1/vehicles', fm.token, { identifier: uid(), type: 'ELECTRIC_BIKE', attributes: { model: 'EXP' } })).body;
  const open = (vehicleId: string, priority: string, cat: string, blocking: boolean) =>
    call(request, 'POST', '/api/v1/tickets', fm.token, { vehicleId, kind: 'REPAIR', priority, blocking, faultCategory: cat, description: 'exp5' });
  const state = async (id: string) => (await call(request, 'GET', `/api/v1/vehicles/${id}`, fm.token)).body.state;

  // R6 deadlines per priority (BR16: P1 4 h, P2 24 h, P3 72 h)
  for (const p of ['P1', 'P2', 'P3']) {
    const v = await vehicle(); const t = (await open(v.id, p, 'MOTOR', false)).body;
    const hours = (Date.parse(t.deadline) - Date.parse(t.createdAt ?? t.openedAt)) / 3.6e6;
    log('R6', `deadline hours ${p}`, { hours, keys: Object.keys(t) });
  }
  // R7 validation and unknown vehicle
  log('R7', 'open for unknown vehicle', await open('00000000-0000-0000-0000-00000000dead', 'P1', 'BRAKES', true));
  log('R7', 'open with no priority', await call(request, 'POST', '/api/v1/tickets', fm.token, { vehicleId: (await vehicle()).id, kind: 'REPAIR', blocking: true, faultCategory: 'BRAKES', description: 'x' }));
  log('R7', 'open with unknown category', await open((await vehicle()).id, 'P1', 'TELEPORTER', true));
  // R7 roles
  for (const [name, s] of [['CLIENT_MANAGER', cm], ['EMPLOYEE', emp], ['TECHNICIAN', tech]] as const) {
    log('R7', `${name} GET /api/v1/tickets`, { status: (await call(request, 'GET', '/api/v1/tickets', s.token)).status });
    log('R7', `${name} GET /api/v1/dashboard/fleet`, { status: (await call(request, 'GET', '/api/v1/dashboard/fleet', s.token)).status });
  }
  // R1 assign to a non-technician, stale assign
  const v1 = await vehicle(); const t1 = (await open(v1.id, 'P2', 'BRAKES', true)).body;
  log('R1', 'assign to the fleet manager (not a technician)', await call(request, 'PUT', `/api/v1/tickets/${t1.id}/assignee`, fm.token, { technician: fmSub, version: t1.version }));
  const a1 = await call(request, 'PUT', `/api/v1/tickets/${t1.id}/assignee`, fm.token, { technician: me, version: t1.version });
  log('R1', 'assign ok', { status: a1.status });
  log('R1', 'assign again with the stale version', await call(request, 'PUT', `/api/v1/tickets/${t1.id}/assignee`, fm.token, { technician: me, version: t1.version }));
  // R3/R1 transitions: OPEN->RESOLVED directly, then start, resolve, resolve again
  const cur = async (id: string) => (await call(request, 'GET', `/api/v1/technician/tickets/${id}`, tech.token)).body;
  let tk = await cur(t1.id);
  log('R1', 'technician view of assigned ticket', { status: tk.status, version: tk.version });
  log('R1', 'resolve straight from ASSIGNED', await call(request, 'PUT', `/api/v1/technician/tickets/${t1.id}/status`, tech.token, { status: 'RESOLVED', version: tk.version }));
  tk = await cur(t1.id);
  const st = await call(request, 'PUT', `/api/v1/technician/tickets/${t1.id}/status`, tech.token, { status: 'IN_PROGRESS', version: tk.version });
  log('R1', 'start', { status: st.status });
  // reassign away while in progress (charter R2)
  const tAfterStart = (await call(request, 'GET', `/api/v1/tickets`, fm.token)).body;
  const row = (Array.isArray(tAfterStart) ? tAfterStart : tAfterStart.tickets ?? []).find((x: any) => x.id === t1.id);
  log('R2', 'fleet view after start', row ? { status: row.status, version: row.version, assignee: row.assignee ?? row.assigneeSubject } : 'not in list');
  log('R2', 'unassign (null) while in progress', await call(request, 'PUT', `/api/v1/tickets/${t1.id}/assignee`, fm.token, { technician: null, version: row?.version }));
  tk = await cur(t1.id);
  log('R2', 'technician reads it after unassign', { status: tk?.status ?? tk, code: tk?.code });
  // R3 two blocking tickets, release only after the last
  const v2 = await vehicle();
  const b1 = (await open(v2.id, 'P1', 'BRAKES', true)).body; const b2 = (await open(v2.id, 'P2', 'MOTOR', true)).body;
  for (const b of [b1, b2]) await call(request, 'PUT', `/api/v1/tickets/${b.id}/assignee`, fm.token, { technician: me, version: b.version });
  const finish = async (id: string) => { let x = await cur(id); const s = await call(request, 'PUT', `/api/v1/technician/tickets/${id}/status`, tech.token, { status: 'IN_PROGRESS', version: x.version });
    return call(request, 'PUT', `/api/v1/technician/tickets/${id}/status`, tech.token, { status: 'RESOLVED', version: s.body.ticket?.version ?? s.body.version }); };
  const r1 = await finish(b1.id); log('R3', 'resolve first of two blockers', { status: r1.status, release: r1.body.release ?? r1.body, vehicle: await state(v2.id) });
  const r1b = await call(request, 'PUT', `/api/v1/technician/tickets/${b1.id}/status`, tech.token, { status: 'RESOLVED', version: r1.body.ticket?.version });
  log('R1', 'resolve the same ticket again', r1b);
  const r2 = await finish(b2.id); log('R3', 'resolve last blocker', { status: r2.status, release: r2.body.release, vehicle: await state(v2.id) });
  // BR6 same category again while unresolved, and a weaker repeat
  const v3 = await vehicle(); await open(v3.id, 'P2', 'BRAKES', true);
  log('BR6', 'same category, stricter', await open(v3.id, 'P1', 'BRAKES', true));
  log('BR6', 'same category, weaker', await open(v3.id, 'P3', 'BRAKES', false));
  log('R3', 'cosmetic non-blocking keeps vehicle', { vehicle: await (async () => { const v = await vehicle(); await open(v.id, 'P3', 'COSMETIC_BODY', false); return state(v.id); })() });
  log('R3', 'cosmetic category opened as blocking', { vehicle: await (async () => { const v = await vehicle(); const r = await open(v.id, 'P3', 'COSMETIC_BODY', true); return { status: r.status, state: await state(v.id) }; })() });
  // history visible to the fleet manager
  log('R1', 'history of t1 (fleet manager)', await call(request, 'GET', `/api/v1/tickets/${t1.id}/history`, fm.token));
  // R5 dashboard consistency
  const d = (await call(request, 'GET', '/api/v1/dashboard/fleet', fm.token)).body;
  log('R5', 'dashboard', d);
});
