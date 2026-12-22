import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { asBearer, dbSql, personaSession, signInAs } from "./support/app";
// REQ_WW-87 REQ_WW-88 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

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
    {
      code: "END_APPROACHING",
      at: "2026-12-16T19:55:00Z",
      returnBy: "2026-12-16T20:10:00Z",
    },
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
  await page.goto("/app/employee/trips");
  // The first warning shows the planned end, not the end of the grace (Q88-1).
  const plannedEnd = await page.evaluate(
    (instant) =>
      new Intl.DateTimeFormat(undefined, {
        hour: "2-digit",
        minute: "2-digit",
        hourCycle: "h23", // WW-302: times read hh:mm, 24-hour, as everywhere else in the app
      }).format(new Date(instant)),
    activeTrip.plannedEnd,
  );
  await expect(
    panel(page).getByText(`Your trip ends soon, at ${plannedEnd}.`),
  ).toBeVisible();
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
  await page.goto("/app/employee/trips");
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
  await page.goto("/app/employee/trips");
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
  const observedKeys: string[] = [];
  const answers = ["PAYMENT_PENDING", "PAYMENT_REFUSED"];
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
    observedKeys.push(route.request().headers()["idempotency-key"]);
    const code = answers.shift();
    if (code)
      return route.fulfill({
        status: 409,
        contentType: "application/problem+json",
        body: JSON.stringify({ status: 409, code }),
      });
    return route.fulfill({ json: activeTrip });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/trips");
  const startNow = panel(page).getByRole("button", {
    name: "Start immediate use",
  });
  await startNow.click();
  await expect(panel(page).getByRole("alert")).toContainText("still pending");
  await startNow.click();
  await expect(panel(page).getByRole("alert")).toContainText("was refused");
  await startNow.click();
  await expect(panel(page).getByText(/Vehicle WW-E2E-01/)).toBeVisible();
  // D-03: pending and refused both keep the booking, so all three attempts reuse one key.
  expect(observedKeys).toHaveLength(3);
  expect(observedKeys[0]).toMatch(/^[0-9a-f-]{36}$/i);
  expect(observedKeys[1]).toBe(observedKeys[0]);
  expect(observedKeys[2]).toBe(observedKeys[0]);
  await accessible(page);
});

// Nothing is mocked here: browser, API, database and the Stripe client against the stand-in provider.
test("employee uses a vehicle now and returns it to another hub", async ({
  page,
  browser,
  request,
}) => {
  test.setTimeout(180_000);
  const tag = Date.now().toString(36);
  const fleet = await personaSession(browser, "FLEET_MANAGER");
  const organizations: { id: string; name: string }[] = await (
    await request.get("/api/v1/organizations", asBearer(fleet.token))
  ).json();
  const hospital = organizations.find((o) => o.name === "Hospital da Ria")!.id;
  const hub = async (name: string) => {
    const response = await request.post("/api/v1/hubs", {
      ...asBearer(fleet.token),
      data: {
        organizationId: hospital,
        name,
        location: "E2E",
        latitude: 40.6,
        longitude: -8.6,
        physicalCapacity: 500,
      },
    });
    expect(response.status(), await response.text()).toBe(201);
    return (await response.json()).id as string;
  };
  const from = await hub(`E2E from ${tag}`);
  const to = await hub(`E2E to ${tag}`);
  await fleet.context.close();
  const vehicle = `WW-E2E-${tag}`;
  dbSql(`
    WITH bike AS (
      INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active, current_hub_id)
      VALUES (gen_random_uuid(), '${vehicle}', 'ELECTRIC_BIKE', 'AVAILABLE', '${hospital}', 0, true, '${from}') RETURNING id)
    INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)
    SELECT id, 90, '${from}', false, '{}', now(), now() FROM bike;
    UPDATE department SET quota = greatest(quota, 5) WHERE organization_id = '${hospital}';`);

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/trips");
  await panel(page).getByLabel("Hub").selectOption(from);
  await panel(page)
    .getByRole("button", { name: "Start immediate use" })
    .click();
  await expect(panel(page).getByText(`Vehicle ${vehicle}`)).toBeVisible();
  expect(ledger(vehicle)).toEqual(["DEPOSIT_HOLD:SUCCEEDED"]);

  await page.reload();
  await expect(panel(page).getByText(`Vehicle ${vehicle}`)).toBeVisible();
  await panel(page).getByLabel("Return hub").selectOption(to);
  await panel(page).getByRole("button", { name: "End trip" }).click();
  await panel(page).getByRole("button", { name: "Confirm return" }).click();
  await expect(panel(page).getByRole("status")).toContainText(
    "Trip completed.",
  );
  expect(
    dbSql(
      `COPY (SELECT state || ' ' || current_hub_id FROM vehicle WHERE identifier='${vehicle}') TO STDOUT`,
    ).trim(),
  ).toBe(`AVAILABLE ${to}`);
  // The billing job releases the deposit at the provider within its one-minute cycle.
  await expect
    .poll(() => ledger(vehicle), { timeout: 90_000, intervals: [3_000] })
    .toEqual(["DEPOSIT_HOLD:SUCCEEDED", "DEPOSIT_RELEASE:SUCCEEDED"]);
});

