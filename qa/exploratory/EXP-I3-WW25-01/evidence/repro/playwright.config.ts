import { defineConfig } from '@playwright/test';
export default defineConfig({
  testDir: '.',
  testMatch: /.*\.spec\.ts/,
  outputDir: './test-results',
  workers: 1,
  timeout: 90_000,
  reporter: [['list'], ['json', { outputFile: './results.json' }]],
  use: { baseURL: 'http://localhost:3040', trace: 'off', screenshot: 'on', headless: true },
});
