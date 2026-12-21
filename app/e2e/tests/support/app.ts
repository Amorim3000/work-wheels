import { expect, type APIRequestContext, type Browser, type Page } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { resolve } from 'node:path';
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

/** WW-302: long lists are paged in the browser; a test finds its row by typing it in the list's filter, as a person would. */
export async function filterList(page: Page, label: 'Filter by identifier' | 'Filter by vehicle' | 'Filter by name or e-mail', text: string) {
  await page.getByRole('main').getByLabel(label).fill(text);
}

/** The account details are their own page, opened from the person's name in the bar. */
export async function openAccount(page: Page) {
  await page.getByTestId('who').click();
  await page.getByRole('link', { name: 'Account', exact: true }).click(); // not the admin's "Accounts" page
  await expect(page).toHaveURL(/\/app\/account$/);
}

/**
 * The app shows the sign-in page as soon as it submits the sign-out form, while the real sign-out (backend session, then the
 * Authentik end-session and invalidation flow, then /login) is still under way. Returning at that point let the next navigation
 * cancel it, so the first user was still signed in. Wait for the round trip to end at /login.
 */
export async function signOut(page: Page) {
  await page.getByTestId('who').click();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await page.waitForURL(/\/login$/);
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
}

/**
 * A Bearer access token for machine access (the API accepts it next to the browser session cookie). The browser never holds one
 * (BFF, ADR 0014), so tests mint it exactly as the Xray and k6 tooling does: scripts/authentik_token.py against the real Authentik.
 */
export function bearerFor(username: string, password: string): string {
  return execFileSync('python3', ['-I', resolve(__dirname, '../../../scripts/authentik_token.py'), '--base', env.baseUrl, '--user', username], {
    encoding: 'utf8', env: { ...process.env, WW_PASSWORD: password, WW_OIDC_CLIENT_SECRET: env.oidcSecret },
  }).trim();
}

export const asBearer = (token: string) => ({ headers: { Authorization: `Bearer ${token}` } });

/** Opens a fresh browser context signed in (cookie session) as a persona, plus a separately minted bearer token for direct API calls. */
export async function personaSession(browser: Browser, role: RoleName) {
  const context = await browser.newContext();
  const page = await context.newPage();
  await signInAs(page, role);
  const token = bearerFor(PERSONAS[role].username, env.password);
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

const composeWith = (extra: Record<string, string>, ...args: string[]) => {
  const target = [...(env.composeProject ? ['-p', env.composeProject] : []), ...(env.envFile ? ['--env-file', env.envFile] : [])];
  return execFileSync('docker', ['compose', ...target, '-f', env.composeFile, ...args], { encoding: 'utf8', timeout: 180_000, env: { ...process.env, ...extra } });
};
const compose = (...args: string[]) => composeWith({}, ...args);

/**
 * Recreates the backend with these session limits and waits until it is healthy; without limits it goes back to the configured ones.
 * Every open session ends, so only the `session-limits` project, which runs alone after all other tests, may call it, and only on
 * a disposable stack: an interrupted run would leave the short limits behind.
 */
export function restartBackendWith(limits: { WW_SESSION_TIMEOUT?: string; WW_SESSION_MAX_AGE?: string } = {}) {
  if (!env.composeProject?.endsWith('-e2e')) throw new Error('The expiry tests recreate the backend: run them with `make e2e`');
  composeWith(limits, '--profile', 'app', 'up', '-d', '--no-deps', '--no-build', '--force-recreate', '--wait', 'backend');
}

/** Test-only manipulation of Authentik state that has no public API (flow token expiry, users without a membership). The
 * backend's service account is deliberately least-privilege, so tests never borrow it for administration. */
export function akShell(code: string) {
  return compose('exec', '-T', 'authentik-server', 'ak', 'shell', '-c', code);
}

/** Test-only SQL against the Work Wheels database (e.g. to age an invitation). */
export function dbSql(sql: string) {
  return compose('exec', '-T', 'db', 'psql', '-U', 'workwheels', '-d', 'workwheels', '-v', 'ON_ERROR_STOP=1', '-c', sql);
}

export function createAuthentikUser(username: string, password: string, groups: string[] = []) {
  const j = JSON.stringify;
  // Authentik 2026.11 stores passwords in a PasswordDevice; User.set_password() now raises.
  akShell(`from authentik.core.models import User, Group\nfrom authentik.stages.password.models import PasswordDevice\nu = User.objects.create(username=${j(username)}, name=${j(username)}, email=${j(username)})\nPasswordDevice.set_password(u, ${j(password)})\nfor g in ${j(groups)}: u.ak_groups.add(Group.objects.get(name=g))`);
}
