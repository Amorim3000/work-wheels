import { expect, test } from '@playwright/test';
import { PERSONAS } from './support/env';
import { openAccount, signInAs, signOut } from './support/app';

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
  await openAccount(page);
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

test('when the backend session ends the next call returns the user to sign in', async ({ context, page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client/members'); // WW-302: the invitation form is on the Members page
  // The page's panels are still loading at this point. One of their reads answering 401 would end the session before the
  // form is used, so the cookie is removed only once they have all answered.
  await page.waitForLoadState('networkidle');
  await context.clearCookies({ name: 'ww_session' });
  // A real mutation from the page: it carries the CSRF token but no session, so the API answers 401 and the app ends the session.
  const form = page.getByRole('form', { name: 'Invite a user' });
  await form.getByLabel('Full name').fill('Nobody');
  await form.getByLabel('Email').fill('nobody@example.test');
  await page.getByRole('button', { name: 'Send invitation' }).click();
  await expect(page.getByText(/session has expired/i)).toBeVisible({ timeout: 30_000 });
  await expect(page).toHaveURL(/\/login$/);
});
