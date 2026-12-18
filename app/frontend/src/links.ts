import type { MouseEvent } from "react";

/**
 * True for a plain left click, which the app handles itself. Ctrl/Cmd/Shift/Alt-click and middle-click are left to the
 * browser (new tab or window), so every in-app link opens elsewhere the way a normal link does.
 */
export function isPlainClick(e: MouseEvent) {
  return e.button === 0 && !e.metaKey && !e.ctrlKey && !e.shiftKey && !e.altKey;
}
