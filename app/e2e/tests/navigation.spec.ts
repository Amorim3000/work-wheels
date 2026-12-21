import { expect, test } from '@playwright/test';
import { signInAs } from './support/app';

// WW-302: every area is a set of pages with real addresses: deep links, refresh, back and forward work, an unknown page
// says so, and another role's pages stay closed.
test('employee pages are real routes: deep link, refresh, back and forward', async ({ page }) => {
  await signInAs(page, 'EMPLOYEE');
  await page.goto('/app/employee/trips');
  const title = page.getByRole('main').getByRole('heading', { level: 1 });
  await expect(title).toHaveText('Trips');
  await expect(page).toHaveTitle(/^Trips · My mobility/);
  await page.reload();
  await expect(title).toHaveText('Trips');

  const menu = page.getByRole('navigation', { name: 'My mobility sections' });
  await menu.getByRole('link', { name: 'Book a vehicle' }).click();
  await expect(page).toHaveURL(/\/app\/employee\/book$/);
  await expect(title).toHaveText('Book a vehicle');
  await expect(title).toBeFocused();
  await expect(menu.getByRole('link', { name: 'Book a vehicle' })).toHaveAttribute('aria-current', 'page');

  await page.goBack();
  await expect(page).toHaveURL(/\/app\/employee\/trips$/);
  await expect(title).toHaveText('Trips');
  await page.goForward();
  await expect(title).toHaveText('Book a vehicle');

  await page.goto('/app/employee/nope');
  await expect(page.getByRole('heading', { name: 'Page not found' })).toBeVisible();

  await page.goto('/app/fleet/vehicles');
  await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();
});

test('on a phone the sections are one picker that moves between real routes', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client');
  const picker = page.getByRole('combobox', { name: 'Section' });
  await expect(picker.locator('option')).toHaveText([
    'Overview',
    'Departments & quotas',
    'Members',
    'Rules of use',
    'Vehicles',
    'Service metrics',
  ]);
  await picker.selectOption({ label: 'Members' });
  await expect(page).toHaveURL(/\/app\/client\/members$/);
  await page.goBack();
  await expect(page).toHaveURL(/\/app\/client$/);
  await expect(picker.locator('option:checked')).toHaveText('Overview');
});
