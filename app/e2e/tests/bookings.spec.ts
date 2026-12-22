import { expect, test, type Page, type Request } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { dbSql, signInAs } from "./support/app";
import { bookingForm, dayTime, fillBooking } from "./support/booking";
// REQ_WW-30 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-30 booking UI. WW-302: one form ("Book a vehicle", /app/employee/book) books now or at a scheduled date and time;
// the server assigns the vehicle (BR20) and the confirmation names it; the booking then appears under Trips.
const panel = bookingForm;
const trips = (page: Page) => page.getByRole("region", { name: "Trips" });

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-label="Book a vehicle"]')
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  expect(result.violations).toEqual([]);
}

const hubId = "11111111-1111-1111-1111-111111111111";
const otherHubId = "44444444-4444-4444-4444-444444444444";
const createdBooking = {
  id: "22222222-2222-2222-2222-222222222222",
  status: "CONFIRMED",
  hubId,
  destinationHubId: null,
  type: "ELECTRIC_BIKE",
  vehicle: { id: "33333333-3333-3333-3333-333333333333", identifier: "WW-E2E-01" },
  start: "2026-12-14T10:00:00Z",
  end: "2026-12-14T10:30:00Z",
  version: 0,
};

async function stubHubs(page: Page) {
  await page.route("**/api/v1/hubs", (route) =>
    route.fulfill({ json: [{ id: hubId, name: "Campus Hub" }, { id: otherHubId, name: "Library Hub" }] }),
  );
  await page.route("**/api/v1/trips/active", (route) => route.fulfill({ status: 204 }));
}

test("employee sees the booking form within SLO8 screen budget and passes axe", async ({ page }) => {
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");

  await expect(panel(page)).toBeVisible();
  await expect(page.getByRole("heading", { level: 1, name: "Book a vehicle" })).toBeVisible();
  await expect(panel(page).getByRole("button", { name: "Confirm booking" })).toBeVisible();
  // No list of vehicles or bookings in the main flow (WW-302).
  await expect(panel(page).getByRole("table")).toHaveCount(0);

  await accessible(page);

  await page.setViewportSize({ width: 360, height: 800 });
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow).toBeLessThanOrEqual(0);
});

test("employee can submit a booking form and see confirmation and table row", async ({ page }) => {
  let booked = false;
  const posts: Request[] = [];
  await stubHubs(page);
  await page.route("**/api/v1/bookings", (route) => {
    if (route.request().method() === "POST") {
      booked = true;
      posts.push(route.request());
      return route.fulfill({ status: 201, json: createdBooking });
    }
    return route.fulfill({ json: booked ? { items: [createdBooking], total: 1 } : { items: [], total: 0 } });
  });

  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");

  await expect(panel(page).getByLabel("Hub")).toHaveValue(hubId);
  await panel(page).getByLabel("Hub").selectOption(otherHubId);
  await panel(page).getByLabel("Duration (minutes)").fill("45");
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  await expect(page.getByRole("status").filter({ hasText: "Booking confirmed" })).toHaveText(
    "Booking confirmed on WW-E2E-01 (CONFIRMED).",
  );
  expect(posts).toHaveLength(1);
  expect(posts[0].postDataJSON()).toMatchObject({ hubId: otherHubId, start: "now", durationMinutes: 45 });
  expect(posts[0].headers()["idempotency-key"]).toMatch(/^[0-9a-f-]{36}$/i);
  // After a confirmed booking the form is back to its defaults.
  await expect(panel(page).getByRole("radio", { name: "Now" })).toBeChecked();
  await expect(panel(page).getByLabel("Hub")).toHaveValue(hubId);
  await expect(panel(page).getByLabel("Duration (minutes)")).toHaveValue("30");
  await accessible(page);

  await page.getByRole("button", { name: "View my trips" }).click();
  await expect(page).toHaveURL(/\/app\/employee\/trips$/);
  await expect(trips(page).getByRole("cell", { name: "WW-E2E-01" })).toBeVisible();
});

