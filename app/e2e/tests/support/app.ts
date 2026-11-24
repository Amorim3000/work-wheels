import { expect, type APIRequestContext, type Browser, type Page } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { env, PERSONAS, type RoleName } from './env';
import { linkFromMail } from './mailpit';

export const GOOD_PASSWORD = () => `Aa1-${randomBytes(9).toString('hex')}`;
export const uniqueEmail = (tag = 'user') => `e2e-${tag}-${randomBytes(4).toString('hex')}@example.test`;

/** Signs in through the real UI (Work Wheels pages -> Authentik flow executor -> OIDC callback). */
export async function signIn(page: Page, identifier: string, password: string) {
  await page.goto('/');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByLabel('Email or username').fill(identifier);
  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: /continue|sign in/i }).click();
}

export async function signInAs(page: Page, role: RoleName) {
  await signIn(page, PERSONAS[role].username, env.password);
  await expect(page.getByTestId('who')).toHaveText(PERSONAS[role].name);
}

export async function signOut(page: Page) {
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
}

/** The Bearer token the SPA is currently using, observed on its own API traffic (never stored by the SPA). */
export async function bearerOf(page: Page): Promise<string> {
  const request = await page.waitForRequest((r) => r.url().includes('/api/v1/') && !!r.headers().authorization, { timeout: 15_000 }).catch(() => null);
  if (request) return request.headers().authorization!.replace('Bearer ', '');
  const [req] = await Promise.all([
    page.waitForRequest((r) => r.url().includes('/api/v1/me')),
    page.reload(),
  ]);
  return req.headers().authorization!.replace('Bearer ', '');
}

export const asBearer = (token: string) => ({ headers: { Authorization: `Bearer ${token}` } });

/** Opens a fresh browser context signed in as a persona and returns its page and bearer token. */
export async function personaSession(browser: Browser, role: RoleName) {
  const context = await browser.newContext();
  const page = await context.newPage();
  const seen = page.waitForRequest((r) => r.url().includes('/api/v1/me') && !!r.headers().authorization);
  await signInAs(page, role);
  const token = (await seen).headers().authorization!.replace('Bearer ', '');
  return { context, page, token };
}

export interface Account { email: string; password: string; name: string; role: RoleName; organizationId?: string }

/** Invites through the API as the given inviter persona, then activates the account through the real UI and mailbox. */
export async function provisionAccount(browser: Browser, request: APIRequestContext, inviter: RoleName, role: RoleName, organizationId?: string): Promise<Account> {
  const session = await personaSession(browser, inviter);
  const email = uniqueEmail(role.toLowerCase());
  const name = `E2E ${role} ${email.slice(4, 12)}`;
  const response = await request.post('/api/v1/invitations', { ...asBearer(session.token), data: { email, name, role, organizationId } });
  expect(response.status(), await response.text()).toBe(201);
  await session.context.close();
  const password = GOOD_PASSWORD();
  await activate(browser, email, password);
  return { email, password, name, role, organizationId };
}

export async function activate(browser: Browser, email: string, password: string) {
  const link = await linkFromMail(email, /activate your work wheels account/i);
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(link);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByLabel('Password (repeat)').fill(password);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByTestId('who')).toBeVisible({ timeout: 20_000 });
  await context.close();
}

/** Test-only manipulation of Authentik state that has no public API (flow token expiry). */
export function akShell(code: string) {
  return execFileSync('docker', ['compose', '-f', env.composeFile, 'exec', '-T', 'authentik-server', 'ak', 'shell', '-c', code], { encoding: 'utf8' });
}

export async function akApi(request: APIRequestContext, method: 'get' | 'patch', path: string, data?: unknown) {
  return request[method](`${env.authentik}${path}`, { headers: { Authorization: `Bearer ${env.akToken}` }, data });
}
