// EXP-I5-OPS-01 probe for candidate F2 (session evidence; not part of the suite, run from app/e2e: copy into tests/, EVIDENCE_DIR=<this folder> E2E_ENV_FILE=<env> COMPOSE_PROJECT_NAME=<project> npx playwright test <file>).
import { test, expect } from '@playwright/test';
import { signInAs } from './support/app';

test.use({ viewport: { width: 390, height: 844 } });

test('F2: the technician groups by hub using the telemetry label, not the hub of record', async ({ page }) => {
  await signInAs(page, 'TECHNICIAN');
  await page.goto('/app/technician');
  const main = page.getByRole('main');
  await expect(main.getByText('bike-010')).toBeVisible();
  await main.getByLabel('Group by hub').check();
  await page.screenshot({ path: `${process.env.EVIDENCE_DIR ?? '.'}/f2-technician-group-by-hub-phone.png`, fullPage: true });
  // Observation, not an assertion of the expected behaviour: record which hub heading is shown.
  console.log('hub headings:', await main.getByRole('heading').allInnerTexts());
});
