import { expect, test, type APIRequestContext, type Browser, type Page, type Response } from '@playwright/test';
import { akShell, asBearer, bearerFor, dbSql, GOOD_PASSWORD, provisionAccount, signIn, uniqueEmail, type Account } from './support/app';
import { env, FLEET_MANAGER_ADMIN } from './support/env';
import { linkFromMail } from './support/mailpit';
// REQ_WW-85 REQ_WW-86 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-85 AC5, oracle row E8: whoever does not hold the password or the mailbox cannot tell a deactivated account from an address that
// never existed. Authentik gives these answers, so they are compared against the real one: the raw answer (status, header names, cookie
// names, body) and what the page shows.

const isActiveInAuthentik = (email: string) =>
  akShell(`from authentik.core.models import User\nprint(User.objects.get(email=${JSON.stringify(email)}).is_active)`).trim().split('\n').pop();

/** The real operation of WW-86: refused by Work Wheels at once and disabled in Authentik. */
async function deactivateEverywhere(request: APIRequestContext, person: Account) {
  const admin = asBearer(bearerFor(FLEET_MANAGER_ADMIN.username, env.password));
  const found = await (await request.get(`/api/v1/admin/accounts?query=${encodeURIComponent(person.email)}`, admin)).json();
  const done = await request.post(`/api/v1/admin/accounts/${found.items[0].subject}/deactivation`, admin);
  expect(done.ok(), await done.text()).toBe(true);
  await expect.poll(() => isActiveInAuthentik(person.email), { timeout: 60_000 }).toBe('False');
}

/** Deactivated in Work Wheels while Authentik still has the account enabled (the next retry is far away). */
function deactivateLocallyOnly(person: Account) {
  dbSql(`UPDATE account SET status = 'DEACTIVATED', deactivated_at = now(), idp_sync = 'PENDING', idp_attempts = 30, idp_last_attempt_at = now() WHERE email = '${person.email}'`);
}

/** Everything the visitor can observe, without what they typed themselves and without the minutes of a rate limit. */
async function observed(page: Page, response: Response, typed: string) {
  const neutral = (text: string) => text.replaceAll(typed, '<typed>').replace(/after \d+ minutes/g, 'after <n> minutes');
  const headers = await response.headersArray();
  return {
    status: response.status(),
    headers: [...new Set(headers.map((h) => h.name.toLowerCase()))].sort(),
    cookies: headers.filter((h) => h.name.toLowerCase() === 'set-cookie').map((h) => h.value.split('=')[0]).sort(),
    body: neutral(await response.text()),
    path: new URL(page.url()).pathname,
    screen: neutral(await page.locator('main').innerText()),
  };
}

/** Submits the form of the page; Authentik answers the POST with a redirect to the next challenge, which is the answer that counts. */
async function submit(page: Page, button: string | RegExp) {
  const answer = page.waitForResponse((r) => r.url().includes('/api/v3/flows/executor/') && r.status() !== 302
    && (r.request().method() === 'POST' || r.request().redirectedFrom()?.method() === 'POST'));
  await page.getByRole('button', { name: button }).click();
  const response = await answer;
  await expect(page.locator('main button[disabled]')).toHaveCount(0);
  return response;
}

async function wrongPassword(browser: Browser, address: string, attempts: number) {
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto('/if/flow/ww-authentication/');
  const answers = [];
  for (let i = 0; i < attempts; i++) {
    await page.getByLabel('Email or username').fill(address);
    await page.getByLabel('Password').fill('Definitely-not-1t');
    const response = await submit(page, 'Continue');
    await expect(page.getByRole('alert')).toBeVisible();
    answers.push(await observed(page, response, address));
  }
  await context.close();
  return answers;
}

async function recovery(browser: Browser, address: string, attempts: number) {
  const answers = [];
  for (let i = 0; i < attempts; i++) {
    const context = await browser.newContext();
    const page = await context.newPage();
    await page.goto('/if/flow/ww-recovery/');
    await page.getByLabel('Email or username').fill(address);
    const response = await submit(page, 'Send recovery email');
    await expect(page.getByRole('status').or(page.getByRole('alert'))).toBeVisible();
    answers.push(await observed(page, response, address));
    await context.close();
  }
  return answers;
}

test('a deactivated account and an unknown address get the same public answers', async ({ browser, request }) => {
  test.setTimeout(240_000);
  const [everywhere, locally] = await Promise.all(
    [0, 1].map(() => provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE')));
  await deactivateEverywhere(request, everywhere);
  deactivateLocallyOnly(locally);

  // Past both limits of the blueprint (five failed passwords, five recovery mails), so the limits cannot tell them apart either.
  const [unknown, ...deactivated] = await Promise.all([uniqueEmail('unknown'), everywhere.email, locally.email].map(async (address) => ({
    refused: await wrongPassword(browser, address, 6),
    sent: await recovery(browser, address, 6),
  })));
  expect(unknown.refused[0].body).toContain('Failed to authenticate.');
  expect(unknown.sent[0].body).toContain('ak-stage-email');
  expect(unknown.sent[5].body).toContain('Too many account verification attempts');
  for (const answers of deactivated) expect(answers).toEqual(unknown);

  // The premise: one of them really is disabled in Authentik and the other is not.
  expect(isActiveInAuthentik(everywhere.email)).toBe('False');
  expect(isActiveInAuthentik(locally.email)).toBe('True');
});

test('recovering the password never brings a deactivated account back', async ({ browser, request }) => {
  test.setTimeout(240_000);
  const person = await provisionAccount(browser, request, 'CLIENT_MANAGER', 'EMPLOYEE');
  await deactivateEverywhere(request, person);

  await recovery(browser, person.email, 1);
  const link = await linkFromMail(person.email, /password reset/i);
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(link);
  await page.getByRole('button', { name: 'Continue' }).click();
  const next = GOOD_PASSWORD();
  await page.getByLabel('Password', { exact: true }).fill(next);
  await page.getByLabel('Password (repeat)').fill(next);
  await page.getByRole('button', { name: 'Continue' }).click();
  // The mailbox owner may choose a password, but ends at the general message (or at the sign-in page) and signed out.
  await expect(page.getByRole('link', { name: 'Back to sign in' }).or(page.getByRole('button', { name: 'Sign in' }))).toBeVisible();
  expect((await page.request.get('/api/v1/me')).status()).toBe(401);
  await context.close();

  expect(isActiveInAuthentik(person.email)).toBe('False');
  const again = await browser.newContext();
  const retry = await again.newPage();
  await signIn(retry, person.email, next);
  await expect(retry.getByRole('alert')).toContainText('Failed to authenticate.');
  await expect(retry).toHaveURL(/\/if\/flow\//);
  await again.close();
});