test("a scheduled booking sends the typed local date and time as the same instant", async ({ page }) => {
  const posts: Request[] = [];
  await stubHubs(page);
  await page.route("**/api/v1/bookings", (route) => {
    if (route.request().method() !== "POST") return route.fulfill({ json: { items: [], total: 0 } });
    posts.push(route.request());
    return route.fulfill({ status: 201, json: createdBooking });
  });
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");

  await panel(page).getByRole("radio", { name: "Scheduled" }).check();
  await expect(panel(page).getByRole("textbox", { name: /^Date/ })).toHaveValue(/^\d{2}\/\d{2}\/\d{4}$/);
  await expect(panel(page).getByRole("textbox", { name: /^Time/ })).toHaveValue(/^\d{2}:\d{2}$/);
  // A day in summer and one in winter: the offset is the browser's for that day, not today's.
  const cases = [
    ["15/07/2027", "14:30", new Date(2027, 6, 15, 14, 30)],
    ["05/01/2027", "08:05", new Date(2027, 0, 5, 8, 5)],
  ] as const;
  for (const [i, [date, time, local]] of cases.entries()) {
    await panel(page).getByRole("textbox", { name: /^Date/ }).fill(date);
    await panel(page).getByRole("textbox", { name: /^Time/ }).fill(time);
    await panel(page).getByRole("button", { name: "Confirm booking" }).click();
    await expect.poll(() => posts.length).toBe(i + 1);
    expect(posts[i].postDataJSON().start).toBe(local.toISOString());
    await expect(page.getByRole("status").filter({ hasText: "Booking confirmed" })).toBeVisible();
    await panel(page).getByRole("radio", { name: "Scheduled" }).check();
  }
});

test("a date or time that is not dd/mm/yyyy and hh:mm is caught before any request", async ({ page }) => {
  let posts = 0;
  await stubHubs(page);
  await page.route("**/api/v1/bookings", (route) => {
    if (route.request().method() === "POST") posts += 1;
    return route.fulfill({ json: { items: [], total: 0 } });
  });
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");
  await panel(page).getByRole("radio", { name: "Scheduled" }).check();
  await panel(page).getByRole("textbox", { name: /^Date/ }).fill("31/02/2027");
  await panel(page).getByRole("textbox", { name: /^Time/ }).fill("10:00");
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();
  await expect(panel(page).getByRole("alert")).toHaveText("Enter a date as dd/mm/yyyy and a time as hh:mm.");
  await expect(panel(page).getByRole("textbox", { name: /^Date/ })).toHaveAttribute("aria-invalid", "true");
  expect(posts).toBe(0);
  await accessible(page);
});

test("a refusal keeps what was typed, offers the server's alternatives, and a retry of an unknown outcome reuses its key", async ({
  page,
}) => {
  const nextStart = "2027-03-10T09:40:00Z";
  const keys: string[] = [];
  const answers: { status: number; body?: object }[] = [
    {
      status: 409,
      body: {
        status: 409,
        code: "OVERLAP",
        alternatives: {
          nextFreeStart: { start: nextStart, end: "2027-03-10T10:25:00Z", vehicleCount: 2 },
          otherHubs: [{ hubId: otherHubId, name: "Library Hub", distanceMeters: 600, vehicleCount: 1 }],
        },
      },
    },
    { status: 503, body: { status: 503, code: "UNAVAILABLE" } },
    { status: 201 },
  ];
  await stubHubs(page);
  await page.route("**/api/v1/bookings", (route) => {
    if (route.request().method() !== "POST") return route.fulfill({ json: { items: [], total: 0 } });
    keys.push(route.request().headers()["idempotency-key"]);
    const answer = answers.shift()!;
    return answer.status === 201
      ? route.fulfill({ status: 201, json: createdBooking })
      : route.fulfill({ status: answer.status, contentType: "application/problem+json", body: JSON.stringify(answer.body) });
  });
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");
  await fillBooking(page, { start: "2027-03-10T09:00:00Z", minutes: 45, type: "CARGO_BIKE" });
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  const refusal = panel(page).getByRole("alert");
  await expect(refusal).toContainText("No vehicle is free for that interval");
  // Nothing typed is lost.
  await expect(panel(page).getByLabel("Vehicle type")).toHaveValue("CARGO_BIKE");
  await expect(panel(page).getByLabel("Duration (minutes)")).toHaveValue("45");
  await expect(panel(page).getByRole("radio", { name: "Scheduled" })).toBeChecked();
  await expect(refusal.getByRole("button", { name: "Use Library Hub at the same time (1 available)" })).toBeVisible();
  await accessible(page);

  await refusal.getByRole("button", { name: `Use ${dayTime(nextStart)} at this hub (2 available)` }).click();
  const shown = dayTime(nextStart).split(", ");
  await expect(panel(page).getByRole("textbox", { name: /^Date/ })).toHaveValue(shown[0]);
  await expect(panel(page).getByRole("textbox", { name: /^Time/ })).toHaveValue(shown[1]);

  await panel(page).getByRole("button", { name: "Confirm booking" }).click();
  await expect(panel(page).getByRole("alert")).toBeVisible();
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();
  await expect(page.getByRole("status").filter({ hasText: "Booking confirmed" })).toBeVisible();

  expect(keys).toHaveLength(3);
  expect(keys[1], "an edit (the suggested time) starts a new booking request").not.toBe(keys[0]);
  expect(keys[2], "after an unknown outcome the retry repeats the same request").toBe(keys[1]);
});