const ledger = (vehicle: string) =>
  dbSql(
    `COPY (SELECT l.kind || ':' || l.status FROM ledger_entry l JOIN trip t ON t.id = l.trip_id
      JOIN vehicle v ON v.id = t.vehicle_id WHERE v.identifier = '${vehicle}' ORDER BY 1) TO STDOUT`,
  )
    .trim()
    .split("\n");

// BR13, PO decision Q88-9 (PR #126, 2026-12-17): in-app reminders every 15 minutes while overtime runs.
test("employee in overtime gets one accessible reminder every 15 minutes", async ({
  page,
}) => {
  const start = Date.now();
  const iso = (ms: number) => new Date(ms).toISOString();
  const returnBy = start - 60_000;
  let reminderAt = returnBy;
  const overtimeTrip = () => ({
    ...activeTrip,
    plannedEnd: iso(returnBy - 10 * 60_000),
    returnBy: iso(returnBy),
    warnings: [
      {
        code: "RETURN_BY",
        at: iso(returnBy - 10 * 60_000),
        returnBy: iso(returnBy),
      },
      {
        code: "OVERTIME_RUNNING",
        at: iso(reminderAt),
        returnBy: iso(returnBy),
      },
    ],
  });
  await page.clock.install({ time: start });
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({ json: { items: [], total: 0 } }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    route.fulfill({ json: overtimeTrip() }),
  );

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/trips");
  const reminder = panel(page).getByRole("alert");
  await expect(reminder).toContainText("Overtime has started");
  await accessible(page);

  // WW-302: the reminder is in-app (Q88-9), so it follows the employee to the area's other pages.
  for (const other of ["/app/employee", "/app/employee/book"]) {
    await page.goto(other);
    await expect(
      page.getByRole("alert").filter({ hasText: "Overtime has started" }),
    ).toHaveCount(1);
  }
  await page.goto("/app/employee/trips");
  await expect(reminder).toContainText("Overtime has started");

  await reminder.getByRole("button", { name: "Dismiss reminder" }).click();
  await expect(reminder).toHaveCount(0);
  // The 30-second re-reads return the same reminder: it is not shown again.
  await page.clock.fastForward(60_000);
  await expect(reminder).toHaveCount(0);

  reminderAt = returnBy + 15 * 60_000;
  await page.clock.fastForward(14 * 60_000);
  await expect(reminder).toContainText("15 minutes ago");
  await expect(reminder).toHaveCount(1);
  await accessible(page);

  await reminder.getByRole("button", { name: "Dismiss reminder" }).click();
  await page.reload();
  await expect(panel(page).getByText("Your return is overdue.")).toBeVisible();
  await expect(reminder).toHaveCount(0);
});

// WW-302: Start trip is offered only inside the start window the server sends (BR21: from the start, inclusive, to the
// booking's own noShowDeadline, exclusive), and appears and disappears as the clock crosses either edge without a reload.
test("Start trip follows the booking's own start window as time passes", async ({
  page,
}) => {
  const start = "2026-12-16T10:00:00Z";
  // Deliberately not start + 15 min: the page must use the deadline it is given.
  const noShowDeadline = "2026-12-16T10:07:00Z";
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
            start,
            end: "2026-12-16T10:30:00Z",
            hubId,
            type: "ELECTRIC_BIKE",
            vehicle: { identifier: "WW-E2E-01" },
            noShowDeadline,
          },
        ],
        total: 1,
      },
    }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    route.fulfill({ status: 204 }),
  );

  await signInAs(page, "EMPLOYEE");
  // Installed after signing in, so the sign-in round trip cannot eat into the time before the window opens.
  await page.clock.install({ time: new Date("2026-12-16T09:55:00Z") });
  await page.goto("/app/employee/trips");
  const row = panel(page).getByRole("row").filter({ hasText: "WW-E2E-01" });
  await expect(row).toContainText("Campus Hub");
  await expect(row.getByRole("button", { name: "Start trip" })).toHaveCount(0);

  await page.clock.fastForward("05:00");
  await expect(row.getByRole("button", { name: "Start trip" })).toBeVisible();
  await expect(row).toContainText("Ready to start");

  await page.clock.fastForward("07:00");
  await expect(row.getByRole("button", { name: "Start trip" })).toHaveCount(0);
  await expect(row).toContainText("Start window closed");
  await accessible(page);
});

