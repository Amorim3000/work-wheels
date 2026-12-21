import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { dbSql, signInAs } from "./support/app";
// REQ_WW-30 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

const panel = (page: Page) => page.getByRole("region", { name: "Bookings" });

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-label="Bookings"]')
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  expect(result.violations).toEqual([]);
}

test("employee sees bookings panel within SLO8 screen budget and passes axe", async ({
  page,
}) => {
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");

  await expect(panel(page)).toBeVisible();
  await expect(
    panel(page).getByRole("heading", { name: "Book a vehicle" }),
  ).toBeVisible();
  await expect(
    panel(page).getByRole("button", { name: "Confirm booking" }),
  ).toBeVisible();

  await accessible(page);

  await page.setViewportSize({ width: 360, height: 800 });
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - window.innerWidth,
  );
  expect(overflow).toBeLessThanOrEqual(0);
});

test("employee can submit a booking form and see confirmation and table row", async ({
  page,
}) => {
  const hubId = "11111111-1111-1111-1111-111111111111";
  const bookingId = "22222222-2222-2222-2222-222222222222";
  const createdBooking = {
    id: bookingId,
    status: "CONFIRMED",
    hubId,
    destinationHubId: null,
    type: "ELECTRIC_BIKE",
    vehicle: {
      id: "33333333-3333-3333-3333-333333333333",
      identifier: "WW-E2E-01",
    },
    start: "2026-12-14T10:00:00Z",
    end: "2026-12-14T10:30:00Z",
    version: 0,
  };
  let booked = false;

  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/bookings", (route) => {
    if (route.request().method() === "POST") {
      booked = true;
      return route.fulfill({ status: 201, json: createdBooking });
    }
    return route.fulfill({
      json: booked
        ? { items: [createdBooking], total: 1 }
        : { items: [], total: 0 },
    });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");

  await expect(panel(page).getByLabel("Hub")).toHaveValue(hubId);
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  await expect(panel(page).getByRole("status")).toContainText(
    "Booking confirmed on WW-E2E-01 (CONFIRMED).",
  );
  await expect(
    panel(page).getByRole("cell", { name: "WW-E2E-01" }),
  ).toBeVisible();
  await accessible(page);
});

test("employee books a real seeded vehicle through the full stack", async ({
  page,
}) => {
  await signInAs(page, "EMPLOYEE");
  const meResponse = await page.request.get("/api/v1/me");
  expect(meResponse.ok(), await meResponse.text()).toBeTruthy();
  const me = (await meResponse.json()) as {
    organization: { departmentId: string };
  };
  expect(me.organization.departmentId).toMatch(
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i,
  );
  // The legacy demo identity is seeded into a department before the synthetic fleet and starts at quota 0.
  // Give this isolated stack one booking slot so this journey exercises a real reservation.
  dbSql(
    `UPDATE department SET quota = 1 WHERE id = '${me.organization.departmentId}'`,
  );
  await page.goto("/app/employee");

  const hubsResponse = await page.request.get("/api/v1/hubs");
  expect(hubsResponse.ok(), await hubsResponse.text()).toBeTruthy();
  const hubs = (await hubsResponse.json()) as { id: string; name: string }[];
  expect(hubs.length).toBeGreaterThan(0);
  await panel(page).getByLabel("Hub").selectOption(hubs[0].id);
  await panel(page).getByLabel("Start (now or ISO-8601)").fill("now");
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  await expect(panel(page).getByRole("status")).toContainText(
    "Booking confirmed on",
    { timeout: 20_000 },
  );
  await expect(panel(page).getByRole("row")).toHaveCount(2);
});

test("employee sees the server refusal for a future start inside the five-minute minimum", async ({
  page,
}) => {
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");
  await expect(panel(page).getByLabel("Hub")).toBeEnabled();

  const tooSoon = new Date(Date.now() + 4 * 60_000).toISOString();
  await panel(page).getByLabel("Start (now or ISO-8601)").fill(tooSoon);
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  await expect(panel(page).getByRole("alert")).toContainText("start:");
  await expect(panel(page).getByRole("status")).toHaveCount(0);
});
