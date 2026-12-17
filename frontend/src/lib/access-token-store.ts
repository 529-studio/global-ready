/**
 * Anonymous access-token boundary (Issue #9, HUMAN-FIRST).
 *
 * The raw bearer token issued by `POST /api/v1/access-grants` is retained
 * for the lifetime of one browser tab session and nowhere else:
 *
 * - sessionStorage ONLY. localStorage, cookies, IndexedDB, and any other
 *   persistence are deliberately never touched.
 * - Nothing else is ever persisted: no CV/JD text, no session responses,
 *   no error bodies. The single stored value is the raw token string under
 *   one constant key.
 * - The token never appears in URLs, query strings, or console output.
 *
 * Storage access is indirect through the global `sessionStorage` binding so
 * dependency-free Node tests can inject a recording mock.
 */

/**
 * The only key this boundary ever reads or writes. Exported so tests and
 * callers can observe it without duplicating the literal.
 */
export const ACCESS_TOKEN_STORAGE_KEY = "global-ready.access-token";

/** The raw anonymous bearer token, when one is held for this tab session. */
export type AccessToken = string;

export interface AccessTokenStore {
  /** Persists the token (overwriting any previous value). */
  storeAccessToken(token: AccessToken): void;
  /** Returns the token, or null when none is held. */
  readAccessToken(): AccessToken | null;
  /** Removes the token. Safe to call when nothing is stored. */
  clearAccessToken(): void;
}

/**
 * Narrow access to the tab's sessionStorage. Kept as a function so the
 * production code has exactly one place that touches browser storage.
 */
function sessionStorageRef(): Storage {
  const storage = globalThis.sessionStorage;
  if (!storage) {
    throw new Error("sessionStorage is unavailable; the access token cannot be retained.");
  }
  return storage;
}

export function createAccessTokenStore(): AccessTokenStore {
  return {
    storeAccessToken(token: AccessToken): void {
      sessionStorageRef().setItem(ACCESS_TOKEN_STORAGE_KEY, token);
    },
    readAccessToken(): AccessToken | null {
      return sessionStorageRef().getItem(ACCESS_TOKEN_STORAGE_KEY);
    },
    clearAccessToken(): void {
      // removeItem (not clear()): only our own key may ever be touched.
      sessionStorageRef().removeItem(ACCESS_TOKEN_STORAGE_KEY);
    },
  };
}

/**
 * Process-wide instance for call sites that do not need to inject their own
 * storage; tests inject the store explicitly instead.
 */
export const accessTokenStore: AccessTokenStore = createAccessTokenStore();
