import { expect, test } from '@playwright/test';
import { PERSONAS, type RoleName } from './support/env';
import { openAccount, signInAs } from './support/app';

// The account details are one page for every role, opened from the person's name in the bar. They are not repeated at the bottom
// of every area page, and the primary navigation keeps its single link per role.
for (const role of Object.keys(PERSONAS) as RoleName[]) {
  test(`${role}: the account details are on their own page, not on the area page`, async ({ page }) => {
    await signInAs(page, role);
    await expect(page.getByRole('region', { name: 'Account' })).toHaveCount(0);

    await openAccount(page);
    const account = page.getByRole('region', { name: 'Account' });
    await expect(account).toBeVisible();
    await expect(account.getByTestId('roles')).toHaveText(role);
    await expect(page.getByRole('heading', { name: 'Account', level: 1 })).toBeVisible();
    await page.getByTestId('who').click();
    await expect(page.getByRole('link', { name: 'Account' })).toHaveAttribute('aria-current', 'page');
    await expect(page.getByRole('navigation', { name: 'Primary' }).getByRole('link')).toHaveCount(1);
  });
}

test('the primary navigation takes the person back from the account page to their area', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await openAccount(page);
  await page.getByRole('navigation', { name: 'Primary' }).getByRole('link', { name: 'Fleet' }).click();
  await expect(page).toHaveURL(/\/app\/fleet$/);
  await expect(page.getByRole('region', { name: 'Account' })).toHaveCount(0);
});

test('the user menu is the one control for account and sign out, and closes with Escape or a click elsewhere', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  const trigger = page.getByRole('button', { name: new RegExp(PERSONAS.EMPLOYEE.name) });
  await expect(trigger).toHaveAttribute('aria-expanded', 'false');
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);

  await trigger.click();
  await expect(trigger).toHaveAttribute('aria-expanded', 'true');
  await expect(page.getByRole('link', { name: 'Account' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();

  await page.keyboard.press('Escape');
  await expect(trigger).toHaveAttribute('aria-expanded', 'false');
  await expect(trigger).toBeFocused();

  await trigger.click();
  await page.getByRole('heading', { level: 1 }).click();
  await expect(trigger).toHaveAttribute('aria-expanded', 'false');

  await trigger.click();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
});
