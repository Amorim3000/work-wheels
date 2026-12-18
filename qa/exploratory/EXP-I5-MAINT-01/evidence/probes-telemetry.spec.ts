import { test } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { personaSession, asBearer } from './support/app';
const log = (id: string, what: string, data: unknown) => console.log(`OBS ${id} | ${what} | ${JSON.stringify(data).slice(0, 500)}`);
const pub = (vid: string, at: string, codes: string[], battery = 80) => execFileSync('docker', ['exec', 'ww-exp5-e2e-broker-1', 'mosquitto_pub', '-q', '1', '-t', `fleet/${vid}/telemetry`, '-m',
  JSON.stringify({ schema_version: 1, vehicle_id: vid, observed_at: at, battery_percent: battery, hub_id: 'hub-001', locked: true, fault_codes: codes })]);
test('EXP5 telemetry', async ({ browser, request }) => {
  test.setTimeout(120_000);
  const fm = await personaSession(browser, 'FLEET_MANAGER');
  const vid = `EXP5-TLM-${Date.now().toString(36)}`.toUpperCase();
  const v = await (await request.post('/api/v1/vehicles', { ...asBearer(fm.token), data: { identifier: vid, type: 'ELECTRIC_BIKE', attributes: { model: 'EXP' } } })).json();
  const t0 = Date.now();
  const at = (s: number) => new Date(t0 + s * 1000).toISOString();
  const tickets = async () => ((await (await request.get('/api/v1/tickets', asBearer(fm.token))).json()) as any[]).filter((t) => t.vehicleId === v.id)
    .map((t) => ({ cat: t.faultCategory, p: t.priority, blocking: t.blocking, createdBy: t.createdBy, status: t.status }));
  const state = async () => (await (await request.get(`/api/v1/vehicles/${v.id}`, asBearer(fm.token))).json()).state;
  pub(vid, at(0), ['E10']); pub(vid, at(0), ['E10']); pub(vid, at(5), ['E10']);
  await new Promise((r) => setTimeout(r, 9000));
  log('R4', 'after E10 x3 (one duplicate, one newer)', { state: await state(), tickets: await tickets() });
  pub(vid, at(10), ['E10', 'C01']);
  await new Promise((r) => setTimeout(r, 9000));
  log('R4', 'after E10 + C01', { state: await state(), tickets: await tickets() });
  pub(vid, at(2), ['E30']);
  await new Promise((r) => setTimeout(r, 9000));
  log('R4', 'older reading with E30 arrives', { state: await state(), tickets: await tickets() });
  pub(vid, at(15), []);
  await new Promise((r) => setTimeout(r, 4000));
  log('R4', 'fault disappears from telemetry', { state: await state(), tickets: await tickets() });
  const d = await (await request.get('/api/v1/dashboard/fleet', asBearer(fm.token))).json();
  log('R5', 'dashboard sum check', { total: d.total, sum: d.byState.reduce((a: number, s: any) => a + s.count, 0), activePlusInactive: d.active + d.inactive });
});
