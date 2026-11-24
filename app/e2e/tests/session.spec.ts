import { expect, test } from '@playwright/test';
import { env, PERSONAS } from './support/env';
import { signInAs, signOut } from './support/app';

test('a page refresh keeps the authenticated session', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.reload();
  await expect(page.getByTestId('who')).toHaveText(PERSONAS.FLEET_MANAGER.name);
  await expect(page).toHaveURL(/\/app\/fleet$/);
});

test('sign out ends the application and the Authentik session', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  await signOut(page);
  await expect(page).toHaveURL(/\/login$/);
  // Protected routes are closed, and the Authentik session cookie no longer silently signs us back in.
  await page.goto('/app/employee');
  await expect(page).toHaveURL(/\/login$/);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByLabel('Email or username')).toBeVisible();
});

test('the back button after sign out does not reveal authenticated content', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  await signOut(page);
  await page.goBack();
  await expect(page.getByTestId('who')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
});

test('signing in with a different account after sign out shows that account', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  await signOut(page);
  await signInAs(page, 'TECHNICIAN');
  await expect(page.getByTestId('roles')).toHaveText('TECHNICIAN');
});

test('signing out in one tab signs out the other tab', async ({ context, page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  const second = await context.newPage();
  await second.goto('/app/client');
  await expect(second.getByTestId('who')).toHaveText(PERSONAS.CLIENT_MANAGER.name);
  await signOut(page);
  await expect(second.getByRole('button', { name: 'Sign in' })).toBeVisible();
});

test('a new tab of a signed-in browser resumes the session without asking again', async ({ context, page }) => {
  await signInAs(page, 'TECHNICIAN');
  const second = await context.newPage();
  await second.goto('/');
  await expect(second.getByTestId('who')).toHaveText(PERSONAS.TECHNICIAN.name);
});

test('the access token is renewed silently before it expires and the user stays signed in', async ({ page }) => {
  await page.clock.install();
  await signInAs(page, 'EMPLOYEE');
  const renewed = page.waitForRequest((r) => r.url().includes('/application/o/authorize/') && r.url().includes('prompt=none'));
  await page.clock.fastForward('14:00');
  await renewed;
  await expect(page.getByTestId('who')).toHaveText(PERSONAS.EMPLOYEE.name);
  // The next API call still works with the renewed token.
  await page.getByRole('link', { name: 'My mobility' }).click();
  await expect(page.getByRole('region', { name: 'Available vehicles' })).toBeVisible();
});

test('when the Authentik session is gone the app ends the session instead of renewing', async ({ context, page }) => {
  await page.clock.install();
  await signInAs(page, 'EMPLOYEE');
  await context.clearCookies({ domain: new URL(env.baseUrl).hostname });
  await page.clock.fastForward('14:00');
  await expect(page.getByText(/session has expired/i)).toBeVisible({ timeout: 30_000 });
  await expect(page).toHaveURL(/\/login$/);
});
