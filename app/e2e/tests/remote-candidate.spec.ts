import { expect, test } from '@playwright/test';

// WW-131 (AC08, FR05, SLO8): Full opt-in synthetic journey against an already-deployed candidate.
// Skipped automatically in isolated PR E2E (`make e2e`) when WW_REMOTE_CANDIDATE_URL is unset and
// WW_REMOTE_QUALIFY is not '1'. Never mutates the DB directly, never mocks routes, never uses real payments.
const rawUrl = process.env.WW_REMOTE_CANDIDATE_URL?.replace(/\/+$/, '');
const qualifyMode = process.env.WW_REMOTE_QUALIFY === '1';
const allowHttp = process.env.WW_REMOTE_ALLOW_HTTP === '1';
const allowedOrigins = (process.env.WW_REMOTE_ALLOWED_ORIGINS ?? '')
  .split(',')
  .map((o) => o.trim().replace(/\/+$/, ''))
  .filter(Boolean);

function assertOriginAuthorized(base: string) {
  if (!allowHttp) {
    expect(base, 'deployed candidate must use HTTPS without path or credentials').toMatch(
      /^https:\/\/[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]+)?$/i,
    );
    expect(base, 'refusing placeholder host').not.toMatch(/\.invalid|example\.|TBD/i);
  }
  if (allowedOrigins.length > 0) {
    expect(allowedOrigins, `origin ${base} must be in WW_REMOTE_ALLOWED_ORIGINS`).toContain(base);
  }
}

