import { createContext, useContext } from "react";

/** Client-side location of the signed-in app: the current path and a way to move to another one (history API). */
export interface Nav {
  path: string;
  go: (to: string, replace?: boolean) => void;
}

export const NavContext = createContext<Nav>({ path: "/", go: () => {} });
export const useNav = () => useContext(NavContext);

/** True when `path` is `base` itself or one of its sub-pages (`/app/fleet` matches `/app/fleet/vehicles`). */
export const within = (path: string, base: string) => path === base || path.startsWith(`${base}/`);
