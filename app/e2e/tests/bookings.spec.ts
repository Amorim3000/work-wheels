import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signInAs } from "./support/app";

const panel = (page: Page) => page.getByRole("region", { name: "Bookings" });

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-label="Bookings"]')
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  expect(result.violations).toEqual([]);
}

test("employee sees the search-to-booking flow within SLO8 screen budget and passes axe", async ({
  page,
}) => {
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");

  await expect(panel(page)).toBeVisible();
  await expect(
    panel(page).getByRole("heading", { name: "Book a vehicle" }),
  ).toBeVisible();
  await expect(
    panel(page).getByRole("button", { name: "Check availability" }),
  ).toBeVisible();
  // One page, one form: search and booking never leave the employee screen (SLO8 <= 3 screens).
  expect(new URL(page.url()).pathname).toBe("/app/employee");

  await accessible(page);

  await page.setViewportSize({ width: 360, height: 800 });
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - window.innerWidth,
  );
  expect(overflow).toBeLessThanOrEqual(0);
});

test("employee searches, confirms and sees the confirmation and table row", async ({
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
  await page.route("**/api/v1/availability/options", (route) =>
    route.fulfill({
      json: {
        eligibleTypes: ["ELECTRIC_BIKE", "CARGO_BIKE"],
        maxDurationMinutes: 120,
        horizonDays: 30,
      },
    }),
  );
  await page.route("**/api/v1/availability?*", (route) =>
    route.fulfill({
      json: {
        hubId,
        type: "ELECTRIC_BIKE",
        start: "2026-12-14T10:00:00Z",
        end: "2026-12-14T10:30:00Z",
        evaluatedAt: "2026-12-14T09:00:00Z",
        vehicles: [
          {
            identifier: "WW-E2E-01",
            type: "ELECTRIC_BIKE",
            batteryPercent: 82,
            batteryUnknown: false,
            batteryObservedAt: "2026-12-14T08:59:55Z",
          },
          {
            identifier: "WW-E2E-02",
            type: "ELECTRIC_BIKE",
            batteryPercent: null,
            batteryUnknown: true,
            batteryObservedAt: null,
          },
        ],
        reason: null,
        alternatives: null,
      },
    }),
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
  await panel(page).getByRole("button", { name: "Check availability" }).click();

  const result = panel(page).getByRole("region", {
    name: "Availability result",
  });
  await expect(result).toContainText("2 vehicles available");
  await expect(result).toContainText("82% battery");
  await expect(result).toContainText("battery unknown");
  await expect(result).toContainText("not a reservation");

  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  await expect(panel(page).getByRole("status")).toContainText(
    "Booking confirmed on WW-E2E-01 (CONFIRMED).",
  );
  await expect(
    panel(page).getByRole("cell", { name: "WW-E2E-01" }),
  ).toBeVisible();
  await accessible(page);
});

test("empty search shows quota reason and repeats at the suggested time", async ({
  page,
}) => {
  const hubId = "11111111-1111-1111-1111-111111111111";
  const nextStart = "2026-12-14T11:10:00Z";
  let searches = 0;

  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/availability/options", (route) =>
    route.fulfill({
      json: {
        eligibleTypes: ["ELECTRIC_BIKE"],
        maxDurationMinutes: 120,
        horizonDays: 30,
      },
    }),
  );
  await page.route("**/api/v1/availability?*", (route) => {
    searches += 1;
    const empty = {
      hubId,
      type: "ELECTRIC_BIKE",
      start: "2026-12-14T10:30:00Z",
      end: "2026-12-14T11:00:00Z",
      evaluatedAt: "2026-12-14T09:00:00Z",
      vehicles: [],
      reason: "QUOTA_EXCEEDED",
      alternatives: {
        nextFreeStart: {
          start: nextStart,
          end: "2026-12-14T11:40:00Z",
          vehicleCount: 1,
        },
        otherHubs: [],
      },
    };
    if (searches === 1) return route.fulfill({ json: empty });
    return route.fulfill({
      json: {
        ...empty,
        start: nextStart,
        end: "2026-12-14T11:40:00Z",
        vehicles: [
          {
            identifier: "WW-E2E-10",
            type: "ELECTRIC_BIKE",
            batteryPercent: 55,
            batteryUnknown: false,
            batteryObservedAt: "2026-12-14T08:59:55Z",
          },
        ],
        reason: null,
        alternatives: null,
      },
    });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");

  await panel(page).getByRole("button", { name: "Check availability" }).click();
  await expect(panel(page)).toContainText(
    "Your department's quota is full for this interval.",
  );
  await panel(page)
    .getByRole("button", { name: /Try .* at this hub/ })
    .click();
  await expect(panel(page)).toContainText("WW-E2E-10");
  await accessible(page);
});
