import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { asBearer, personaSession, signInAs } from "./support/app";

// WW-116 UI contract (specs/WW-116-maintenance-tickets/spec.md, US3; plan.md Frontend). The tickets are the Maintenance section of
// the Fleet area (/app/fleet/tickets), reached through the section navigation under the Fleet title, so the one-link-per-role
// primary navigation asserted by authorization.spec.ts is unchanged. Labels and roles below are the contract the screen implements.
const unique = () =>
  `E2E-TKT-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();

async function registerVehicle(
  request: any,
  token: string,
  identifier: string,
) {
  const response = await request.post("/api/v1/vehicles", {
    ...asBearer(token),
    data: { identifier, type: "ELECTRIC_BIKE", attributes: { model: "E2E" } },
  });
  expect(response.status(), await response.text()).toBe(201);
  return (await response.json()).id as string;
}

const panel = (page: Page) => page.getByRole("main");

async function openTicket(
  page: Page,
  vehicleId: string,
  fields: {
    priority: string;
    category: string;
    blocking: boolean;
    description: string;
  },
) {
  const form = panel(page).getByRole("form", { name: "Open a ticket" });
  await form.getByLabel("Vehicle").selectOption(vehicleId);
  await form.getByLabel("Kind").selectOption("REPAIR");
  await form.getByLabel("Priority").selectOption(fields.priority);
  await form.getByLabel("Fault category").selectOption(fields.category);
  await form.getByLabel("Blocking").setChecked(fields.blocking);
  await form.getByLabel("Description").fill(fields.description);
  await form.getByRole("button", { name: "Open ticket" }).click();
}

test("a fleet manager opens a ticket, sees it in the list with its deadline, and assigns a technician", async ({
  browser,
  page,
  request,
}) => {
  const manager = await personaSession(browser, "FLEET_MANAGER");
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");

  await openTicket(page, vehicleId, {
    priority: "P1",
    category: "BRAKES",
    blocking: true,
    description: "Rear brake squeals",
  });
  await expect(
    panel(page).getByRole("status").filter({ hasText: "Ticket opened" }),
  ).toBeVisible();

  const row = panel(page)
    .getByRole("table", { name: "Open tickets" })
    .getByRole("row")
    .filter({ hasText: identifier });
  await expect(row).toHaveCount(1);
  await expect(
    row.getByRole("cell", { name: "P1 Blocking", exact: true }),
  ).toBeVisible();
  await expect(
    row.getByRole("cell", { name: "Open", exact: true }),
  ).toBeVisible();
  await expect(row.locator("time")).toHaveAttribute(
    "datetime",
    /^\d{4}-\d{2}-\d{2}T/,
  );
  await expect(row.getByTestId("time-left")).toContainText(/3 h|4 h/);
  await expect(row.getByRole("cell", { name: /Repair/ })).toContainText(
    "Brakes",
  );

  // The picker shows the display name from Authentik (or the subject when it cannot be read).
  // Every row names its vehicle, so a screen reader can tell the pickers apart.
  await row
    .getByLabel(`Technician for ${identifier}`)
    .selectOption({ index: 1 });
  await row
    .getByRole("button", { name: `Assign technician to ${identifier}` })
    .click();
  await expect(row.getByRole("cell", { name: "Assigned" })).toBeVisible();
  await expect(row.locator(".assignee")).not.toBeEmpty();

  // A blocking ticket took the vehicle out of service; the API is the source of truth.
  const vehicles = await (
    await request.get("/api/v1/vehicles", asBearer(manager.token))
  ).json();
  expect(
    vehicles.find((v: { identifier: string }) => v.identifier === identifier)
      .state,
  ).toBe("MAINTENANCE");
  await manager.context.close();
});

test("a second ticket for the same vehicle and category shows the existing ticket instead of a duplicate", async ({
  browser,
  page,
  request,
}) => {
  const manager = await personaSession(browser, "FLEET_MANAGER");
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");

  await openTicket(page, vehicleId, {
    priority: "P2",
    category: "MOTOR",
    blocking: true,
    description: "Motor cuts out",
  });
  await expect(
    panel(page).getByRole("status").filter({ hasText: "Ticket opened" }),
  ).toBeVisible();
  await openTicket(page, vehicleId, {
    priority: "P3",
    category: "MOTOR",
    blocking: false,
    description: "Same fault again",
  });

  await expect(
    panel(page)
      .getByRole("status")
      .filter({ hasText: "already has an open ticket" }),
  ).toBeVisible();
  await expect(
    panel(page)
      .getByRole("table", { name: "Open tickets" })
      .getByRole("row")
      .filter({ hasText: identifier }),
  ).toHaveCount(1);
  await manager.context.close();
});

test("a stricter second request raises the existing ticket instead of adding one", async ({
  browser,
  page,
  request,
}) => {
  const manager = await personaSession(browser, "FLEET_MANAGER");
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");

  await openTicket(page, vehicleId, {
    priority: "P3",
    category: "BRAKES",
    blocking: false,
    description: "Brakes feel soft",
  });
  await expect(
    panel(page).getByRole("status").filter({ hasText: "Ticket opened" }),
  ).toBeVisible();
  const row = panel(page)
    .getByRole("table", { name: "Open tickets" })
    .getByRole("row")
    .filter({ hasText: identifier });
  await expect(
    row.getByRole("cell", { name: "P3", exact: true }),
  ).toBeVisible();

  await openTicket(page, vehicleId, {
    priority: "P1",
    category: "BRAKES",
    blocking: true,
    description: "Brakes failed completely",
  });

  await expect(
    panel(page).getByRole("status").filter({ hasText: "raised" }),
  ).toBeVisible();
  await expect(row).toHaveCount(1);
  await expect(
    row.getByRole("cell", { name: "P1 Blocking", exact: true }),
  ).toBeVisible();
  await expect(row.getByText("Blocking")).toBeVisible();
  const vehicles = await (
    await request.get("/api/v1/vehicles", asBearer(manager.token))
  ).json();
  expect(
    vehicles.find((v: { identifier: string }) => v.identifier === identifier)
      .state,
  ).toBe("MAINTENANCE");
  await manager.context.close();
});

test("Blocking follows the category again after the operator touched it, and after a ticket is saved (W116-F-25)", async ({
  browser,
  page,
  request,
}) => {
  const manager = await personaSession(browser, "FLEET_MANAGER");
  const vehicleId = await registerVehicle(request, manager.token, unique());
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  const form = panel(page).getByRole("form", { name: "Open a ticket" });
  const blocking = form.getByLabel("Blocking");
  await form.getByLabel("Vehicle").selectOption(vehicleId);

  // Cosmetic is not blocking by default; the operator ticks and unticks the box, then picks brakes: the fail-safe default returns.
  await form.getByLabel("Fault category").selectOption("COSMETIC_BODY");
  await expect(blocking).not.toBeChecked();
  await blocking.check();
  await blocking.uncheck();
  await form.getByLabel("Fault category").selectOption("BRAKES");
  await expect(blocking).toBeChecked();

  // A choice made for one category does not follow the operator to the next ticket.
  await blocking.uncheck();
  await form.getByLabel("Description").fill("Brake lever loose");
  await form.getByRole("button", { name: "Open ticket" }).click();
  await expect(
    panel(page).getByRole("status").filter({ hasText: "Ticket opened" }),
  ).toBeVisible();
  await expect(blocking).toBeChecked();
  await manager.context.close();
});

test("invalid input is explained next to the field and nothing is created", async ({
  browser,
  page,
  request,
}) => {
  const manager = await personaSession(browser, "FLEET_MANAGER");
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");

  await openTicket(page, vehicleId, {
    priority: "P1",
    category: "BRAKES",
    blocking: true,
    description: "   ",
  });

  await expect(
    panel(page)
      .getByRole("alert")
      .filter({ hasText: /description/i }),
  ).toBeVisible();
  await expect(
    panel(page)
      .getByRole("table", { name: "Open tickets" })
      .getByRole("row")
      .filter({ hasText: identifier }),
  ).toHaveCount(0);
  await manager.context.close();
});

test("when the fault categories cannot be loaded the form says so and cannot be submitted", async ({
  page,
}) => {
  await page.route("**/api/v1/tickets/categories", (r) =>
    r.fulfill({ status: 500, json: { code: "INTERNAL" } }),
  );
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  const form = panel(page).getByRole("form", { name: "Open a ticket" });
  await expect(
    form
      .getByRole("alert")
      .filter({ hasText: /categories could not be loaded/i }),
  ).toBeVisible();
  await expect(
    form.getByRole("button", { name: "Open ticket" }),
  ).toBeDisabled();
});

test("when the technicians cannot be loaded the list says why assigning is unavailable", async ({
  browser,
  page,
  request,
}) => {
  const manager = await personaSession(browser, "FLEET_MANAGER");
  const identifier = unique();
  const vehicleId = await registerVehicle(request, manager.token, identifier);
  const created = await request.post("/api/v1/tickets", {
    ...asBearer(manager.token),
    data: {
      vehicleId,
      kind: "REPAIR",
      priority: "P2",
      blocking: false,
      faultCategory: "MOTOR",
      description: "Noise",
    },
  });
  expect(created.status(), await created.text()).toBe(201);
  await page.route("**/api/v1/technicians", (r) =>
    r.fulfill({ status: 500, json: { code: "INTERNAL" } }),
  );
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  await expect(
    panel(page)
      .getByRole("alert")
      .filter({ hasText: /technicians could not be loaded/i }),
  ).toBeVisible();
  await manager.context.close();
});

test("an empty list says so instead of showing an empty table", async ({
  page,
}) => {
  await page.route("**/api/v1/tickets", (r) =>
    r.request().method() === "GET" ? r.fulfill({ json: [] }) : r.continue(),
  );
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  await expect(panel(page).getByText("No open tickets")).toBeVisible();
  await expect(
    panel(page).getByRole("table", { name: "Open tickets" }),
  ).toHaveCount(0);
});

test("a failing list is reported as an error, not shown as an empty list", async ({
  page,
}) => {
  await page.route("**/api/v1/tickets", (r) =>
    r.request().method() === "GET"
      ? r.fulfill({ status: 500, json: { code: "INTERNAL" } })
      : r.continue(),
  );
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  await expect(panel(page).getByRole("alert")).toBeVisible();
  await expect(panel(page).getByText("No open tickets")).toHaveCount(0);
});

test("a ticket near its deadline is highlighted with text, not colour alone", async ({
  page,
}) => {
  const now = Date.now();
  await page.route("**/api/v1/tickets", (r) =>
    r.request().method() === "GET"
      ? r.fulfill({
          json: [
            {
              id: "11111111-1111-1111-1111-111111111111",
              vehicleId: "22222222-2222-2222-2222-222222222222",
              vehicleIdentifier: "E2E-NEAR",
              kind: "REPAIR",
              priority: "P1",
              blocking: true,
              faultCategory: "BRAKES",
              description: "d",
              status: "OPEN",
              assignee: null,
              createdAt: new Date(now - 3 * 3600_000).toISOString(),
              deadline: new Date(now + 3000_000).toISOString(),
              timeLeftSeconds: 3000,
              nearDeadline: true,
              version: 0,
            },
          ],
        })
      : r.continue(),
  );
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  const row = panel(page).getByRole("row").filter({ hasText: "E2E-NEAR" });
  await expect(row.getByText("Near deadline")).toBeVisible();
});

test("the maintenance section has no critical or serious accessibility violations", async ({
  page,
}) => {
  await signInAs(page, "FLEET_MANAGER");
  await page.goto("/app/fleet/tickets");
  await expect(
    panel(page).getByRole("form", { name: "Open a ticket" }),
  ).toBeVisible();
  const result = await new AxeBuilder({ page }).include("main").analyze();
  const blocking = result.violations.filter(
    (v) => v.impact === "critical" || v.impact === "serious",
  );
  expect(blocking.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
});

test("employees and technicians cannot reach the maintenance section", async ({
  browser,
}) => {
  for (const role of ["EMPLOYEE", "TECHNICIAN"] as const) {
    const session = await personaSession(browser, role);
    await session.page.goto("/app/fleet/tickets");
    await expect(
      session.page.getByRole("heading", { name: "Access denied" }),
    ).toBeVisible();
    await expect(
      session.page.getByRole("form", { name: "Open a ticket" }),
    ).toHaveCount(0);
    await session.context.close();
  }
});

test("the Maintenance section is one click from the Fleet page and adds no primary navigation link", async ({
  page,
}) => {
  await signInAs(page, "FLEET_MANAGER");
  const primary = page.getByRole("navigation", { name: "Primary" });
  const sections = page.getByRole("navigation", {
    name: "Fleet operations sections",
  });
  await expect(primary.getByRole("link")).toHaveCount(1);
  await expect(
    sections.getByRole("link", { name: "Overview" }),
  ).toHaveAttribute("aria-current", "page");

  await sections.getByRole("link", { name: "Maintenance" }).click();
  await expect(page).toHaveURL(/\/app\/fleet\/tickets$/);
  await expect(
    panel(page).getByRole("form", { name: "Open a ticket" }),
  ).toBeVisible();
  await expect(
    sections.getByRole("link", { name: "Maintenance" }),
  ).toHaveAttribute("aria-current", "page");
  await expect(primary.getByRole("link")).toHaveCount(1);
  await expect(primary.getByRole("link", { name: "Fleet" })).toHaveAttribute(
    "aria-current",
    "page",
  );

  await sections.getByRole("link", { name: "Overview" }).click();
  await expect(page).toHaveURL(/\/app\/fleet$/);
  await expect(page.getByRole("form", { name: "Open a ticket" })).toHaveCount(
    0,
  );
});
