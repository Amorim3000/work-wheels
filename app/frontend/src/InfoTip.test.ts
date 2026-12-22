import { afterEach, expect, test } from "vitest";
import { createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { act } from "react";
import { InfoTip } from "./InfoTip";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;
let root: Root | null = null;
afterEach(() => {
  act(() => root?.unmount());
  document.body.innerHTML = "";
});

function render() {
  const host = document.body.appendChild(document.createElement("div"));
  root = createRoot(host);
  act(() =>
    root!.render(createElement(InfoTip, { label: "About start times", children: "At least 5 minutes ahead." })),
  );
  const button = host.querySelector("button")!;
  const tip = host.querySelector('[role="tooltip"]') as HTMLElement;
  return { host, button, tip };
}

test("the tooltip describes its trigger and starts hidden", () => {
  const { button, tip } = render();
  expect(button.getAttribute("aria-label")).toBe("About start times");
  expect(button.getAttribute("aria-describedby")).toBe(tip.id);
  expect(tip.hidden).toBe(true);
});

test("focus shows it, Escape hides it, blur hides it", () => {
  const { button, tip } = render();
  act(() => button.focus());
  expect(tip.hidden).toBe(false);
  act(() => document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" })));
  expect(tip.hidden).toBe(true);
  act(() => button.click());
  expect(tip.hidden).toBe(false);
  act(() => button.blur());
  expect(tip.hidden).toBe(true);
});

test("a tap (focus then click) leaves it open; hovering shows it", () => {
  const { host, button, tip } = render();
  act(() => {
    button.focus();
    button.click();
  });
  expect(tip.hidden).toBe(false);
  act(() => button.blur());
  act(() => host.firstElementChild!.dispatchEvent(new MouseEvent("mouseover", { bubbles: true })));
  expect(tip.hidden).toBe(false);
});
