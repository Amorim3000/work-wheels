import { expect, test } from '@playwright/test';
import { akShell, dbSql, provisionAccount, signIn, signInAs } from './support/app';
import { PERSONAS } from './support/env';
// REQ_WW-85 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-85 AC5 (PO decision W85-Q9, option B). login.spec.ts covers the person Authentik already refuses; here the deactivation exists only in
// Work Wheels, so Authentik accepts the password and the backend has to refuse at the callback.
test('a person deactivated only in Work Wheels is refused although Authentik accepts the password', async ({ browser, request }) => {
  const person = await provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE');
  const earlier = await browser.newContext();
  const open = await earlier.newPage();
  await signIn(open, person.email, person.password);
  await expect(open.getByTestId('who')).toHaveText(person.name);

  // Synchronization pending, with the next attempt far away: the retry job must not disable the Authentik user during the test.
  dbSql(`UPDATE account SET status = 'DEACTIVATED', deactivated_at = now(), idp_sync = 'PENDING', idp_attempts = 30, idp_last_attempt_at = now() WHERE email = '${person.email}'`);

  // The open session has no authority from its next call.
  expect((await open.request.get('/api/v1/me')).status()).toBe(403);
  expect((await open.request.get('/api/v1/demo/employee')).status()).toBe(403);
  await earlier.close();

  const context = await browser.newContext();
  const page = await context.newPage();
  await signIn(page, person.email, person.password);

  await expect(page).toHaveURL(/\/login\?error$/);
  await expect(page.getByRole('alert')).toContainText(/could not sign you in/i);
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
  await expect(page.getByTestId('who')).toHaveCount(0);
  expect((await context.cookies()).filter((c) => c.name === 'ww_session')).toEqual([]);
  expect((await page.request.get('/api/v1/me')).status()).toBe(401);

  // The Authentik session ended as well: the next sign-in asks who it is, so another person can use this browser.
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByLabel('Email or username')).toBeVisible();
  await signInAs(page, 'CLIENT_MANAGER');
  await expect(page.getByTestId('who')).toHaveText(PERSONAS.CLIENT_MANAGER.name);
  await context.close();

  // The premise of the test: Authentik would still have let this person in.
  expect(akShell(`from authentik.core.models import User\nprint("ACTIVE=" + str(User.objects.get(email="${person.email}").is_active))`)).toContain('ACTIVE=True');
});
