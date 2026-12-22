import { expect, test } from '@playwright/test';
import { asBearer, personaSession, signInAs } from './support/app';
// REQ_WW-23 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-23: the client manager's rules-of-use screen through the real stack. Every value changed here is put back, because
// the e2e organizations are shared by the other specs of the run.
type Overview = {
  organizationId: string;
  rules: { maxDurationMinutes: number; minBatteryPercent: number; turnaroundMinutes: number; noShowMinutes: number; version: number };
  departments: { id: string; name: string; quota: { configuredQuota: number; allocatedVehicles: number } }[];
};

test('the client manager sees F, is refused F + 1, saves F and changes the maximum duration', async ({ page, browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const before: Overview = await (await request.get('/api/v1/rules-of-use', asBearer(client.token))).json();
  const general = before.departments[0];
  const f = general.quota.allocatedVehicles;

  try {
    await signInAs(page, 'CLIENT_MANAGER');
    await page.goto('/app/client/departments');
    await expect(page.getByText(`Your organization has ${f} allocated vehicles`)).toBeVisible();

    // BR2: F + 1 is refused with the reason, F is accepted.
    const quota = page.getByRole('form', { name: `Quota of ${general.name}` });
    await quota.getByRole('textbox').fill(String(f + 1));
    await quota.getByRole('button', { name: 'Save quota' }).click();
    await expect(quota.getByRole('alert')).toContainText(`${f} allocated vehicles. (QUOTA_ABOVE_ALLOCATION)`);
    await quota.getByRole('textbox').fill(String(f));
    await quota.getByRole('button', { name: 'Save quota' }).click();
    await expect(quota.getByRole('status')).toContainText(`is now ${f}`);

    // Every invalid rule is reported at once and the input is marked (the rules have their own page).
    await page.goto('/app/client/rules');
    const rules = page.getByRole('form', { name: 'Rules of use' });
    const battery = rules.getByLabel('Minimum battery (%)');
    await battery.fill('101');
    await rules.getByRole('button', { name: 'Save rules' }).click();
    await expect(rules.getByRole('alert')).toContainText('Minimum battery:');
    await expect(battery).toHaveAttribute('aria-invalid', 'true');
    await battery.fill(String(before.rules.minBatteryPercent));

    const duration = rules.getByLabel('Maximum booking duration (minutes)');
    const changed = before.rules.maxDurationMinutes === 90 ? 95 : 90;
    await duration.fill(String(changed));
    await rules.getByRole('button', { name: 'Save rules' }).click();
    await expect(rules.getByRole('status')).toContainText(`version ${before.rules.version + 1}`);
    const after: Overview = await (await request.get('/api/v1/rules-of-use', asBearer(client.token))).json();
    expect(after.rules.maxDurationMinutes).toBe(changed);
  } finally {
    // Put back what was changed, whatever failed above, and check it was put back.
    const now: Overview = await (await request.get('/api/v1/rules-of-use', asBearer(client.token))).json();
    const restore = await request.put(`/api/v1/organizations/${before.organizationId}/rules`, {
      ...asBearer(client.token),
      data: { ...before.rules, version: now.rules.version },
    });
    expect(restore.status(), await restore.text()).toBe(200);
    const quota = await request.put(`/api/v1/departments/${general.id}/quota`, { ...asBearer(client.token), data: { quota: general.quota.configuredQuota } });
    expect(quota.status(), await quota.text()).toBe(200);
    await client.context.close();
  }
});

test('rule capacity above the physical capacity is refused; another organization and other roles get nothing', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const employee = await personaSession(browser, 'EMPLOYEE');
  const mine: { id: string }[] = await (await request.get('/api/v1/organizations', asBearer(client.token))).json();
  const all: { id: string; kind: string }[] = await (await request.get('/api/v1/organizations', asBearer(fleet.token))).json();
  const other = all.find((o) => o.kind === 'CLIENT' && o.id !== mine[0].id)!;
  expect(other).toBeTruthy();

  // Hubs cannot be deleted, so the hub is the smallest possible (1 place) and its rule is cleared at the end; it adds
  // one place to the shared organization, as the WW-105 spec's hubs do.
  const tag = Date.now().toString(36);
  const created = await request.post('/api/v1/hubs', {
    ...asBearer(fleet.token),
    data: { organizationId: mine[0].id, name: `E2E rule ${tag}`, location: 'E2E', latitude: 40.6, longitude: -8.6, physicalCapacity: 1 },
  });
  expect(created.status(), await created.text()).toBe(201);
  const hub = (await created.json()) as { id: string };
  const rule = (value: number | null, token = client.token) =>
    request.put(`/api/v1/hubs/${hub.id}/rule-capacity`, { ...asBearer(token), data: { ruleCapacity: value } });

  const above = await rule(2);
  expect(above.status()).toBe(409);
  expect((await above.json()).code).toBe('RULE_CAPACITY_ABOVE_PHYSICAL');
  const set = await rule(1);
  expect(set.status(), await set.text()).toBe(200);
  expect((await set.json()).effectiveCapacity).toBe(1);
  expect((await rule(null)).status()).toBe(200);

  // Another organization's rules are not found; the fleet manager and an employee are refused by role, and the hub's
  // rule stays cleared. (Equality with a random id's answer is checked in rules-of-use.feature.)
  const foreign = await request.get(`/api/v1/organizations/${other.id}/rules`, asBearer(client.token));
  expect(foreign.status()).toBe(404);
  expect((await foreign.json()).code).toBe('ORGANIZATION_NOT_FOUND');
  expect((await request.get('/api/v1/rules-of-use', asBearer(employee.token))).status()).toBe(403);
  expect((await rule(1, fleet.token)).status()).toBe(403);
  const read = await request.get(`/api/v1/hubs/${hub.id}`, asBearer(fleet.token));
  expect((await read.json()).ruleCapacity).toBeNull();
  await client.context.close(); await fleet.context.close(); await employee.context.close();
});
