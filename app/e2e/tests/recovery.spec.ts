import { expect, test } from '@playwright/test';
import { akShell, GOOD_PASSWORD, provisionAccount, signIn } from './support/app';
import { linkFromMail } from './support/mailpit';

async function requestRecovery(page: import('@playwright/test').Page, email: string) {
  await page.goto('/login');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByRole('link', { name: 'Forgot your password?' }).click();
  await page.getByLabel('Email or username').fill(email);
  await page.getByRole('button', { name: 'Send recovery email' }).click();
  await expect(page.getByRole('status')).toContainText(/link is on its way/i);
}

/** Opens the emailed link; Authentik asks for one explicit confirmation before the new-password step. */
async function openLink(page: import('@playwright/test').Page, link: string) {
  await page.goto(link);
  await page.getByRole('button', { name: 'Continue' }).click();
}

/** A spent or expired token no longer restores the flow: the visitor is back at "who are you?" and can never reach the new-password step. */
async function expectLinkRefused(page: import('@playwright/test').Page) {
  await expect(page.getByLabel('Email or username')).toBeVisible();
  await expect(page.getByLabel('Password', { exact: true })).toHaveCount(0);
}

async function setPassword(page: import('@playwright/test').Page, password: string) {
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByLabel('Password (repeat)').fill(password);
  await page.getByRole('button', { name: 'Continue' }).click();
}

test('password recovery: email, new password, old one refused, new one accepted', async ({ browser, request, page }) => {
  const account = await provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE');
  await requestRecovery(page, account.email);
  const link = await linkFromMail(account.email, /password reset/i);

  const context = await browser.newContext();
  const reset = await context.newPage();
  await openLink(reset, link);
  const next = GOOD_PASSWORD();
  await setPassword(reset, 'short');
  await expect(reset.getByRole('alert').first()).toContainText(/at least 12 characters/i);
  await expect(reset.getByLabel('Password', { exact: true })).toHaveValue('');
  await setPassword(reset, next);
  await expect(reset.getByTestId('who')).toBeVisible({ timeout: 20_000 });
  await context.close();

  const oldCtx = await browser.newContext();
  const oldPage = await oldCtx.newPage();
  await signIn(oldPage, account.email, account.password);
  await expect(oldPage.getByRole('alert')).toBeVisible();
  await expect(oldPage.getByTestId('who')).toHaveCount(0);
  await oldCtx.close();

  const newCtx = await browser.newContext();
  const newPage = await newCtx.newPage();
  await signIn(newPage, account.email, next);
  await expect(newPage.getByTestId('who')).toHaveText(account.name);
  await newCtx.close();
});

test('a recovery link cannot be used twice', async ({ browser, request, page }) => {
  const account = await provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE');
  await requestRecovery(page, account.email);
  const link = await linkFromMail(account.email, /password reset/i);
  const first = await browser.newContext();
  const p1 = await first.newPage();
  await openLink(p1, link);
  await setPassword(p1, GOOD_PASSWORD());
  await expect(p1.getByTestId('who')).toBeVisible({ timeout: 20_000 });
  await first.close();

  const second = await browser.newContext();
  const p2 = await second.newPage();
  await p2.goto(link);
  await expectLinkRefused(p2);
  await second.close();
});

test('an expired recovery link is rejected', async ({ browser, request, page }) => {
  const account = await provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE');
  await requestRecovery(page, account.email);
  const link = await linkFromMail(account.email, /password reset/i);
  const key = new URL(link).searchParams.get('flow_token')!;
  akShell(`from authentik.flows.models import FlowToken\nfrom django.utils.timezone import now\nfrom datetime import timedelta\nFlowToken.objects.filter(key=${JSON.stringify(key)}).update(expires=now()-timedelta(minutes=1))`);
  const context = await browser.newContext();
  const p = await context.newPage();
  await p.goto(link);
  await expectLinkRefused(p);
  await context.close();
});

test('recovery does not reveal whether an account exists', async ({ page }) => {
  await requestRecovery(page, 'nobody.at.all@example.test');
});
