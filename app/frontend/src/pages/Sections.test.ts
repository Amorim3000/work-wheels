import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { NavContext } from "../nav";
import { SectionedArea, type Section } from "./Sections";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const sections: Section[] = [
  { slug: "", label: "Overview", summary: "At a glance.", element: createElement("p", null, "overview body") },
  { slug: "vehicles", label: "Vehicles", summary: "The fleet.", element: createElement("p", null, "vehicles body") },
];

let root: Root | null = null;
function render(path: string, go = vi.fn()) {
  const host = document.createElement("div");
  document.body.appendChild(host); // focus assertions need a connected element
  root = createRoot(host);
  act(() =>
    root!.render(
      createElement(
        NavContext.Provider,
        { value: { path, go } },
        createElement(SectionedArea, { base: "/app/fleet", title: "Fleet operations", sections }),
      ),
    ),
  );
  return { host, go };
}

afterEach(() => {
  act(() => root?.unmount());
  root = null;
  document.body.innerHTML = "";
});
const rerender = (path: string, go: () => void, list = sections) =>
  act(() =>
    root!.render(
      createElement(
        NavContext.Provider,
        { value: { path, go } },
        createElement(SectionedArea, { base: "/app/fleet", title: "Fleet operations", sections: list }),
      ),
    ),
  );

describe("sectioned area", () => {
  it("shows the landing section on the base path and marks it in the side menu", () => {
    const { host } = render("/app/fleet");
    expect(host.querySelector("h1")!.textContent).toBe("Overview");
    expect(host.textContent).toContain("overview body");
    expect(host.textContent).not.toContain("vehicles body");
    expect(host.querySelector('a[aria-current="page"]')!.getAttribute("href")).toBe("/app/fleet");
  });

  it("shows only the section named by the sub-path", () => {
    const { host } = render("/app/fleet/vehicles");
    expect(host.querySelector("h1")!.textContent).toBe("Vehicles");
    expect(host.textContent).toContain("vehicles body");
    expect(host.textContent).not.toContain("overview body");
  });

  it("moves with the client-side router instead of reloading the page", () => {
    const { host, go } = render("/app/fleet");
    const link = host.querySelector<HTMLAnchorElement>('a[href="/app/fleet/vehicles"]')!;
    const event = new MouseEvent("click", { bubbles: true, cancelable: true });
    act(() => link.dispatchEvent(event));
    expect(event.defaultPrevented).toBe(true);
    expect(go).toHaveBeenCalledWith("/app/fleet/vehicles");
  });

  it("holds the side menu while locked, and says why", () => {
    const go = vi.fn();
    const host = document.createElement("div");
    document.body.appendChild(host);
    root = createRoot(host);
    const area = (locked: boolean) =>
      createElement(
        NavContext.Provider,
        { value: { path: "/app/fleet/vehicles", go } },
        createElement(SectionedArea, { base: "/app/fleet", title: "Fleet operations", sections, locked }),
      );
    act(() => root!.render(area(true)));
    const overview = host.querySelector<HTMLAnchorElement>('nav a[href="/app/fleet"]')!;
    act(() => overview.click());
    expect(go).not.toHaveBeenCalled();
    expect(overview.getAttribute("aria-disabled")).toBe("true");
    expect(host.querySelector('nav [role="status"]')!.textContent).toMatch(/available again when the save finishes/);

    act(() => root!.render(area(false)));
    act(() => overview.click());
    expect(go).toHaveBeenCalledWith("/app/fleet");
    expect(host.querySelector('nav [role="status"]')).toBeNull();
  });

  it("offers the same sections in a dropdown for narrow screens, showing the current one and moving on change", () => {
    const { host, go } = render("/app/fleet/vehicles");
    const picker = host.querySelector<HTMLSelectElement>("nav .section-picker select")!;
    expect([...picker.options].map((o) => o.textContent)).toEqual(["Overview", "Vehicles"]);
    expect(picker.value).toBe("/app/fleet/vehicles");
    expect(host.querySelector("nav .section-picker")!.textContent).toContain("Section");

    act(() => {
      picker.value = "/app/fleet";
      picker.dispatchEvent(new Event("change", { bubbles: true }));
    });
    expect(go).toHaveBeenCalledWith("/app/fleet");
  });

  it("disables the dropdown while locked", () => {
    const host = document.createElement("div");
    document.body.appendChild(host);
    root = createRoot(host);
    act(() =>
      root!.render(
        createElement(
          NavContext.Provider,
          { value: { path: "/app/fleet/vehicles", go: vi.fn() } },
          createElement(SectionedArea, { base: "/app/fleet", title: "Fleet operations", sections, locked: true }),
        ),
      ),
    );
    expect(host.querySelector<HTMLSelectElement>("nav .section-picker select")!.disabled).toBe(true);
  });

  it("treats a trailing slash as the same section", () => {
    const { host } = render("/app/fleet/vehicles/");
    expect(host.querySelector("h1")!.textContent).toBe("Vehicles");
    expect(host.querySelector('a[aria-current="page"]')!.getAttribute("href")).toBe("/app/fleet/vehicles");
  });

  it("answers an unknown sub-path with not found, keeping the menu", () => {
    const { host } = render("/app/fleet/nope");
    expect(host.querySelector("h1")!.textContent).toBe("Page not found");
    expect(host.querySelectorAll("nav a")).toHaveLength(2);
  });

  it("moves the focus to the new heading after a section change, but not on first load", () => {
    const go = vi.fn();
    const { host } = render("/app/fleet", go);
    expect(document.activeElement).not.toBe(host.querySelector("h1"));
    rerender("/app/fleet/vehicles", go);
    expect(host.querySelector("h1")!.textContent).toBe("Vehicles");
    expect(document.activeElement).toBe(host.querySelector("h1"));
  });

  it("does not steal the focus when the area re-renders with a new sections array on the same path", () => {
    const go = vi.fn();
    const { host } = render("/app/fleet", go);
    rerender(
      "/app/fleet",
      go,
      sections.map((x) => ({ ...x })),
    ); // new objects, as FleetArea builds on every render
    expect(document.activeElement).not.toBe(host.querySelector("h1"));
  });
});
