import { defineConfig, devices } from '@playwright/test';
import { env } from './tests/support/env';

// Runs against the real stack (frontend, backend, Authentik, PostgreSQL, Mailpit): start it with `make up`.
export default defineConfig({
  testDir: './tests',
  fullyParallel: true,
  workers: process.env.CI ? 2 : 3,
  retries: 0,          // determinism: a flaky test is a bug to fix, not to retry
  // Whole-test budget only: every assertion and poll keeps its own short timeout, so a real hang still fails fast. Tests that
  // provision an account through the UI (sign in, invite, activate, then the scenario) took 15-23 s locally but 60 s or more on
  // a loaded CI runner, where Authentik is the bottleneck.
  timeout: 120_000,
  expect: { timeout: 10_000 },
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }], ['junit', { outputFile: 'test-results/junit.xml' }]],
  use: {
    baseURL: env.baseUrl,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off',
  },
  projects: [
    { name: 'chromium', testIgnore: /session-expiry\.spec\.ts/, use: { ...devices['Desktop Chrome'] } },
    // Restarts the backend with short session limits, so it runs alone, after every other test.
    { name: 'session-limits', testMatch: /session-expiry\.spec\.ts/, dependencies: ['chromium'], use: { ...devices['Desktop Chrome'] } },
  ],
});
