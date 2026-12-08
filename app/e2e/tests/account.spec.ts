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

// Feedback of the manual pass (2026-12-08): on a phone the bar wrapped in the middle of its content and looked crowded.
test.describe('on a phone-sized screen', () => {
  test.use({ viewport: { width: 360, height: 740 } });

  for (const role of ['TECHNICIAN', 'FLEET_MANAGER', 'CLIENT_MANAGER'] as RoleName[]) {
    test(`${role}: the bar fits two tidy rows and its menu stays on screen`, async ({ page }) => {
      await signInAs(page, role);
      const brand = page.locator('header.bar > strong');
      const link = page.getByRole('navigation', { name: 'Primary' }).getByRole('link').first();
      const user = page.getByRole('button', { name: new RegExp(PERSONAS[role].name) });
      const [b, l, u] = await Promise.all([brand.boundingBox(), link.boundingBox(), user.boundingBox()]);
      // Row 1: brand and user control side by side; row 2: the area link underneath.
      expect(Math.abs(b!.y + b!.height / 2 - (u!.y + u!.height / 2))).toBeLessThan(b!.height);
      expect(l!.y).toBeGreaterThan(u!.y + u!.height - 2);
      for (const box of [b!, l!, u!]) expect(box.x + box.width).toBeLessThanOrEqual(360);
      expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);

      await user.click();
      const signOut = page.getByRole('button', { name: 'Sign out' });
      const m = await signOut.boundingBox();
      expect(m!.x).toBeGreaterThanOrEqual(0);
      expect(m!.x + m!.width).toBeLessThanOrEqual(360);
    });
  }
});
