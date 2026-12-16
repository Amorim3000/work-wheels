import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signInAs } from "./support/app";

const panel = (page: Page) => page.getByRole("region", { name: "Trips" });
const hubId = "11111111-1111-1111-1111-111111111111";
const tripId = "22222222-2222-2222-2222-222222222222";
const activeTrip = {
  id: tripId,
  bookingId: "33333333-3333-3333-3333-333333333333",
  status: "IN_PROGRESS",
  vehicleIdentifier: "WW-E2E-01",
  plannedEnd: "2026-12-16T20:00:00Z",
  returnBy: "2026-12-16T20:10:00Z",
  warnings: [
    { code: "END_APPROACHING", at: "2026-12-16T19:55:00Z", returnBy: null },
  ],
};
const bookingId = "33333333-3333-3333-3333-333333333333";

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-label="Trips"]')
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  expect(result.violations).toEqual([]);
}

test("employee confirms trip return accessibly and sees completion", async ({
  page,
}) => {
  let endRequests = 0;
  let completed = false;
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    completed
      ? route.fulfill({ status: 204 })
      : route.fulfill({ json: activeTrip }),
  );
  await page.route(`**/api/v1/trips/${tripId}/end`, (route) => {
    endRequests += 1;
    completed = true;
    return route.fulfill({
      json: { ...activeTrip, status: "COMPLETED", warnings: [] },
    });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");
  await expect(panel(page).getByText(/Your trip ends soon/)).toBeVisible();
  await accessible(page);

  await panel(page).getByRole("button", { name: "End trip" }).click();
  const dialog = panel(page).getByRole("alertdialog", { name: "End trip" });
  await expect(dialog.getByRole("button", { name: "Cancel" })).toBeFocused();
  await accessible(page);
  await dialog.getByRole("button", { name: "Cancel" }).click();
  expect(endRequests).toBe(0);

  await panel(page).getByRole("button", { name: "End trip" }).click();
  await panel(page)
    .getByRole("alertdialog", { name: "End trip" })
    .getByRole("button", { name: "Confirm return" })
    .click();
  await expect(panel(page).getByRole("status")).toContainText(
    "Trip completed. Your deposit release is being processed.",
  );
  expect(endRequests).toBe(1);
  await accessible(page);
});

test("employee can choose a nearby hub after the selected hub is full", async ({
  page,
}) => {
  const alternateHubId = "44444444-4444-4444-4444-444444444444";
  let endRequests = 0;
  let completed = false;
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({
      json: [
        { id: hubId, name: "Campus Hub" },
        { id: alternateHubId, name: "Library Hub" },
      ],
    }),
  );
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    completed
      ? route.fulfill({ status: 204 })
      : route.fulfill({ json: activeTrip }),
  );
  await page.route(`**/api/v1/trips/${tripId}/end`, (route) => {
    endRequests += 1;
    if (endRequests === 1) {
      return route.fulfill({
        status: 409,
        contentType: "application/problem+json",
        body: JSON.stringify({
          status: 409,
          code: "HUB_FULL",
          returnBy: "2026-12-16T20:25:00Z",
          extensionGrantedNow: true,
          alternatives: [
            {
              hubId: alternateHubId,
              name: "Library Hub",
              freePlaces: 1,
              distanceMeters: 300,
            },
          ],
        }),
      });
    }
    completed = true;
    return route.fulfill({
      json: { ...activeTrip, status: "COMPLETED", warnings: [] },
    });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");
  await panel(page).getByRole("button", { name: "End trip" }).click();
  await panel(page)
    .getByRole("alertdialog")
    .getByRole("button", { name: "Confirm return" })
    .click();

  await expect(panel(page).getByRole("alert")).toContainText(
    "This hub is full.",
  );
  await panel(page)
    .getByRole("button", { name: /Library Hub/ })
    .click();
  await panel(page).getByRole("button", { name: "End trip" }).click();
  await expect(panel(page).getByRole("alertdialog")).toContainText(
    "Library Hub",
  );
  await panel(page)
    .getByRole("alertdialog")
    .getByRole("button", { name: "Confirm return" })
    .click();
  await expect(panel(page).getByRole("status")).toContainText(
    "Trip completed.",
  );
  expect(endRequests).toBe(2);
  await accessible(page);
});

test("employee retries pending and refused deposit messages before a booked trip starts", async ({
  page,
}) => {
  let attempts = 0;
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({
      json: {
        items: [
          {
            id: bookingId,
            status: "CONFIRMED",
            start: "2026-12-16T19:00:00Z",
            end: "2026-12-16T20:00:00Z",
            hubId,
            vehicle: { identifier: "WW-E2E-01" },
          },
        ],
        total: 1,
      },
    }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    route.fulfill({ status: 204 }),
  );
  await page.route(`**/api/v1/bookings/${bookingId}/trip`, (route) => {
    attempts += 1;
    if (attempts === 1 || attempts === 2) {
      const code = attempts === 1 ? "PAYMENT_PENDING" : "PAYMENT_REFUSED";
      return route.fulfill({
        status: 409,
        contentType: "application/problem+json",
        body: JSON.stringify({ status: 409, code }),
      });
    }
    return route.fulfill({ json: { ...activeTrip, bookingId } });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");
  await panel(page).getByRole("button", { name: "Start trip" }).click();
  await expect(panel(page).getByRole("alert")).toHaveText(
    "Deposit status is still pending. Retry shortly.",
  );
  await accessible(page);
  await panel(page).getByRole("button", { name: "Start trip" }).click();
  await expect(panel(page).getByRole("alert")).toHaveText(
    "The deposit was refused. You can retry before the no-show deadline.",
  );
  await panel(page).getByRole("button", { name: "Start trip" }).click();
  await expect(panel(page).getByText(/Vehicle WW-E2E-01/)).toBeVisible();
  expect(attempts).toBe(3);
  await accessible(page);
});

test("employee starts immediate use with an idempotency key and sees the active trip", async ({
  page,
}) => {
  let observedKey: string | undefined;
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    route.fulfill({ status: 204 }),
  );
  await page.route("**/api/v1/trips", (route) => {
    observedKey = route.request().headers()["idempotency-key"];
    return route.fulfill({ json: activeTrip });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");
  await panel(page)
    .getByRole("button", { name: "Start immediate use" })
    .click();
  await expect(panel(page).getByText(/Vehicle WW-E2E-01/)).toBeVisible();
  expect(observedKey).toMatch(/^[0-9a-f-]{36}$/i);
  await accessible(page);
});
