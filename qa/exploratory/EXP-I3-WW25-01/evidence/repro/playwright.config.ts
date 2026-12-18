import { defineConfig } from '@playwright/test';
// WW_BASE_URL: frontend of the stack under test (revalidation); the default is the recorded run's ww-qa79 stack.
export default defineConfig({
  testDir: '.',
  testMatch: /.*\.spec\.ts/,
  outputDir: './test-results',
  workers: 1,
  timeout: 90_000,
  reporter: [['list'], ['json', { outputFile: './results.json' }]],
  use: { baseURL: process.env.WW_BASE_URL ?? 'http://localhost:3040', trace: 'off', screenshot: 'on', headless: true },
});
