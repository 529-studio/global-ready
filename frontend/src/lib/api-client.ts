/**
 * Dependency-free API request construction over `fetch` (Issue #9).
 *
 * One narrow discovery point for every authenticated browser call:
 *
 * - The bearer token comes only from the access-token store and is supplied
 *   only as an Authorization header. It never appears in URLs, query
 *   strings, request bodies, or console output.
 * - Session creation holds one current Idempotency-Key per operation: the
 *   same operation retried after network uncertainty reuses the key (the
 *   backend replays the existing session); an explicitly new operation gets
 *   a fresh key via crypto.randomUUID.
 * - Unrecoverable access loss (401 GRANT_INVALID / GRANT_EXPIRED) clears the
 *   stored token; no candidate content or error body is ever persisted.
 *
 * Headers are plain objects and storage access is indirect through injected
 * or global bindings so dependency-free Node tests can inject recording
 * mocks without any browser runtime.
 */

import {
  ACCESS_TOKEN_STORAGE_KEY,
  accessTokenStore,
  type AccessTokenStore,
} from "./access-token-store";

export { ACCESS_TOKEN_STORAGE_KEY };

/** 401 problem codes after which the stored access metadata is unusable. */
const UNRECOVERABLE_ACCESS_CODES = new Set(["GRANT_INVALID", "GRANT_EXPIRED"]);

export interface ApiClientFetchResult {
  ok: boolean;
  status: number;
  headers: { get(name: string): string | null };
  /** Parsed JSON body, or null when absent/malformed. Never persisted. */
  json: unknown;
}

/** Minimal Response shape the client relies on. */
interface MinimalResponse {
  ok: boolean;
  status: number;
  headers: { get(name: string): string | null };
  json(): Promise<unknown>;
}

export interface ApiClient {
  /**
   * Performs an authenticated request. On 401 GRANT_INVALID/GRANT_EXPIRED
   * the stored token is cleared (unrecoverable access loss) and the raw
   * result is returned so the caller can react, e.g. request a new grant.
   */
  authenticatedFetch(path: string, init?: RequestInit): Promise<ApiClientFetchResult>;
  /**
   * Creates the draft interview session. Reuses the current session-creation
   * Idempotency-Key on retry of the same operation (including after network
   * uncertainty); call resetSessionCreationIdempotencyKey() to begin a new
   * operation with a fresh key.
   */
  createInterviewSession(context: {
    targetRole: string;
    profileText: string;
    jobDescriptionText?: string | null;
  }): Promise<ApiClientFetchResult>;
  /** Deletes the owned session; on 204 success the stored token is cleared. */
  deleteInterviewSession(sessionId: number | string): Promise<ApiClientFetchResult>;
  /** Begins a new session-creation operation with a fresh key. */
  resetSessionCreationIdempotencyKey(): void;
  /** Observes the current key (for tests and diagnostics). */
  getSessionCreationIdempotencyKey(): string | null;
}

export interface ApiClientDependencies {
  accessTokenStore?: AccessTokenStore;
  fetchFn?: typeof fetch;
  randomUUID?: () => string;
}

function defaultRandomUUID(): string {
  // Web Crypto (browser) first; Node's crypto module as the non-browser
  // fallback so the module stays runnable outside a browser runtime.
  const browserUuid = globalThis.crypto?.randomUUID;
  if (typeof browserUuid === "function") {
    return globalThis.crypto.randomUUID();
  }
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  const nodeCrypto = require("crypto");
  if (typeof nodeCrypto?.randomUUID === "function") {
    return nodeCrypto.randomUUID();
  }
  throw new Error("crypto.randomUUID is unavailable in this runtime.");
}

export function createApiClient(dependencies: ApiClientDependencies = {}): ApiClient {
  const store = dependencies.accessTokenStore ?? accessTokenStore;
  const fetchFn =
    dependencies.fetchFn ?? ((...args: Parameters<typeof fetch>) => globalThis.fetch(...args));
  const randomUUID = dependencies.randomUUID ?? defaultRandomUUID;

  // The current session-creation operation's Idempotency-Key. It is reused
  // across retries of the SAME operation (including after network
  // uncertainty) and replaced only by an explicit reset that begins a NEW
  // operation.
  let sessionCreationIdempotencyKey: string | null = null;

  function requireToken(): string {
    const token = store.readAccessToken();
    if (!token) {
      throw new Error("No access token is held for this tab session.");
    }
    return token;
  }

  async function parseResponse(response: MinimalResponse): Promise<ApiClientFetchResult> {
    let json: unknown = null;
    try {
      json = await response.json();
    } catch {
      json = null; // no body / non-JSON body; never persisted or logged
    }
    return { ok: response.ok, status: response.status, headers: response.headers, json };
  }

  function isUnrecoverableAccessCode(result: ApiClientFetchResult): boolean {
    const code = (result.json as { code?: unknown } | null)?.code;
    return typeof code === "string" && UNRECOVERABLE_ACCESS_CODES.has(code);
  }

  return {
    async authenticatedFetch(path, init = {}) {
      const token = requireToken();
      const headers: Record<string, string> = {
        ...(init.headers as Record<string, string> | undefined),
        Authorization: `Bearer ${token}`,
      };
      const response = await fetchFn(path, { ...init, headers });
      const result = await parseResponse(response);
      if (response.status === 401 && isUnrecoverableAccessCode(result)) {
        store.clearAccessToken();
      }
      return result;
    },

    async createInterviewSession(context) {
      if (!sessionCreationIdempotencyKey) {
        sessionCreationIdempotencyKey = randomUUID();
      }
      const token = requireToken();
      const headers: Record<string, string> = {
        Authorization: `Bearer ${token}`,
        "Idempotency-Key": sessionCreationIdempotencyKey,
        "Content-Type": "application/json",
      };
      const body = JSON.stringify({
        targetRole: context.targetRole,
        profileText: context.profileText,
        ...(context.jobDescriptionText != null
          ? { jobDescriptionText: context.jobDescriptionText }
          : {}),
      });
      // Network uncertainty deliberately retains the current key: a retry of
      // this same operation must reach the backend's replay path instead of
      // risking a second session. The error propagates unchanged.
      const response = await fetchFn("/api/v1/interview-sessions", {
        method: "POST",
        headers,
        body,
      });
      return parseResponse(response);
    },

    async deleteInterviewSession(sessionId) {
      const token = requireToken();
      const headers: Record<string, string> = { Authorization: `Bearer ${token}` };
      const response = await fetchFn(`/api/v1/interview-sessions/${sessionId}`, {
        method: "DELETE",
        headers,
      });
      const result = await parseResponse(response);
      if (response.status === 204) {
        // The session aggregate and its bound grant are gone; nothing about
        // this access remains usable, so clear the stored token.
        store.clearAccessToken();
      }
      return result;
    },

    resetSessionCreationIdempotencyKey(): void {
      // Eagerly mint the fresh key for the NEW operation so callers can
      // observe it before the first request leaves the browser.
      sessionCreationIdempotencyKey = randomUUID();
    },

    getSessionCreationIdempotencyKey(): string | null {
      return sessionCreationIdempotencyKey;
    },
  };
}

/**
 * Default client for call sites that do not inject dependencies; tests
 * construct their own client with mocks instead.
 */
export const apiClient: ApiClient = createApiClient();
