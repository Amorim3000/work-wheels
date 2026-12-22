import { expect, test } from '@playwright/test';
import { asBearer, bearerFor, filterList, personaSession, signInAs } from './support/app';
import { env } from './support/env';
// REQ_WW-22 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-22: the client manager's departments and members through the real stack (Authentik, BFF, RLS). The member list shows
// the subject when an account has no profile name yet (no profile is filled at provisioning; see the handoff).
test('a client manager creates a department, sees a duplicate refused and moves an employee into it', async ({ page, browser, request }) => {
  const name = `E2E Dept ${Date.now().toString(36)}`;
  await signInAs(page, 'CLIENT_MANAGER');
  await page.goto('/app/client/departments');

  const create = page.getByRole('form', { name: 'Create a department' });
  await create.getByLabel('New department').fill(`  ${name}  `);
  await create.getByRole('button', { name: 'Create' }).click();
  await expect(create.getByRole('status')).toContainText(name);
  await expect(page.getByRole('region', { name: 'Departments' }).getByRole('listitem').filter({ hasText: name })).toHaveCount(1);

  // Case and surrounding spaces do not make a new name (DEC-14).
  await create.getByLabel('New department').fill(name.toUpperCase());
  await create.getByRole('button', { name: 'Create' }).click();
  await expect(create.getByRole('alert')).toHaveText('A department with this name already exists.');

  // Move Marta (an employee of the same organization) into the new department, through the Members page.
  const employee = await personaSession(browser, 'EMPLOYEE');
  const me = await (await request.get('/api/v1/me', asBearer(employee.token))).json();
  // WW-302: the members are paged; the filter also matches the account id, whether or not the name could be read.
  await page.goto('/app/client/members');
  await filterList(page, 'Filter by name or e-mail', me.subject);
  const placement = page.getByRole('form', { name: new RegExp(`^Placement of (Marta Oliveira|${me.subject})$`) });
  await placement.getByLabel('Department').selectOption({ label: name });
  await placement.getByRole('button', { name: 'Save' }).click();
  await expect(placement.getByRole('status')).toHaveText('Saved.');

  const manager = await personaSession(browser, 'CLIENT_MANAGER');
  const member = await (await request.get(`/api/v1/memberships/${me.subject}`, asBearer(manager.token))).json();
  expect(member.departmentName).toBe(name);
  expect(member.roles).toEqual(['EMPLOYEE']);

  // Another organization's client manager sees neither the department nor Marta (AC5).
  const sofia = bearerFor('sofia.lima', env.password);
  const theirs = await (await request.get('/api/v1/departments', asBearer(sofia))).text();
  expect(theirs).not.toContain(name);
  const read = await request.get(`/api/v1/memberships/${me.subject}`, asBearer(sofia));
  expect(read.status()).toBe(404);
  expect((await read.json()).code).toBe('MEMBER_NOT_FOUND');

  // Put Marta back in her seeded department, so the other suites keep their fixtures.
  const departments: { id: string; name: string }[] = await (await request.get('/api/v1/departments', asBearer(manager.token))).json();
  const rehabilitation = departments.find((d) => d.name === 'Rehabilitation')!;
  const back = await request.put(`/api/v1/memberships/${me.subject}`, {
    ...asBearer(manager.token),
    data: { departmentId: rehabilitation.id, roles: ['EMPLOYEE'] },
  });
  expect(back.status()).toBe(200);
});

test('only a client manager reaches the department routes', async ({ browser, request }) => {
  for (const role of ['EMPLOYEE', 'FLEET_MANAGER', 'TECHNICIAN', 'ADMIN'] as const) {
    const session = await personaSession(browser, role);
    const response = await request.get('/api/v1/departments', asBearer(session.token));
    expect(response.status(), role).toBe(403);
    expect((await response.json()).code).toBe('ACCESS_DENIED');
  }
});
