import fs from 'node:fs';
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

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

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

    const observedRelease = String(statusBody.release ?? '').trim();
    const expectedSha = process.env.WW_REMOTE_EXPECTED_SHA?.trim();
    if (expectedSha) {
      expect(expectedSha, 'WW_REMOTE_EXPECTED_SHA must be at least 12 hex characters').toMatch(/^[0-9a-f]{12,40}$/i);
      const expectedPrefix = expectedSha.slice(0, 12).toLowerCase();
      expect(observedRelease.toLowerCase(), `GET /api/v1/status release must match ${expectedPrefix}`).toBe(
        expectedPrefix,
      );
    }

    const deployedJsonPath = process.env.WW_REMOTE_DEPLOYED_JSON?.trim();
    if (deployedJsonPath) {
      const deployed = JSON.parse(fs.readFileSync(deployedJsonPath, 'utf-8'));
      const deployedSha = String(deployed.source_sha ?? '').trim();
      expect(deployedSha, 'deployed.json must carry a 40-hex source_sha').toMatch(/^[0-9a-f]{40}$/i);
      if (expectedSha) {
        expect(deployedSha.toLowerCase(), 'deployed.json source_sha must match WW_REMOTE_EXPECTED_SHA').toMatch(
          new RegExp(`^${expectedSha.toLowerCase()}`),
        );
      }
      expect(observedRelease.toLowerCase(), 'GET /api/v1/status release must match deployed.json source_sha').toBe(
        deployedSha.slice(0, 12).toLowerCase(),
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

  test('full synthetic journey: sign in, search, confirm booking (SLO8 <=3 screens), start/end trip, real cross-tenant denial and WW-89 mobility check', async ({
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
        // SLO8 counted as WW-30 FR-020 (RQ-24): from the first authenticated view; the identity-provider sign-in is
        // not counted (WW-302, approved by the author 2026-12-21, pending QA confirmation in PR #197).
        if (frame === page.mainFrame() && /^\/app\/.+?\/?$/.test(path)) {
          screens.add(path.replace(/\/+$/, ''));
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

    // WW-302: one booking form (/app/employee/book); availability is its secondary check; trips are their own page.
    await page.getByRole('link', { name: 'Book a vehicle' }).first().click();
    const bookingPanel = page.getByRole('form', { name: 'Book a vehicle' });
    const searchPanel = page.getByRole('region', { name: 'Availability' });
    const tripsPanel = page.getByRole('region', { name: 'Trips' });
    await expect(bookingPanel).toBeVisible({ timeout: 30_000 });

    // 2. Search availability using the first hub offered to this synthetic employee (or WW_REMOTE_HUB).
    const hubSelect = bookingPanel.getByLabel('Hub');
    const ownHubIds = await hubSelect.locator('option').evaluateAll((opts) =>
      opts.map((o) => (o as HTMLOptionElement).value.trim()).filter(Boolean),
    );
    const configuredHub = process.env.WW_REMOTE_HUB?.trim();
    if (configuredHub) {
      await hubSelect.selectOption({ label: configuredHub });
    }
    const startDate = new Date(Date.now() + 48 * 3600_000);
    startDate.setUTCSeconds(0, 0);
    const startIso = startDate.toISOString().replace('.000Z', 'Z');
    const pad = (n: number) => String(n).padStart(2, '0');
    await bookingPanel.getByRole('radio', { name: 'Scheduled' }).check();
    await bookingPanel
      .getByRole('textbox', { name: /^Date/ })
      .fill(`${pad(startDate.getDate())}/${pad(startDate.getMonth() + 1)}/${startDate.getFullYear()}`);
    await bookingPanel.getByRole('textbox', { name: /^Time/ }).fill(`${pad(startDate.getHours())}:${pad(startDate.getMinutes())}`);
    await bookingPanel.getByLabel('Duration (minutes)').fill('45');
    await bookingPanel.getByRole('button', { name: 'Check availability' }).click();
    await expect(searchPanel.getByRole('heading', { name: /\d+ vehicles? available/i })).toBeVisible({
      timeout: 15_000,
    });

    // 3. Confirm booking and measure SLO8 AT confirmation (<= 3 screens).
    await bookingPanel.getByRole('button', { name: 'Confirm booking' }).click();
    const confirmation = page.getByRole('status').filter({ hasText: 'Booking confirmed' });
    await expect(confirmation).toHaveText(/^Booking confirmed on \S+ \(CONFIRMED\)\.$/, { timeout: 15_000 });
    const confirmationText = (await confirmation.textContent())!;
    test.info().annotations.push({ type: 'SLO8 screens', description: [...screens].join(' -> ') });
    test.info().annotations.push({ type: 'SLO8 confirmation', description: confirmationText });
    expect([...screens].length, `SLO8 screens exceeded 3: ${[...screens].join(' -> ')}`).toBeLessThanOrEqual(3);

    // 4. Optional real trip start/return (immediate use at a valid hub; never mocks payments or mutates DB).
    if (process.env.WW_REMOTE_SKIP_TRIP !== '1') {
      await page.getByRole('link', { name: 'Trips', exact: true }).click();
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
    // Never falls back to a fabricated UUID (a 404 for a non-existent id does not prove tenant isolation).
    const foreignHubId = process.env.WW_REMOTE_FOREIGN_HUB_ID?.trim();
    if (!foreignHubId) {
      test.info().annotations.push({
        type: 'Cross-tenant isolation',
        description:
          'NOT_RUN: WW_REMOTE_FOREIGN_HUB_ID is not set (provide a real hub UUID belonging to another organization)',
      });
    } else {
      expect(foreignHubId, 'WW_REMOTE_FOREIGN_HUB_ID must be a real UUID').toMatch(UUID_RE);
      expect(ownHubIds, 'WW_REMOTE_FOREIGN_HUB_ID must belong to another organization, not the signed-in user').not.toContain(
        foreignHubId,
      );
      const crossResp = await page.request.get(
        `${base}/api/v1/availability?hubId=${encodeURIComponent(foreignHubId)}&type=ELECTRIC_BIKE&start=${encodeURIComponent(startIso)}&durationMinutes=45`,
      );
      expect([403, 404], `cross-tenant probe must return 403 or 404, got ${crossResp.status()}`).toContain(
        crossResp.status(),
      );
      test.info().annotations.push({
        type: 'Cross-tenant isolation',
        description: `PASS: real foreign hub ${foreignHubId} denied with HTTP ${crossResp.status()}`,
      });
    }

    // 6. WW-89 personal mobility dashboard (merged on main): GET /api/v1/me/mobility returns history: { items, nextCursor }.
    const mobilityResp = await page.request.get(`${base}/api/v1/me/mobility`);
    expect(mobilityResp.status(), `/api/v1/me/mobility must return 200 (got ${mobilityResp.status()})`).toBe(200);
    expect(mobilityResp.headers()['content-type'] ?? '').toContain('application/json');
    const mobilityBody = await mobilityResp.json();
    expect(mobilityBody.history && typeof mobilityBody.history === 'object').toBe(true);
    expect(Array.isArray(mobilityBody.history.items)).toBe(true);
    const nextCursor = mobilityBody.history.nextCursor;
    if (typeof nextCursor === 'string' && nextCursor.length > 0) {
      const nextResp = await page.request.get(
        `${base}/api/v1/me/trips?cursor=${encodeURIComponent(nextCursor)}`,
      );
      expect(nextResp.status(), `/api/v1/me/trips with nextCursor must return 200 (got ${nextResp.status()})`).toBe(200);
      expect(nextResp.headers()['content-type'] ?? '').toContain('application/json');
    }

    // WW-118 overtime recovery (POST /api/v1/trips/{tripId}/recovery) is an operator recovery action tested in a
    // dedicated staging drill rather than inside the employee booking journey.
    test.info().annotations.push({
      type: 'WW-118 overtime recovery',
      description: 'NOT_RUN: operator POST /api/v1/trips/{tripId}/recovery is exercised in a dedicated staging drill',
    });
  });
});
