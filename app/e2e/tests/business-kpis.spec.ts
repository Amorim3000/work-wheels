import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signInAs } from "./support/app";
// REQ_WW-90 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-90 business KPIs. The first test reads the real backend (the demo organization's own history); the others
// replace the JSON in the browser to show each state, which checks the presentation only, not any figure (the
// figures are checked by BusinessKpiApiIT against the hand-computed fixture).
const panel = (page: Page) =>
  page.getByRole("region", { name: "Business KPIs" });

async function accessible(page: Page) {
  const result = await new AxeBuilder({ page })
    .include('[aria-labelledby="business-kpis-title"]')
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  expect(result.violations).toEqual([]);
}

const kpi = (
  value: number | null,
  numerator: number | null,
  denominator: number | null,
  reason: string | null = null,
) => ({
  available: value !== null,
  value,
  unit: "fraction",
  numerator,
  denominator,
  inputUnit: "hours",
  reason,
  tripsRecordedSince:
    reason === "TRIPS_NOT_RECORDED" ? "2026-12-19T00:00:00Z" : null,
});

test("the client manager gets the four KPIs from the real backend, each a value or a reason", async ({
  page,
}) => {
  await signInAs(page, "CLIENT_MANAGER");
  const answer = page.waitForResponse((r) =>
    r.url().includes("/api/v1/business-kpis"),
  );
  await page.goto("/app/client");

  expect((await answer).status()).toBe(200);
  for (const title of [
    "Utilization",
    "Availability",
    "Uses per active vehicle per day",
    "Mean time to repair",
  ]) {
    await expect(
      panel(page).getByRole("heading", { name: title }),
    ).toBeVisible();
  }
  await expect(
    panel(page).getByText(/Target unavailable|Contract target/),
  ).toBeVisible();
  await accessible(page);
});

for (const viewport of [
  { name: "phone", width: 360, height: 800 },
  { name: "desktop", width: 1280, height: 900 },
]) {
  test(`values, inputs and reasons are said in words, ${viewport.name}`, async ({
    page,
  }) => {
    await page.route("**/api/v1/business-kpis*", (route) =>
      route.fulfill({
        json: {
          asOf: "2026-12-19T10:00:00Z",
          period: { from: "2026-11-01", to: "2026-12-01" },
          utilization: kpi(null, null, null, "TRIPS_NOT_RECORDED"),
          availability: {
            ...kpi(0.9167, 66, 72),
            rule: "SERVICEABLE",
            target: null,
            targetReason: "TARGET_NOT_CONFIGURED",
            targetMet: null,
          },
          usesPerVehicleDay: kpi(null, null, null, "TRIPS_NOT_RECORDED"),
          meanTimeToRepair: { ...kpi(14.3, 43, 3), unit: "hours" },
        },
      }),
    );
    await page.setViewportSize({
      width: viewport.width,
      height: viewport.height,
    });
    await signInAs(page, "CLIENT_MANAGER");
    await page.goto("/app/client");

    const kpis = panel(page);
    await expect(kpis.getByText("91.7 %")).toBeVisible();
    await expect(
      kpis.getByText("66 h in service (not in maintenance) of 72 h active"),
    ).toBeVisible();
    await expect(
      kpis.getByText("Target unavailable: no contract target is configured."),
    ).toBeVisible();
    await expect(kpis.getByText("14.3 h")).toBeVisible();
    await expect(
      kpis.getByText(
        "Unavailable: trips were not recorded before 19 Dec 2026.",
      ),
    ).toHaveCount(2);
    // AC5: no number stands in for the missing trip KPIs.
    await expect(kpis.getByText("0.0 %")).toHaveCount(0);
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - window.innerWidth,
    );
    expect(overflow).toBeLessThanOrEqual(0);
    await accessible(page);
  });
}

test("the period is chosen by keyboard and each choice asks again", async ({
  page,
}) => {
  const asked: string[] = [];
  await page.route("**/api/v1/business-kpis*", (route) => {
    asked.push(new URL(route.request().url()).search);
    return route.fulfill({
      json: {
        asOf: "2026-12-19T10:00:00Z",
        utilization: kpi(null, null, null, "NO_ACTIVE_TIME"),
        availability: {
          ...kpi(null, null, null, "NO_ACTIVE_TIME"),
          rule: "SERVICEABLE",
          target: null,
          targetReason: "TARGET_NOT_CONFIGURED",
          targetMet: null,
        },
        usesPerVehicleDay: kpi(null, null, null, "NO_ACTIVE_TIME"),
        meanTimeToRepair: kpi(null, null, null, "NO_RESOLVED_REPAIR"),
      },
    });
  });
  await signInAs(page, "CLIENT_MANAGER");
  await page.goto("/app/client");
  await expect(
    panel(page).getByText("Unavailable: no vehicle was active in this period."),
  ).toHaveCount(3);
  await expect(
    panel(page).getByText(
      "Unavailable: no fault repair was resolved in this period.",
    ),
  ).toBeVisible();

  const before = asked.length;
  const period = panel(page).getByRole("combobox", { name: /^Period/ });
  await period.focus();
  await page.keyboard.press("ArrowUp"); // Last month -> This month
  await expect(period).toHaveValue("THIS_MONTH");
  await expect.poll(() => asked.length).toBe(before + 1);
  expect(asked[before]).not.toBe(asked[before - 1]);
  await accessible(page);
});
