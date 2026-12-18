/**
 * Browser dependency adapter for the M2 setup flow (Issue #10).
 *
 * Wires the pure state machine (`setup-flow.ts`) to the Issue #9 boundary:
 *
 * - POST /api/v1/access-grants directly with fetch (anonymous, no body);
 * - every other call through `apiClient` (Authorization-only bearer,
 *   session-creation Idempotency-Key lifecycle, auto-clear on unrecoverable
 *   401/204);
 * - token persistence ONLY through the injected `accessTokenStore`
 *   (sessionStorage under the single constant key);
 * - all backend paths are the same-origin relative paths the Next.js
 *   rewrite proxies to NEXT_PUBLIC_API_BASE_URL, so the token never crosses
 *   origins and can never appear in a cross-origin URL.
 *
 * This module touches no storage itself and never logs; storage access is
 * indirect through the injected store.
 */

import type {
  SessionResult,
  SetupContextPayload,
  SetupFlowDeps,
} from "./setup-flow";
import type { AccessTokenStore } from "./access-token-store";
import type { ApiClient } from "./api-client";

/** Relative same-origin API paths (proxied to the backend in production). */
const ACCESS_GRANTS_PATH = "/api/v1/access-grants";
const INTERVIEW_SESSIONS_PATH = "/api/v1/interview-sessions";

export interface BrowserSetupFlowDepsOptions {
  accessTokenStore?: AccessTokenStore;
  apiClient?: ApiClient;
  fetchFn?: typeof fetch;
}

/** The Issue #9 client returns an already-parsed body; no second parse. */
function toSessionResult(response: {
  status: number;
  json: unknown;
}): SessionResult {
  return { status: response.status, body: response.json };
}

/**
 * Builds the SetupFlowDeps used by the page component. Defaults bind to the
 * process-wide #9 singletons; tests inject their own store/client/fetch.
 */
export function createBrowserSetupFlowDeps(
  options: BrowserSetupFlowDepsOptions = {},
): SetupFlowDeps {
  const store = options.accessTokenStore ?? accessTokenStoreRef();
  const apiClient = options.apiClient ?? apiClientRef();
  const fetchFn = options.fetchFn ?? ((...args: Parameters<typeof fetch>) => globalThis.fetch(...args));

  return {
    async issueAccessGrant() {
      // Anonymous issuance: no Authorization header, no body, no idempotency
      // key. The raw token arrives once and is stored only via storeAccessToken.
      const response = await fetchFn(ACCESS_GRANTS_PATH, { method: "POST" });
      let body: unknown = null;
      try {
        body = await response.json();
      } catch {
        body = null; // no body / non-JSON body; never persisted or logged
      }
      return { status: response.status, body };
    },

    storeAccessToken(token: string) {
      store.storeAccessToken(token);
    },

    clearAccessMetadata() {
      store.clearAccessToken();
    },

    resetSessionCreationIdempotencyKey() {
      apiClient.resetSessionCreationIdempotencyKey();
    },

    async createSession(context: SetupContextPayload) {
      return toSessionResult(await apiClient.createInterviewSession(context));
    },

    async readSession(sessionId: number) {
      return toSessionResult(
        await apiClient.authenticatedFetch(`${INTERVIEW_SESSIONS_PATH}/${sessionId}`),
      );
    },

    async patchContext(sessionId: number, context: SetupContextPayload, expectedVersion: number) {
      return toSessionResult(
        await apiClient.authenticatedFetch(`${INTERVIEW_SESSIONS_PATH}/${sessionId}/context`, {
          method: "PATCH",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ ...context, expectedVersion }),
        }),
      );
    },

    async prepareSession(sessionId: number) {
      return toSessionResult(
        await apiClient.authenticatedFetch(`${INTERVIEW_SESSIONS_PATH}/${sessionId}/prepare`, {
          method: "POST",
        }),
      );
    },

    async deleteSession(sessionId: number) {
      return toSessionResult(await apiClient.deleteInterviewSession(sessionId));
    },
  };
}

/** Late-bound #9 singletons keep this module import-light for tests. */
function accessTokenStoreRef(): AccessTokenStore {
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  const { accessTokenStore } = require("./access-token-store") as typeof import("./access-token-store");
  return accessTokenStore;
}

function apiClientRef(): ApiClient {
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  const { apiClient } = require("./api-client") as typeof import("./api-client");
  return apiClient;
}
