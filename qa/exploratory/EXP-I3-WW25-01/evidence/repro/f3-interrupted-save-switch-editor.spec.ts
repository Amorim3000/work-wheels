import { test, expect } from '@playwright/test';
import { signIn, sql, cleanup, insertVehicle, startTrace, stopTrace, shot, note } from './helpers';

// F3: interrupted save of A, then switching to B's editor while A's PUT is held.
// Hard oracle (H13/AC8, Specified): persisted A has only A's values, B unchanged.
// Draft retention of B (O-53/O-54, Ambiguous) is recorded as observation, not asserted.
test.beforeEach(() => {
  cleanup();
  insertVehicle('QA79R-A', 'AVAILABLE', null, false, 'A-orig');
  insertVehicle('QA79R-B', 'AVAILABLE', null, false, 'B-orig');
});
test.afterAll(() => cleanup());

const dbRow = (ident: string) => sql(
  `SELECT v.version || '|' || a.attribute_value FROM vehicle v JOIN vehicle_attribute a ON a.vehicle_id = v.id AND a.attribute_name = 'model' WHERE v.identifier = '${ident}'`);

test('F3 held PUT on A, open B editor and type, then release', async ({ page, context }, ti) => {
  const aId = sql("SELECT id FROM vehicle WHERE identifier = 'QA79R-A'");
  await signIn(page, 'ines.duarte');
  await startTrace(context);

  let release!: () => void;
  const gate = new Promise<void>(r => (release = r));
  let entered!: () => void;
  const handlerEntered = new Promise<void>(r => (entered = r));
  const puts: string[] = [];
  await page.route('**/api/v1/vehicles/*', async route => {
    const req = route.request();
    if (req.method() === 'PUT' && req.url().includes(aId)) {
      puts.push(req.postData() ?? '');
      entered();
      await gate;
    }
    await route.continue();
  });

  await page.goto('/app/fleet/vehicles');
  await page.getByRole('row', { name: /QA79R-A/ }).getByRole('button', { name: 'Edit' }).click();
  const formA = page.getByRole('form', { name: 'Edit QA79R-A' });
  await formA.getByLabel('Model').fill('A-new');
  await formA.getByRole('button', { name: /Save/ }).click();
  await handlerEntered; // A's PUT is now in flight and held

  const editB = page.getByRole('row', { name: /QA79R-B/ }).getByRole('button', { name: 'Edit' });
  await note(ti, 'B Edit button enabled while A held', String(await editB.isEnabled()));
  await note(ti, 'A form state while held', { count: await formA.count(), saveText: await formA.getByRole('button', { name: /Sav/ }).allInnerTexts() });
  // Revalidation (REVALIDATION.md step 5): the F3 fix disables the other Edit buttons while a save is in flight, so the
  // switch is attempted only when it is possible. Only this step changed; the persisted-data oracle below did not.
  const switchable = await editB.isEnabled();
  ti.annotations.push({ type: 'F3 editor switch while A held', description: switchable ? 'possible' : 'blocked (Edit disabled)' });
  const formB = page.getByRole('form', { name: 'Edit QA79R-B' });
  if (switchable) {
    await editB.click();
    await formB.getByLabel('Model').fill('B-draft');
  }
  const before = { formBCount: await formB.count(), formBModel: (await formB.count()) ? await formB.getByLabel('Model').inputValue() : null, formACount: await formA.count() };
  await note(ti, 'before release', before);
  await shot(page, ti, '1-before-release');

  const putResp = page.waitForResponse(r => r.request().method() === 'PUT' && r.url().includes(aId));
  release();
  const resp = await putResp;
  await page.waitForTimeout(1500);
  const after = {
    putStatus: resp.status(),
    formBCount: await formB.count(),
    formBModel: (await formB.count()) ? await formB.getByLabel('Model').inputValue() : null,
    formACount: await formA.count(),
    status: await page.getByRole('status').allInnerTexts(),
    alerts: await page.getByRole('alert').allInnerTexts(),
    rowA: await page.getByRole('row', { name: /QA79R-A/ }).innerText(),
    rowB: await page.getByRole('row', { name: /QA79R-B/ }).innerText(),
  };
  await note(ti, 'after release', after);
  await note(ti, 'PUT bodies for A', puts);
  await shot(page, ti, '2-after-release');
  await stopTrace(context, ti);

  const db = { A: dbRow('QA79R-A'), B: dbRow('QA79R-B') };
  await note(ti, 'db version|model', db);
  ti.annotations.push({ type: 'O-53/O-54 draft retention', description: `B editor open before=${before.formBCount} after=${after.formBCount}, model after=${after.formBModel}` });

  // Specified oracle (H13/AC8)
  expect(db.A).toBe('1|A-new');
  expect(db.B).toBe('0|B-orig');
  expect(puts.every(b => !b.includes('B-draft'))).toBe(true);
});
