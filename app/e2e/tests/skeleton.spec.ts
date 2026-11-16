import { test, expect } from '@playwright/test';

test('walking skeleton identifies its current status', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Work Wheels' })).toBeVisible();
  await expect(page.getByText(/walking skeleton/i)).toBeVisible();
});
