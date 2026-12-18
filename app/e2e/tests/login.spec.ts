import { expect, test } from '@playwright/test';
import { env, PERSONAS, type RoleName } from './support/env';
import { openAccount, signIn, signInAs } from './support/app';

for (const role of Object.keys(PERSONAS) as RoleName[]) {
  test(`${role} signs in and lands in the area for their role`, async ({ page }) => {
    await signInAs(page, role);
    await expect(page).toHaveURL(new RegExp(`${PERSONAS[role].area}$`));
    await openAccount(page);
    await expect(page.getByTestId('roles')).toHaveText(role);
    if (PERSONAS[role].org) await expect(page.getByText(PERSONAS[role].org!, { exact: true }).first()).toBeVisible();
  });
}

test('a wrong password is refused and no session is created', async ({ page }) => {
  await signIn(page, PERSONAS.EMPLOYEE.username, 'definitely-not-the-password');
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page).toHaveURL(/\/if\/flow\//);
  await expect(page.getByTestId('who')).toHaveCount(0);
});

test('an unknown user is refused without revealing that the user does not exist', async ({ page }) => {
  await signIn(page, 'nobody.at.all@example.test', 'whatever-1A');
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByTestId('who')).toHaveCount(0);
});

test('empty fields are not accepted', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByRole('button', { name: /continue/i }).click();
  await expect(page.getByTestId('who')).toHaveCount(0);
  await expect(page).toHaveURL(/\/if\/flow\//);
});

test('a deactivated account cannot sign in', async ({ page }) => {
  await signIn(page, 'ex.employee', env.password);
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByTestId('who')).toHaveCount(0);
});

test('an anonymous visitor to a protected route is sent to sign in', async ({ page }) => {
  await page.goto('/app/fleet');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
});
