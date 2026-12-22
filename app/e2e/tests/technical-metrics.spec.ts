import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { signInAs, signOut } from './support/app';
// REQ_WW-117 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-117 (specs/WW-117-technical-metrics/contracts/technical-metrics-api.md). The E2E stack has no Prometheus (RQ8), so the
// real backend can only answer "unavailable"; the other states are shown by replacing the JSON in the browser, which checks
// the presentation only. Values are proved by promtool and the integration tests.
const panel = (page: Page) => page.getByRole('region', { name: 'Technical metrics' });

const metric = (status: string, value: number | null, unit: string, sampleCount: number | null, coverage: number | null) =>
  ({ status, value, unit, sampleCount, sampleCountEstimated: true, coverage });

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
  expect(result.violations).toEqual([]);
}

test('a fleet manager sees the platform, its health and no invented numbers without a metrics source', async ({ page }) => {
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');

  await expect(panel(page).getByText('Scope: Whole platform')).toBeVisible();
  await expect(panel(page).getByText(/^Platform health: (Up|Down|Unknown)$/)).toBeVisible();
  await expect(panel(page).getByRole('definition').filter({ hasText: /^Unavailable$/ })).toHaveCount(3);
  await expect(panel(page).getByText('metrics source not reachable')).toHaveCount(3);
  await expect(panel(page).getByRole('combobox', { name: /^Period/ })).toHaveValue('PT1H');
  await accessible(page);
});

test('a client manager sees no platform numbers or health while the organization scope is not approved', async ({ page }) => {
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client/metrics');

  await expect(panel(page).getByText('Scope: Your organization')).toBeVisible();
  await expect(panel(page).getByText('not collected per organization yet')).toHaveCount(3);
  await expect(panel(page).getByText(/Platform health/)).toHaveCount(0);
  await accessible(page);
});

test('changing the period asks once for it, and every state is said in words', async ({ page }) => {
  const asked: string[] = [];
  await page.route('**/api/v1/reporting/technical-metrics*', (route) => {
    const period = new URL(route.request().url()).searchParams.get('period')!;
    asked.push(period);
    return route.fulfill({
      json: {
        from: '2026-12-06T10:00:00Z', to: '2026-12-07T10:00:00Z', period, scope: { type: 'PLATFORM' }, platformHealth: 'DOWN',
        apiLatencyP95: metric('INSUFFICIENT_COVERAGE', null, 'ms', 2000, 0.89),
        errorRate: metric('AVAILABLE', 0, 'ratio', 2150, 0.99),
        telemetryLagP95: metric('INSUFFICIENT_SAMPLES', null, 'ms', 42, 0.97),
      },
    });
  });
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet');
  await expect(panel(page).getByText('data collected for only 89 % of the period')).toBeVisible();
  await expect(panel(page).getByText('too few samples: 42')).toBeVisible();
  await expect(panel(page).getByRole('definition').filter({ hasText: /^0 %$/ })).toBeVisible();
  await expect(panel(page).getByText('Platform health: Down')).toBeVisible();
  asked.length = 0;

  const period = panel(page).getByRole('combobox', { name: /^Period/ });
  await period.focus();
  await period.selectOption('PT24H');

  await expect(period).toBeFocused();
  await expect.poll(() => asked).toEqual(['PT24H']);
  await accessible(page);
  for (const width of [320, 360, 520]) {
    await page.setViewportSize({ width, height: 800 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  }
});

test('employees and technicians have no panel and are refused by the API', async ({ page }) => {
  for (const [role, area] of [['EMPLOYEE', '/app/employee'], ['TECHNICIAN', '/app/technician']] as const) {
    await signInAs(page, role);
    await page.goto(area);
    await expect(page.getByRole('main').getByRole('heading', { level: 1 })).toBeVisible();
    await expect(panel(page)).toHaveCount(0);
    // The browser session carries the cookie, so this is the same credential the page would use.
    const response = await page.request.get('/api/v1/reporting/technical-metrics');
    expect(response.status()).toBe(403);
    await signOut(page);
  }
});
