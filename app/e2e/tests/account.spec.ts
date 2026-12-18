import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { env, PERSONAS, type RoleName } from './support/env';
import { openAccount, signIn, signInAs } from './support/app';

// The account details are one page for every role, opened from the person's name in the bar. They are not repeated at the bottom
// of every area page, and the primary navigation keeps its single link per role.
for (const role of Object.keys(PERSONAS) as RoleName[]) {
  test(`${role}: the account details are on their own page, not on the area page`, async ({ page }) => {
    await signInAs(page, role);
    // Exact: the administrator's area has an "Accounts" list, which is not the person's own account details.
    await expect(page.getByRole('region', { name: 'Account', exact: true })).toHaveCount(0);

    await openAccount(page);
    const account = page.getByRole('region', { name: 'Account', exact: true });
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
  await expect(page.getByRole('region', { name: 'Account', exact: true })).toHaveCount(0);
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

// WW-166 (PR #108 follow-ups): keyboard, accessibility and new-tab behaviour of the user menu and the bar.
const userButton = (page: Page, role: RoleName) => page.getByRole('button', { name: new RegExp(PERSONAS[role].name) });

test('WW-166 AC1: opening Account from the menu puts focus on the page title', async ({ page }) => {
  await signInAs(page, 'TECHNICIAN');
  await openAccount(page);
  await expect(page.getByRole('heading', { name: 'Account', level: 1 })).toBeFocused();
});

test('WW-166 AC2: tabbing out of the open menu closes it', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  const trigger = userButton(page, 'EMPLOYEE');
  await trigger.focus();
  await page.keyboard.press('Enter');
  await expect(trigger).toHaveAttribute('aria-expanded', 'true');

  await page.keyboard.press('Tab');
  await expect(page.getByRole('link', { name: 'Account' })).toBeFocused();
  await page.keyboard.press('Tab');
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeFocused();
  await page.keyboard.press('Tab');
  await expect(trigger).toHaveAttribute('aria-expanded', 'false');
  await expect(page.getByRole('link', { name: 'Account' })).toHaveCount(0);
});

test('WW-166 AC5: the bar with its menu open has no serious accessibility violations', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await userButton(page, 'FLEET_MANAGER').click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
  const result = await new AxeBuilder({ page }).include('header.bar').analyze();
  const blocking = result.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious');
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
});

test('WW-166: Ctrl-click on Account or an area link opens a new tab and leaves the current page alone', async ({ page, context }) => {
  await signInAs(page, 'FLEET_MANAGER');
  const here = page.url();

  await page.getByTestId('who').click();
  const [accountTab] = await Promise.all([
    context.waitForEvent('page'),
    page.getByRole('link', { name: 'Account' }).click({ modifiers: ['ControlOrMeta'] }),
  ]);
  await accountTab.waitForLoadState();
  expect(new URL(accountTab.url()).pathname).toBe('/app/account');
  expect(page.url()).toBe(here);
  await accountTab.close();

  await openAccount(page);
  const [areaTab] = await Promise.all([
    context.waitForEvent('page'),
    page.getByRole('navigation', { name: 'Primary' }).getByRole('link', { name: 'Fleet' }).click({ modifiers: ['ControlOrMeta'] }),
  ]);
  await areaTab.waitForLoadState();
  expect(new URL(areaTab.url()).pathname).toBe('/app/fleet');
  await expect(page).toHaveURL(/\/app\/account$/);
});

// WW-166 AC3: the narrowest phones and the 520 px breakpoint, with a name and email far longer than the demo personas'. Only
// /api/v1/me is rewritten (presentation data); everything else comes from the real stack.
const LONG_NAME = 'Maria Bernardete Albuquerque Vasconcelos Figueiredo';
const LONG_EMAIL = 'maria.bernardete.albuquerque.vasconcelos@departamento-de-operacoes.example.test';
for (const width of [320, 330, 520]) {
  test.describe(`WW-166 AC3: at ${width} px with a long name`, () => {
    test.use({ viewport: { width, height: 740 } });

    test('the bar does not wrap or scroll sideways, and the open menu stays on screen', async ({ page }) => {
      await page.route('**/api/v1/me', async (route) => {
        const response = await route.fetch();
        const me = await response.json();
        await route.fulfill({ response, json: { ...me, name: LONG_NAME, email: LONG_EMAIL } });
      });
      await signIn(page, PERSONAS.FLEET_MANAGER.username, env.password);
      const who = page.getByTestId('who');
      await expect(who).toHaveText(LONG_NAME);

      const brand = page.locator('header.bar > strong');
      const user = page.getByRole('button', { name: new RegExp(LONG_NAME) });
      const [b, u] = await Promise.all([brand.boundingBox(), user.boundingBox()]);
      // One line each: the name is cut with an ellipsis, not wrapped.
      const lineHeight = await who.evaluate((el) => parseFloat(getComputedStyle(el).lineHeight) || el.getBoundingClientRect().height);
      expect((await who.boundingBox())!.height).toBeLessThanOrEqual(lineHeight + 1);
      expect(u!.x + u!.width).toBeLessThanOrEqual(width);
      expect(Math.abs(b!.y + b!.height / 2 - (u!.y + u!.height / 2))).toBeLessThan(b!.height);
      expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);

      await user.click();
      const menu = page.locator('#user-menu-panel');
      const m = await menu.boundingBox();
      expect(m!.x).toBeGreaterThanOrEqual(0);
      expect(m!.x + m!.width).toBeLessThanOrEqual(width);
    });
  });
}
