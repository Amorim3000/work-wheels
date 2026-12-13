import { useCallback, useRef, useState } from "react";

/**
 * One request at a time for a form: `run` ignores a call made while the previous one is in flight,
 * and `busy` disables the button. The ref covers two events handled before the next render.
 */
export function useBusy() {
  const inFlight = useRef(false);
  const [busy, setBusy] = useState(false);
  const run = useCallback(async (work: () => Promise<void>) => {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    try {
      await work();
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }, []);
  return [busy, run] as const;
}
