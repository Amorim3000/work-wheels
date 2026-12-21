import { expect, test } from '@playwright/test';
import { asBearer, personaSession, signInAs } from './support/app';
// REQ_WW-105 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-105 FR-020: the fleet manager's hub journey through the real stack, plus the read scope of a client manager (AC5).
test('the fleet manager registers a hub, sees refusals as alerts and changes its capacity', async ({ page }) => {
  const name = `E2E Hub ${Date.now().toString(36)}`;
  await signInAs(page, 'FLEET_MANAGER');
  await page.goto('/app/fleet/organizations');
  const form = page.getByRole('form', { name: 'Register a hub' });

  // Every invalid field is reported at once, in an alert, and the inputs are marked.
  await form.getByRole('button', { name: 'Register hub' }).click();
  const alert = form.getByRole('alert');
  await expect(alert).toContainText('Name:');
  await expect(alert).toContainText('Physical capacity:');
  await expect(form.getByLabel('Name')).toHaveAttribute('aria-invalid', 'true');

  await form.getByLabel('Organization').selectOption({ label: 'Hospital da Ria' });
  await form.getByLabel('Name').fill(name);
  await form.getByLabel('Location').fill('E2E car park');
  await form.getByLabel('Latitude').fill('40.6345');
  await form.getByLabel('Longitude').fill('-8.6502');
  await form.getByLabel('Physical capacity').fill('500');
  await form.getByRole('button', { name: 'Register hub' }).click();
  await expect(form.getByRole('status')).toContainText(name);

  const row = page.getByRole('row', { name: new RegExp(name) });
  await expect(row).toContainText('0 / 500');

  // An empty hub accepts any capacity of at least 1 that keeps the organization's places above its fleet (BR23).
  const change = page.getByRole('form', { name: `Change the capacity of ${name}` });
  await change.getByRole('textbox').fill('450');
  await change.getByRole('button', { name: 'Change capacity' }).click();
  await expect(change.getByRole('status')).toBeVisible();
  await expect(page.getByRole('row', { name: new RegExp(name) })).toContainText('0 / 450');

  // A name already used in the organization is refused with its code, case-insensitively.
  await form.getByLabel('Organization').selectOption({ label: 'Hospital da Ria' });
  await form.getByLabel('Name').fill(name.toUpperCase());
  await form.getByLabel('Location').fill('Elsewhere');
  await form.getByLabel('Latitude').fill('40.6');
  await form.getByLabel('Longitude').fill('-8.6');
  await form.getByLabel('Physical capacity').fill('5');
  await form.getByRole('button', { name: 'Register hub' }).click();
  await expect(form.getByRole('alert')).toContainText('HUB_NAME_TAKEN');
});

test('a client manager reads only the hubs of their organization and cannot change them', async ({ browser, request }) => {
  const client = await personaSession(browser, 'CLIENT_MANAGER');
  const fleet = await personaSession(browser, 'FLEET_MANAGER');
  const mine: { id: string; name: string }[] = await (await request.get('/api/v1/organizations', asBearer(client.token))).json();
  expect(mine).toHaveLength(1);
  const all: { id: string; name: string; kind: string }[] = await (await request.get('/api/v1/organizations', asBearer(fleet.token))).json();
  const other = all.find((o) => o.kind === 'CLIENT' && o.id !== mine[0].id)!;
  expect(other).toBeTruthy();
  // One hub in each organization, created here, so neither check below can pass on an empty list.
  const tag = Date.now().toString(36);
  const create = async (organizationId: string, name: string) => {
    const r = await request.post('/api/v1/hubs', { ...asBearer(fleet.token),
      data: { organizationId, name, location: 'E2E', latitude: 40.6, longitude: -8.6, physicalCapacity: 500 } });
    expect(r.status(), await r.text()).toBe(201);
    return (await r.json()) as { id: string; organizationId: string };
  };
  const ownHub = await create(mine[0].id, `E2E own ${tag}`);
  const foreignHub = await create(other.id, `E2E foreign ${tag}`);

  const listed: { id: string; organizationId: string }[] = await (await request.get('/api/v1/hubs', asBearer(client.token))).json();
  expect(listed.map((h) => h.id)).toContain(ownHub.id);
  expect(listed.map((h) => h.id)).not.toContain(foreignHub.id);
  expect(listed.every((h) => h.organizationId === mine[0].id)).toBe(true);
  expect((await request.get(`/api/v1/hubs/${foreignHub.id}`, asBearer(client.token))).status()).toBe(404);
  const write = await request.put(`/api/v1/hubs/${ownHub.id}/capacity`, { ...asBearer(client.token), data: { physicalCapacity: 99, version: 0 } });
  expect(write.status()).toBe(403);
  await client.context.close(); await fleet.context.close();
});
