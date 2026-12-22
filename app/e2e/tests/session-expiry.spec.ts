import { expect, test, type Page } from '@playwright/test';
import { akShell, restartBackendWith, signInAs } from './support/app';
import { PERSONAS } from './support/env';
// REQ_WW-85 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-85 AC6 in real time, against the real stack. The limits are shortened (30 minutes and 8 hours do not fit in a test); the mechanism is
// the production one. No test removes or edits a cookie: the session ends because the backend ends it.
test.describe.configure({ mode: 'serial' });
test.setTimeout(240_000);
test.afterAll(() => restartBackendWith());

const sessionCookie = async (page: Page) => (await page.context().cookies()).find((c) => c.name === 'ww_session')?.value;

// WW-302: the invitation form is on the organization's Members page. Opened before any idle wait, so the wait stays idle.
async function openMembers(page: Page) {
  await page.goto('/app/client/members');
  await expect(page.getByRole('form', { name: 'Invite a user' })).toBeVisible();
  await page.waitForLoadState('networkidle');
}

async function inviteFromThePage(page: Page) {
  const form = page.getByRole('form', { name: 'Invite a user' });
  await form.getByLabel('Full name').fill('Nobody');
  await form.getByLabel('Email').fill('nobody@example.test');
  await page.getByRole('button', { name: 'Send invitation' }).click();
}

async function expectAskedToSignIn(page: Page) {
  await expect(page.getByText(/session has expired/i)).toBeVisible({ timeout: 30_000 });
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByTestId('who')).toHaveCount(0);
}

test.describe('idle limit', () => {
  test.beforeAll(() => restartBackendWith({ WW_SESSION_TIMEOUT: '1m' }));

  test('an idle session ends by itself and the person signs in again', async ({ page }) => {
    await signInAs(page, 'CLIENT_MANAGER');
    await openMembers(page);
    const before = await sessionCookie(page);
    let calls = 0;
    page.on('request', (r) => { if (r.url().includes('/api/v1/')) calls += 1; });

    await page.waitForTimeout(75_000); // the only way to be idle: make no request for longer than the limit
    expect(calls, 'requests while idle').toBe(0);
    expect(await sessionCookie(page), 'the browser still holds its cookie').toBe(before);

    // A real mutation from the page, with the CSRF token it already had.
    await inviteFromThePage(page);
    await expectAskedToSignIn(page);

    // The Authentik session still lives, so signing in again is silent and gives another session.
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByTestId('who')).toHaveText(PERSONAS.CLIENT_MANAGER.name);
    expect(await sessionCookie(page)).not.toBe(before);
    await openMembers(page);

    // Once the Authentik session ended as well, the password is asked for.
    akShell(`from authentik.core.models import AuthenticatedSession\nAuthenticatedSession.objects.filter(user__username="${PERSONAS.CLIENT_MANAGER.username}").delete()`);
    await page.waitForTimeout(75_000);
    await inviteFromThePage(page);
    await expectAskedToSignIn(page);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByLabel('Email or username')).toBeVisible();
  });
});

test.describe('absolute limit', () => {
  test.beforeAll(() => restartBackendWith({ WW_SESSION_MAX_AGE: '40s' }));

  test('a busy session ends at its age limit', async ({ page }) => {
    await signInAs(page, 'CLIENT_MANAGER');
    await openMembers(page);
    const signedIn = Date.now();
    const answers: number[] = [];
    await expect.poll(async () => {
      answers.push((await page.request.get('/api/v1/me')).status());
      return answers.at(-1);
    }, { timeout: 60_000, intervals: [2_000] }).toBe(401);
    expect(Date.now() - signedIn).toBeGreaterThan(25_000);
    expect(answers.slice(0, -1).every((status) => status === 200), answers.join(' ')).toBe(true);
    expect(answers.length, 'calls that kept the session busy').toBeGreaterThan(8);

    await inviteFromThePage(page);
    await expectAskedToSignIn(page);
  });
});
