import { test, expect, Page } from '@playwright/test';
import { signIn, sql, cleanup, insertVehicle, HOSPITAL, startTrace, stopTrace, shot, note } from './helpers';

// F2: active is a flag separate from operational state (ADR 0013, Inferred);
// the UI must not claim a vehicle in MAINTENANCE is offered to clients.
async function readTable(page: Page) {
  const table = page.getByRole('table').first();
  await expect(table).toBeVisible();
  const headers = (await table.getByRole('columnheader').allInnerTexts()).map(s => s.trim());
  const rows: Record<string, string[]> = {};
  for (const r of await table.locator('tbody tr').all()) {
    const cells = (await r.getByRole('cell').allInnerTexts()).map(s => s.trim());
    rows[cells[0]] = cells;
  }
  return { headers, rows };
}

test.beforeEach(() => {
  cleanup();
  insertVehicle('QA79R-M', 'MAINTENANCE', HOSPITAL, true, 'Repro-Maint');
  insertVehicle('QA79R-R', 'RESERVED', HOSPITAL, true, 'Repro-Res');
});
test.afterAll(() => cleanup());

for (const p of [
  { user: 'ines.duarte', path: '/app/fleet/vehicles', role: 'Fleet Manager' },
  { user: 'rui.tavares', path: '/app/client', role: 'Client Manager (Hospital da Ria)' },
]) {
  test(`F2 ${p.role} list for active MAINTENANCE / RESERVED vehicles`, async ({ page, context }, ti) => {
    await note(ti, 'db-fixtures', sql("SELECT identifier, state, active, organization_id FROM vehicle WHERE identifier LIKE 'QA79R-%' ORDER BY 1"));
    await signIn(page, p.user);
    await startTrace(context);
    await page.goto(p.path);
    await expect(page.getByRole('cell', { name: 'QA79R-M', exact: true })).toBeVisible({ timeout: 15_000 });
    const { headers, rows } = await readTable(page);
    await note(ti, 'headers', headers);
    await note(ti, 'row QA79R-M', rows['QA79R-M']);
    await note(ti, 'row QA79R-R', rows['QA79R-R']);
    await shot(page, ti, 'list');
    await stopTrace(context, ti);

    const offeredIdx = headers.findIndex(h => /offered/i.test(h));
    const stateIdx = headers.findIndex(h => /^state$/i.test(h));
    await note(ti, 'columns', { offeredIdx, stateIdx });
    // Observation for RESERVED (oracle weaker: reserved is not a blocking fault).
    if (offeredIdx >= 0) await note(ti, 'RESERVED offered value', rows['QA79R-R']?.[offeredIdx]);
    // RED probe: a maintenance vehicle must not be presented as offered to clients.
    if (offeredIdx >= 0) expect(rows['QA79R-M'][offeredIdx], 'MAINTENANCE vehicle shown as offered to clients').not.toBe('Yes');
    else expect(rows['QA79R-M'].join(' | ')).not.toMatch(/\bYes\b/);
  });
}
