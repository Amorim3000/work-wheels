import { Page, expect } from '@playwright/test';
import { readFileSync } from 'fs';
import { execFileSync } from 'child_process';
// Parametrised after the recorded run (paths were machine-specific); logic unchanged.
// WW_DEMO_PASSWORD: demo password of the stack (app/.env); WW_CHECKOUT: checkout that started the stack; WW_COMPOSE_PROJECT: its Compose project.
const PW = process.env.WW_DEMO_PASSWORD ?? readFileSync(process.env.WW_DEMO_PASSWORD_FILE ?? '', 'utf8').trim();
const CHECKOUT = process.env.WW_CHECKOUT ?? process.cwd();
const PROJECT = process.env.WW_COMPOSE_PROJECT ?? 'ww-qa79';
// WW_ENV_FILE: env file of that stack, relative to WW_CHECKOUT (app/.env.e2e for a `make up ENV=e2e` stack). Added for the
// revalidation on the integrated revision; the default is the recorded run's.
const ENV_FILE = process.env.WW_ENV_FILE ?? 'app/.env';
export const HOSPITAL = 'c5a995de-49f9-4541-9e48-57186f68e851';
export async function signIn(page: Page, user: string) {
  await page.goto('/');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByLabel('Email or username').fill(user);
  await page.getByLabel('Password').fill(PW);
  await page.getByRole('button', { name: /continue|sign in/i }).click();
  await expect(page.getByTestId('who')).toBeVisible({ timeout: 30_000 });
}
export function sql(q: string): string {
  return execFileSync('docker', ['compose', '-p', PROJECT, '-f', 'app/compose.yml', '--env-file', ENV_FILE,
    'exec', '-T', 'db', 'psql', '-U', 'workwheels', '-d', 'workwheels', '-v', 'ON_ERROR_STOP=1', '-At', '-c', "SET app.cross_organization = 'on'; " + q],
    { cwd: CHECKOUT, encoding: 'utf8' }).trim().split('\n').filter(l => l !== 'SET').join('\n');
}
export function cleanup() {
  sql("DELETE FROM vehicle_attribute WHERE vehicle_id IN (SELECT id FROM vehicle WHERE identifier LIKE 'QA79R-%'); DELETE FROM vehicle WHERE identifier LIKE 'QA79R-%';");
}
export function insertVehicle(ident: string, state: string, org: string | null, active: boolean, model: string) {
  const o = org ? `'${org}'` : 'NULL';
  sql(`WITH v AS (INSERT INTO vehicle(id, identifier, type, state, organization_id, version, active) VALUES (gen_random_uuid(), '${ident}', 'ELECTRIC_BIKE', '${state}', ${o}, 0, ${active}) RETURNING id) INSERT INTO vehicle_attribute(vehicle_id, attribute_name, attribute_value) SELECT id, 'model', '${model}' FROM v;`);
}
import { BrowserContext, TestInfo } from '@playwright/test';
// Tracing starts only after sign-in so the password never lands in trace.zip.
export async function startTrace(ctx: BrowserContext) {
  await ctx.tracing.start({ screenshots: true, snapshots: true });
}
export async function stopTrace(ctx: BrowserContext, ti: TestInfo) {
  await ctx.tracing.stop({ path: ti.outputPath('trace.zip') });
}
export async function shot(page: Page, ti: TestInfo, name: string) {
  await page.screenshot({ path: ti.outputPath(name + '.png'), fullPage: true });
}
export async function note(ti: TestInfo, name: string, data: unknown) {
  const body = typeof data === 'string' ? data : JSON.stringify(data, null, 2);
  console.log(`[${ti.title} #${ti.repeatEachIndex}] ${name}: ${body}`);
  await ti.attach(name, { body, contentType: 'text/plain' });
}
