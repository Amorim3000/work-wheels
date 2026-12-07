import { Page, expect } from '@playwright/test';
import { readFileSync } from 'fs';
import { execFileSync } from 'child_process';
const PW = readFileSync('/tmp/claude-1000/s/611697570640/scratchpad/.pw', 'utf8').trim();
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
  return execFileSync('docker', ['compose', '-p', 'ww-qa79', '-f', 'app/compose.yml', '--env-file', 'app/.env',
    'exec', '-T', 'db', 'psql', '-U', 'workwheels', '-d', 'workwheels', '-v', 'ON_ERROR_STOP=1', '-At', '-c', "SET app.cross_organization = 'on'; " + q],
    { cwd: '/home/souofrancisco/Development/University/work-wheels/ww-qa-pr79', encoding: 'utf8' }).trim().split('\n').filter(l => l !== 'SET').join('\n');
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
