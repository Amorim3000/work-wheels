import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signIn, signInAs } from './support/app';
import { env, FLEET_MANAGER_ADMIN } from './support/env';
// REQ_WW-22 REQ_WW-23 REQ_WW-86 REQ_WW-105 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// The account, department, rules and hub screens (WW-86, WW-22, WW-23, WW-105) against WCAG 2.2 A and AA. Automated
// checks find only part of the problems; keyboard and screen-reader behaviour still needs a person.
const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page }).withTags(TAGS).analyze();
  expect(result.violations).toEqual([]);
}

test('the account list and its confirmation dialog have no automatically detectable barriers', async ({ page }) => {
  await signIn(page, FLEET_MANAGER_ADMIN.username, env.password);
  await expect(page.getByTestId('who')).toHaveText(FLEET_MANAGER_ADMIN.name);
  await page.goto('/app/admin');
  const accounts = page.getByRole('region', { name: 'Accounts' });
  await expect(accounts.getByRole('rowheader').first()).toBeVisible();
  await accessible(page);

  await accounts.getByRole('button', { name: /^Deactivate / }).first().click();
  const dialog = accounts.getByRole('alertdialog');
  await expect(dialog.getByRole('button', { name: 'Cancel' })).toBeFocused();
  await accessible(page);
  await dialog.getByRole('button', { name: 'Cancel' }).click();
});

test('the client manager area has no automatically detectable barriers', async ({ page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client');
  await expect(page.getByRole('region', { name: 'Department usage' })).toBeVisible();
  await accessible(page);
  await page.goto('/app/client/departments');
  await expect(page.getByRole('region', { name: 'Departments' })).toBeVisible();
  await accessible(page);
  await page.goto('/app/client/members');
  await expect(page.getByRole('region', { name: 'Members' })).toBeVisible();
  await accessible(page);
  await page.goto('/app/client/rules');
  await expect(page.getByRole('form', { name: 'Rules of use' })).toBeVisible();
  await accessible(page);
});

test('the operator hub screen has no automatically detectable barriers', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  // Hubs are registered on their own page of the fleet area (hubs.spec.ts).
  await page.goto('/app/fleet/hubs');
  await expect(page.getByRole('form', { name: 'Register a hub' })).toBeVisible();
  await accessible(page);
});