test("upcoming bookings are listed in date order with date, time, hub, vehicle and state", async ({
  page,
}) => {
  const later = { id: "b2", status: "CONFIRMED", start: "2026-12-30T09:00:00Z", end: "2026-12-30T09:30:00Z", hubId, type: "CARGO_BIKE", vehicle: { identifier: "WW-LATER" }, noShowDeadline: "2026-12-30T09:15:00Z" };
  const sooner = { ...later, id: "b1", start: "2026-12-29T09:00:00Z", end: "2026-12-29T09:30:00Z", vehicle: { identifier: "WW-SOONER" }, noShowDeadline: "2026-12-29T09:15:00Z" };
  const released = { ...later, id: "b3", status: "RELEASED", vehicle: { identifier: "WW-RELEASED" } };
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }),
  );
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({ json: { items: [later, released, sooner], total: 3 } }),
  );
  await page.route("**/api/v1/trips/active", (route) =>
    route.fulfill({ status: 204 }),
  );

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/trips");
  // Without an active trip, immediate use comes first.
  await expect(page.getByRole("form", { name: "Use a vehicle now" })).toBeVisible();
  const rows = panel(page).getByRole("table").getByRole("row");
  await expect(rows).toHaveCount(3);
  await expect(rows.nth(1)).toContainText("WW-SOONER");
  await expect(rows.nth(2)).toContainText("WW-LATER");
  await expect(rows.nth(2)).toContainText("Cargo bike");
  await expect(rows.nth(2)).toContainText("Campus Hub");
  await expect(rows.nth(2)).toContainText("Confirmed");
  await expect(panel(page)).not.toContainText("WW-RELEASED");
});

// WW-87 Q-04: a start begun inside the window keeps a 45-second server grace. When its outcome is unknown (the deposit is
// still pending), the retry stays offered after the deadline, while no new start is offered for other bookings.
test("a pending start can be retried after the deadline it was begun before", async ({ page }) => {
  let attempts = 0;
  await page.route("**/api/v1/hubs", (route) => route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }] }));
  await page.route("**/api/v1/bookings", (route) =>
    route.fulfill({
      json: {
        items: [
          {
            id: bookingId,
            status: "CONFIRMED",
            start: "2026-12-16T10:00:00Z",
            end: "2026-12-16T10:30:00Z",
            hubId,
            type: "ELECTRIC_BIKE",
            vehicle: { identifier: "WW-E2E-01" },
            noShowDeadline: "2026-12-16T10:15:00Z",
          },
        ],
        total: 1,
      },
    }),
  );
  await page.route("**/api/v1/trips/active", (route) => route.fulfill({ status: 204 }));
  await page.route(`**/api/v1/bookings/${bookingId}/trip`, (route) => {
    attempts += 1;
    if (attempts === 1)
      return route.fulfill({
        status: 409,
        contentType: "application/problem+json",
        body: JSON.stringify({ status: 409, code: "PAYMENT_PENDING" }),
      });
    return route.fulfill({ json: { ...activeTrip, bookingId } });
  });

  await signInAs(page, "EMPLOYEE");
  await page.clock.install({ time: new Date("2026-12-16T10:14:50Z") });
  await page.goto("/app/employee/trips");
  const row = panel(page).getByRole("row").filter({ hasText: "WW-E2E-01" });
  await row.getByRole("button", { name: "Start trip" }).click();
  await expect(panel(page).getByRole("alert")).toHaveText("Deposit status is still pending. Retry shortly.");

  await page.clock.fastForward("00:20"); // past the deadline, inside the grace
  await expect(row).toContainText("Start window closed");
  await row.getByRole("button", { name: "Start trip" }).click();
  await expect(panel(page).getByText(/Vehicle WW-E2E-01/)).toBeVisible();
  expect(attempts).toBe(2);
});