test("a double click books once", async ({ page }) => {
  let posts = 0;
  await stubHubs(page);
  await page.route("**/api/v1/bookings", async (route) => {
    if (route.request().method() !== "POST") return route.fulfill({ json: { items: [], total: 0 } });
    posts += 1;
    await new Promise((resolve) => setTimeout(resolve, 500));
    return route.fulfill({ status: 201, json: createdBooking });
  });
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");
  await panel(page).getByRole("button", { name: "Confirm booking" }).dblclick();
  await expect(page.getByRole("status").filter({ hasText: "Booking confirmed" })).toBeVisible();
  expect(posts).toBe(1);
});

test("the calendar button and the start-time tip are reachable by keyboard; Escape closes the tip", async ({ page }) => {
  await stubHubs(page);
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");
  await panel(page).getByRole("radio", { name: "Scheduled" }).check();
  await expect(panel(page).getByRole("button", { name: "Choose the date on a calendar" })).toBeVisible();
  const tipButton = panel(page).getByRole("button", { name: "About scheduled starts" });
  await tipButton.focus();
  const tip = page.getByRole("tooltip");
  await expect(tip).toHaveText("A scheduled start is at least 5 minutes and at most 30 days ahead.");
  await expect(panel(page).getByRole("textbox", { name: /^Date/ })).toHaveAccessibleDescription(
    /at least 5 minutes and at most 30 days ahead/,
  );
  await page.keyboard.press("Escape");
  await expect(tip).toBeHidden();
  await accessible(page);
});

test("employee books a real seeded vehicle through the full stack", async ({ page }) => {
  await signInAs(page, "EMPLOYEE");
  const meResponse = await page.request.get("/api/v1/me");
  expect(meResponse.ok(), await meResponse.text()).toBeTruthy();
  const me = (await meResponse.json()) as { organization: { departmentId: string } };
  expect(me.organization.departmentId).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i);
  // The legacy demo identity is seeded into a department before the synthetic fleet and starts at quota 0.
  // Give this isolated stack one booking slot so this journey exercises a real reservation.
  dbSql(`UPDATE department SET quota = 1 WHERE id = '${me.organization.departmentId}'`);
  await page.goto("/app/employee/book");

  const hubsResponse = await page.request.get("/api/v1/hubs");
  expect(hubsResponse.ok(), await hubsResponse.text()).toBeTruthy();
  const hubs = (await hubsResponse.json()) as { id: string; name: string }[];
  // A seeded hub: hubs that other tests create (named "E2E …") may hold no vehicle on a stack that has run before.
  const seeded = hubs.find((hub) => !hub.name.startsWith("E2E"));
  expect(seeded, "the synthetic data seeds the employee's hubs").toBeTruthy();
  await fillBooking(page, { hubId: seeded!.id, start: "now" });
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  const confirmation = page.getByRole("status").filter({ hasText: "Booking confirmed" });
  await expect(confirmation).toContainText("Booking confirmed on", { timeout: 20_000 });
  const assigned = (await confirmation.textContent())!.split(" ")[3];
  await page.goto("/app/employee/trips");
  await expect(trips(page).getByRole("table").getByRole("row")).toHaveCount(2);
  await expect(trips(page).getByRole("row").filter({ hasText: assigned })).toBeVisible();
});

test("employee sees the server refusal for a future start inside the five-minute minimum", async ({ page }) => {
  await signInAs(page, "EMPLOYEE");
  await page.goto("/app/employee/book");
  await expect(panel(page).getByLabel("Hub")).toBeEnabled();

  // hh:mm drops the seconds, so this start is three to four minutes ahead: inside the five-minute minimum.
  const tooSoon = new Date(Date.now() + 4 * 60_000).toISOString();
  await fillBooking(page, { start: tooSoon });
  await panel(page).getByRole("button", { name: "Confirm booking" }).click();

  await expect(panel(page).getByRole("alert")).toContainText("start:");
  await expect(page.getByRole("status").filter({ hasText: "Booking confirmed" })).toHaveCount(0);
});
