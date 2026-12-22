import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signInAs } from "./support/app";
// REQ_WW-89 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-89 "My mobility" (specs/WW-89-user-dashboard/spec.md). The API is stubbed with the spec's fixture so the page is checked
// on its own; the server rules are covered by MyMobilityIT. WW-302: the active trip and the next booking are on the
// Overview (/app/employee), the past trips and their charges on Trip history (/app/employee/history).
const panel = (page: Page) => page.getByRole("region", { name: "Overview" });
const historyPanel = (page: Page) =>
  page.getByRole("region", { name: "Trip history" });

const mobility = {
  activeTrip: {
    id: "a1111111-1111-1111-1111-111111111111",
    status: "OVERDUE",
    vehicleIdentifier: "WW-E2E-89",
    startHubId: "h1111111-1111-1111-1111-111111111111",
    startHubName: "Campus",
    actualStart: "2026-12-19T09:00:00Z",
    plannedEnd: "2026-12-19T09:30:00Z",
    returnBy: "2026-12-19T09:40:00Z",
    latestWarning: null,
  },
  upcoming: [
    {
      id: "b1111111-1111-1111-1111-111111111111",
      hubId: "h1111111-1111-1111-1111-111111111111",
      hubName: "Campus",
      vehicleType: "CARGO_BIKE",
      start: "2026-12-20T09:00:00Z",
      end: "2026-12-20T09:30:00Z",
    },
  ],
  history: {
    items: [
      {
        id: "c1111111-1111-1111-1111-111111111111",
        status: "RECOVERED",
        startHubName: "Campus",
        endHubName: null,
        actualStart: "2026-12-18T09:00:00Z",
        actualEnd: "2026-12-18T11:00:00Z",
        charges: [
          {
            kind: "OVERTIME_PAID",
            amountCents: 400,
            currency: "EUR",
            departmentName: "Logistics",
          },
          {
            kind: "DEPOSIT_KEPT",
            amountCents: 1000,
            currency: "EUR",
            departmentName: "Logistics",
          },
        ],
      },
      {
        id: "c2222222-2222-2222-2222-222222222222",
        status: "COMPLETED",
        startHubName: "Campus",
        endHubName: "Station",
        actualStart: "2026-12-17T09:00:00Z",
        actualEnd: "2026-12-17T09:25:00Z",
        charges: [],
      },
    ],
    nextCursor: "next-page",
  },
};

const older = {
  items: [
    {
      id: "c3333333-3333-3333-3333-333333333333",
      status: "COMPLETED",
      startHubName: "Station",
      endHubName: "Campus",
      actualStart: "2026-12-10T09:00:00Z",
      actualEnd: "2026-12-10T09:20:00Z",
      charges: [
        {
          kind: "DEPOSIT_CAPTURE_IN_PROGRESS",
          amountCents: 1000,
          currency: "EUR",
          departmentName: "Logistics",
        },
      ],
    },
  ],
  nextCursor: null,
};

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include("main")
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  expect(result.violations).toEqual([]);
}

for (const viewport of [
  { name: "phone", width: 360, height: 780 },
  { name: "desktop", width: 1280, height: 900 },
]) {
  test(`employee sees their trips and what they cost, ${viewport.name}`, async ({
    page,
  }) => {
    await page.setViewportSize({
      width: viewport.width,
      height: viewport.height,
    });
    await page.route("**/api/v1/me/mobility", (route) =>
      route.fulfill({ json: mobility }),
    );
    await page.route("**/api/v1/me/trips?cursor=next-page", (route) =>
      route.fulfill({ json: older }),
    );

    await signInAs(page, "EMPLOYEE");
    await page.goto("/app/employee");

    const region = panel(page);
    await expect(
      region.getByText("Overdue", { exact: false }).first(),
    ).toBeVisible();
    await expect(
      region.getByText(
        "Your return is overdue. Please return the vehicle now.",
      ),
    ).toBeVisible();
    await expect(
      region.getByRole("definition").filter({ hasText: "WW-E2E-89" }),
    ).toBeVisible();
    await expect(
      region.getByRole("region", { name: "Next booking" }),
    ).toContainText("Cargo bike");
    // The Overview shows the latest trips only; the full list is on Trip history.
    await expect(region.getByRole("table", { name: "Recent trips" })).toContainText(
      "Closed by the operator",
    );
    await accessible(page);

    await page.goto("/app/employee/history");
    const history = historyPanel(page);
    const past = history.getByRole("table", { name: "Past trips" });
    await expect(past).toContainText("Closed by the operator");
    await expect(past).toContainText(
      "Overtime €4.00, paid, billed to Logistics",
    );
    await expect(past).toContainText(
      "Deposit kept, €10.00, billed to Logistics",
    );
    await expect(past).toContainText("No charge");
    await expect(past).not.toContainText(/hold|release/i);
    await accessible(page);

    await history.getByRole("button", { name: "Load more trips" }).click();
    await expect(past).toContainText("Deposit capture in progress");
    await expect(
      history.getByRole("button", { name: "Load more trips" }),
    ).toHaveCount(0);
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - window.innerWidth,
    );
    expect(overflow).toBeLessThanOrEqual(0);
    await accessible(page);
  });
}

test("an employee without trips or bookings is pointed to booking", async ({
  page,
}) => {
  await page.route("**/api/v1/me/mobility", (route) =>
    route.fulfill({
      json: {
        activeTrip: null,
        upcoming: [],
        history: { items: [], nextCursor: null },
      },
    }),
  );

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee");

  await expect(
    panel(page).getByText("You have no trips or bookings yet."),
  ).toBeVisible();
  await expect(
    panel(page).getByRole("link", { name: "Book a vehicle" }),
  ).toHaveAttribute("href", "/app/employee/book");
  await panel(page).getByRole("link", { name: "Book a vehicle" }).click();
  await expect(page).toHaveURL(/\/app\/employee\/book$/);
  await expect(page.getByRole("form", { name: "Book a vehicle" })).toBeVisible();
  await accessible(page);
});
