import { test, expect } from '@playwright/test';
import { signIn, sql, cleanup, startTrace, stopTrace, shot, note } from './helpers';

// F1: a source that cannot be read must be shown as unavailable, never as 0 (ADR 0013, Inferred).
const ORGS = /\/api\/v1\/organizations(\/|\?|$)/;
const VEHICLES = /\/api\/v1\/vehicles(\?|$)/; // list only; not /organizations/{id}/vehicles

function summaryValue(text: string, label: string): string | null {
  const m = text.match(new RegExp('(?:^|\n)' + label + '\\s*\\n\\s*([^\\n]+)'));
  return m ? m[1].trim() : null;
}

test.beforeEach(() => cleanup());
test.afterAll(() => cleanup());

const variants = [
  { name: 'organizations abort', re: ORGS, fail: 'abort' },
  { name: 'organizations 503', re: ORGS, fail: 503 },
  { name: 'vehicles abort (control)', re: VEHICLES, fail: 'abort' },
  { name: 'vehicles 503 (control)', re: VEHICLES, fail: 503 },
] as const;

for (const v of variants) {
  test(`F1 overview when ${v.name}`, async ({ page, context }, ti) => {
    await signIn(page, 'ines.duarte');
    await startTrace(context);
    const apiCalls: string[] = [];
    page.on('request', r => { if (r.url().includes('/api/')) apiCalls.push(`${r.method()} ${new URL(r.url()).pathname}${new URL(r.url()).search}`); });
    let hits = 0;
    await page.route(v.re, async route => {
      hits++;
      if (v.fail === 'abort') await route.abort('failed');
      else await route.fulfill({ status: 503, contentType: 'application/json', body: '{"status":503,"title":"Service Unavailable"}' });
    });
    await page.goto('/app/fleet');
    await expect(page.getByText('Summary')).toBeVisible();
    await page.waitForTimeout(2500);
    const main = await page.locator('main').innerText();
    const summary = main.slice(main.indexOf('Summary'), main.indexOf('Quick actions'));
    const db = {
      vehicles: sql('SELECT count(*) FROM vehicle'),
      available: sql("SELECT count(*) FROM vehicle WHERE state='AVAILABLE'"),
      notOffered: sql('SELECT count(*) FROM vehicle WHERE NOT active'),
      maintenance: sql("SELECT count(*) FROM vehicle WHERE state='MAINTENANCE'"),
      orgs: sql('SELECT count(*) FROM organization'), orgNames: sql('SELECT name FROM organization ORDER BY name'),
    };
    const ui = {
      vehicles: summaryValue(summary, 'Vehicles'),
      available: summaryValue(summary, 'Available'),
      notOffered: summaryValue(summary, 'Not Offered To Clients'),
      maintenance: summaryValue(summary, 'In Maintenance'),
      orgs: summaryValue(summary, 'Client Organizations'),
    };
    const alerts = await page.getByRole('alert').allInnerTexts();
    await note(ti, 'route-hits', String(hits));
    await note(ti, 'api-calls', apiCalls);
    await note(ti, 'ui-summary', ui);
    await note(ti, 'db-counts', db);
    await note(ti, 'alerts', alerts);
    await note(ti, 'main-text', main.slice(0, 1200));
    await shot(page, ti, 'overview');
    await stopTrace(context, ti);

    expect(hits, 'failure injection must actually match a request').toBeGreaterThan(0);
    if (v.re === ORGS) {
      expect.soft(ui.orgs, 'failed organizations source must not be shown as 0').not.toBe('0');
      expect.soft(ui.vehicles).toBe(db.vehicles);
      expect.soft(ui.available).toBe(db.available);
      expect.soft(ui.maintenance).toBe(db.maintenance);
    } else {
      for (const k of ['vehicles', 'available', 'notOffered', 'maintenance'] as const)
        expect.soft(ui[k], `failed vehicles source must not be shown as 0 (${k})`).not.toBe('0');
    }
  });
}