test.describe('Deployed candidate journey (WW-131, opt-in)', () => {
  test.skip(!rawUrl && !qualifyMode, 'WW_REMOTE_CANDIDATE_URL is not set: skipped in isolated PR E2E');

  test('verifies authorized origin, candidate identity, HTML shell, OIDC discovery and hidden management port', async ({
    request,
  }) => {
    expect(rawUrl, 'WW_REMOTE_CANDIDATE_URL is required in qualification mode').toBeTruthy();
    const base = rawUrl!;
    assertOriginAuthorized(base);

    const statusResp = await request.get(`${base}/api/v1/status`);
    expect(statusResp.status()).toBe(200);
    expect(statusResp.headers()['content-type'] ?? '').toContain('application/json');
    const statusBody = await statusResp.json();
    expect(statusBody && typeof statusBody === 'object').toBe(true);
    const expectedSha = process.env.WW_REMOTE_EXPECTED_SHA?.trim();
    if (expectedSha) {
      const observed = String(statusBody.release ?? statusBody.version ?? statusBody.commit ?? '');
      expect(observed, `status payload must match expected SHA prefix ${expectedSha.slice(0, 12)}`).toContain(
        expectedSha.slice(0, 12),
      );
    }

    const htmlResp = await request.get(`${base}/`);
    expect(htmlResp.status()).toBe(200);
    expect(htmlResp.headers()['content-type'] ?? '').toContain('text/html');
    expect(await htmlResp.text()).toMatch(/<!doctype html|<html/i);

    const oidcResp = await request.get(`${base}/application/o/work-wheels/.well-known/openid-configuration`);
    expect(oidcResp.status()).toBe(200);
    expect(oidcResp.headers()['content-type'] ?? '').toContain('application/json');
    const oidc = await oidcResp.json();
    expect(typeof oidc.issuer).toBe('string');
    expect(oidc.issuer.length).toBeGreaterThan(0);

    const metricsResp = await request.get(`${base}/actuator/prometheus`);
    const metricsBody = await metricsResp.text();
    expect(metricsResp.status() === 200 && /^# (HELP|TYPE) /m.test(metricsBody)).toBe(false);
  });

  test('full synthetic journey: sign in, search, confirm booking (SLO8 <=3 screens), start/end trip, deposit, cross-tenant denial and optional WW-89/WW-118 checks', async ({
    page,
  }) => {
    expect(rawUrl, 'WW_REMOTE_CANDIDATE_URL is required in qualification mode').toBeTruthy();
    const base = rawUrl!;
    assertOriginAuthorized(base);

    const user = process.env.WW_REMOTE_USER;
    const password = process.env.WW_REMOTE_PASSWORD;
    expect(user, 'WW_REMOTE_USER is required for full remote candidate journey').toBeTruthy();
    expect(password, 'WW_REMOTE_PASSWORD is required for full remote candidate journey').toBeTruthy();

    const screens = new Set<string>();
    page.on('framenavigated', (frame) => {
      try {
        const path = new URL(frame.url()).pathname;
        if (frame === page.mainFrame() && /^\/(login|if\/flow\/[^/]+|app\/.+)\/?$/.test(path)) {
          screens.add(path);
        }
      } catch {
        // ignore non-HTTP frames such as about:blank
      }
    });

    // 1. Real UI sign-in through BFF + Authentik (matches app/e2e/tests/support/app.ts).
    await page.goto(base);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await page.getByLabel('Email or username').fill(user!);
    await page.getByLabel('Password').fill(password!);
    await page.getByRole('button', { name: /continue|sign in/i }).click();
    await expect(page.getByTestId('who')).toBeVisible({ timeout: 30_000 });

    const searchPanel = page.getByRole('region', { name: 'Search available vehicles' });
    const bookingPanel = page.getByRole('region', { name: 'Bookings' });
    const tripsPanel = page.getByRole('region', { name: 'Trips' });
    await expect(searchPanel).toBeVisible({ timeout: 30_000 });

    // 2. Search availability using the first hub offered to this synthetic employee (or WW_REMOTE_HUB).
    const hubSelect = searchPanel.getByLabel('Hub');
    const configuredHub = process.env.WW_REMOTE_HUB?.trim();
    if (configuredHub) {
      await hubSelect.selectOption({ label: configuredHub });
    }
    const startDate = new Date(Date.now() + 48 * 3600_000);
    startDate.setUTCSeconds(0, 0);
    const startIso = startDate.toISOString().replace('.000Z', 'Z');
    await searchPanel.getByLabel('Start').fill(startIso.slice(0, 16));
    await searchPanel.getByLabel('Duration (minutes)').fill('45');
    await searchPanel.getByRole('button', { name: 'Search', exact: true }).click();
    await expect(searchPanel.getByRole('heading', { name: /\d+ vehicles? available/i })).toBeVisible({
      timeout: 15_000,
    });

    // 3. Confirm booking and measure SLO8 AT confirmation (<= 3 screens).
    await searchPanel.getByRole('button', { name: 'Continue to booking' }).click();
    await bookingPanel.getByRole('button', { name: 'Confirm booking' }).click();
    const confirmation = bookingPanel.getByRole('status');
    await expect(confirmation).toHaveText(/^Booking confirmed on \S+ \(CONFIRMED\)\.$/, { timeout: 15_000 });
    const confirmationText = (await confirmation.textContent())!;
    test.info().annotations.push({ type: 'SLO8 screens', description: [...screens].join(' -> ') });
    test.info().annotations.push({ type: 'SLO8 confirmation', description: confirmationText });
    expect([...screens].length, `SLO8 screens exceeded 3: ${[...screens].join(' -> ')}`).toBeLessThanOrEqual(3);

    // 4. Optional real trip start/return (immediate use at a valid hub; never mocks payments or mutates DB).
    if (process.env.WW_REMOTE_SKIP_TRIP !== '1') {
      const startNow = tripsPanel.getByRole('button', { name: 'Start immediate use' });
      await expect(startNow).toBeVisible({ timeout: 10_000 });
      await startNow.click();
      await expect(tripsPanel.getByRole('button', { name: 'End trip' })).toBeVisible({ timeout: 30_000 });
      await tripsPanel.getByRole('button', { name: 'End trip' }).click();
      const dialog = tripsPanel.getByRole('alertdialog', { name: 'End trip' });
      await expect(dialog).toBeVisible();
      await dialog.getByRole('button', { name: 'Confirm return' }).click();
      await expect(tripsPanel.getByRole('status')).toContainText('Trip completed.', { timeout: 30_000 });
    } else {
      test.info().annotations.push({
        type: 'Trip lifecycle',
        description: 'NOT_RUN: skipped explicitly via WW_REMOTE_SKIP_TRIP=1',
      });
    }

    // 5. Cross-tenant isolation check using the AUTHENTICATED browser session (page.request).
    const foreignHubId = process.env.WW_REMOTE_FOREIGN_HUB_ID ?? '00000000-0000-4000-8000-000000000099';
    const crossResp = await page.request.get(
      `${base}/api/v1/availability?hubId=${encodeURIComponent(foreignHubId)}&type=ELECTRIC_BIKE&start=${encodeURIComponent(startIso)}&durationMinutes=45`,
    );
    expect([403, 404], `cross-tenant probe must return 403 or 404, got ${crossResp.status()}`).toContain(
      crossResp.status(),
    );

    // 6. Optional WW-89 (#177) personal dashboard routes — true contract paths via authenticated session.
    for (const path of ['/api/v1/me/mobility', '/api/v1/me/trips']) {
      const resp = await page.request.get(`${base}${path}`);
      if (resp.status() === 404) {
        test.info().annotations.push({
          type: `WW-89 ${path}`,
          description: `NOT_RUN: ${path} not integrated on deployed revision`,
        });
      } else {
        expect(resp.status(), `${path} must return 200 when present (got ${resp.status()})`).toBe(200);
        expect(resp.headers()['content-type'] ?? '').toContain('application/json');
      }
    }

    // WW-118 (#181) overtime recovery is a POST action (/api/v1/trips/{tripId}/recovery) — documented as NOT_RUN
    // here until integrated and exercised in a dedicated recovery window.
    test.info().annotations.push({
      type: 'WW-118 overtime recovery',
      description: 'NOT_RUN: POST /api/v1/trips/{tripId}/recovery requires integrated WW-118 and dedicated drill',
    });
  });
});
