import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  use: { baseURL: process.env.E2E_BASE_URL || 'http://127.0.0.1:3000' },
  retries: 1,
  reporter: [['list'], ['junit', { outputFile: 'test-results/junit.xml' }]],
});
