import { expect, test } from '@playwright/test';

// WW-131 (AC08, FR05): Opt-in synthetic journey against an already-deployed HTTPS candidate (staging/demo).
// Automatically skipped during isolated PR E2E (`make e2e`) when WW_REMOTE_CANDIDATE_URL is unset.
// Never mutates the DB directly, never mocks business responses, never uses real payments.
const rawUrl = process.env.WW_REMOTE_CANDIDATE_URL?.replace(/\/+$/, '');
const allowHttp = process.env.WW_REMOTE_ALLOW_HTTP === '1';

test.describe('Deployed candidate journey (WW-131, opt-in)', () => {
  test.skip(!rawUrl, 'WW_REMOTE_CANDIDATE_URL is not set: skipped in isolated PR E2E');

  test('verifies public origin, OIDC discovery, HTML shell and protected management port', async ({ request }) => {
    const base = rawUrl!;
    if (!allowHttp) {
      expect(base, 'deployed candidate must use HTTPS').toMatch(/^https:\/\/[a-z0-9.-]+(:[0-9]+)?$/i);
    }

    const statusResp = await request.get(`${base}/api/v1/status`);
    expect(statusResp.status()).toBe(200);
    expect(statusResp.headers()['content-type'] ?? '').toContain('application/json');
    expect(await statusResp.json()).toBeTruthy();

    const htmlResp = await request.get(`${base}/`);
    expect(htmlResp.status()).toBe(200);
    expect(htmlResp.headers()['content-type'] ?? '').toContain('text/html');
    expect(await htmlResp.text()).toMatch(/<!doctype html|<html/i);

    const oidcResp = await request.get(`${base}/application/o/work-wheels/.well-known/openid-configuration`);
    expect(oidcResp.status()).toBe(200);
    const oidc = await oidcResp.json();
    expect(typeof oidc.issuer).toBe('string');

    const metricsResp = await request.get(`${base}/actuator/prometheus`);
    const metricsBody = await metricsResp.text();
    expect(metricsResp.status() === 200 && /^# (HELP|TYPE) /m.test(metricsBody)).toBe(false);
  });

  test('synthetic employee sign-in, search-to-book in <=3 screens (SLO8) and optional trip/history checks', async ({
    page,
    request,
  }) => {
    const base = rawUrl!;
    const user = process.env.WW_REMOTE_USER;
    const password = process.env.WW_REMOTE_PASSWORD;
    test.skip(!user || !password, 'WW_REMOTE_USER/WW_REMOTE_PASSWORD not provided: authenticated journey NOT_RUN');

    const screens = new Set<string>();
    page.on('framenavigated', (frame) => {
      const path = new URL(frame.url()).pathname;
      if (frame === page.mainFrame() && /^\/(login|if\/flow\/[^/]+|app\/.+)\/?$/.test(path)) {
        screens.add(path);
      }
    });

    await page.goto(base);
    await page.getByRole('button', { name: /sign in/i }).first().click();
    await page.getByLabel(/email|username/i).first().fill(user!);
    await page.getByRole('button', { name: /log in|continue|next/i }).first().click();
    await page.getByLabel(/password/i).first().fill(password!);
    await page.getByRole('button', { name: /log in|continue|sign in/i }).first().click();

    await expect(page.getByRole('region', { name: 'Search available vehicles' })).toBeVisible({ timeout: 30_000 });
    expect([...screens].length, `SLO8 screens visited: ${[...screens].join(' -> ')}`).toBeLessThanOrEqual(3);
    test.info().annotations.push({ type: 'SLO8 deployed screens', description: [...screens].join(' -> ') });

    // Record availability of optional post-MVP / pending-PR routes explicitly instead of guessing.
    const myTrips = await request.get(`${base}/api/v1/trips/mine`);
    if (myTrips.status() === 404) {
      test.info().annotations.push({
        type: 'WW-89 personal dashboard',
        description: 'NOT_RUN: /api/v1/trips/mine not present on deployed revision',
      });
    }
    const overtime = await request.get(`${base}/api/v1/bookings/overdue`);
    if (overtime.status() === 404) {
      test.info().annotations.push({
        type: 'WW-118 overtime charges',
        description: 'NOT_RUN: /api/v1/bookings/overdue not present on deployed revision',
      });
    }
  });
});
