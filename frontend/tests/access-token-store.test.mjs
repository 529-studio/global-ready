// Dependency-free unit tests for the browser access-token boundary
// (Issue #9). They run on the pinned Node runtime via `node --test`.
//
// The production modules are TypeScript under src/lib. These tests read the
// TS sources, strip types with the TypeScript compiler that is already in
// node_modules (no new dependency is added), and exercise the result in a
// Node vm context where the module sees only injected globals. No browser,
// no jsdom, no network.
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { test } from "node:test";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";
import vm from "node:vm";
import ts from "typescript";

const here = path.dirname(fileURLToPath(import.meta.url));
const libDir = path.join(here, "..", "src", "lib");

function transpile(source) {
  return ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020, removeComments: true },
  }).outputText;
}

/**
 * Evaluates a src/lib TS module in a vm context whose globals are only what
 * the test provides (plus a require shim that resolves sibling src/lib
 * modules with the same globals). A throwing console proves the module
 * never logs.
 */
async function loadModule(moduleName, globals = {}) {
  const cache = new Map();
  async function load(name) {
    if (cache.has(name)) return cache.get(name);
    const source = await readFile(path.join(libDir, `${name}.ts`), "utf8");
    const js = transpile(source);
    const exports = {};
    const moduleShim = { exports };
    const context = {
      exports,
      module: moduleShim,
      ...globals,
      require: (id) => {
        if (id === "crypto") {
          if (globals.crypto) return globals.crypto;
          // Real Node crypto for the default path.
          return createRequire(import.meta.url)("crypto");
        }
        if (id.startsWith("./")) {
          const sibling = id.replace(/^\.\//, "");
          if (cache.has(sibling)) {
            return cache.get(sibling);
          }
          throw new Error(`sibling not loaded yet: ${id}`);
        }
        throw new Error(`unexpected require: ${id}`);
      },
      console: {
        log: () => {
          throw new Error("production module must not call console.log");
        },
      },
    };
    cache.set(name, exports);
    vm.createContext(context);
    vm.runInContext(js, context, { filename: `${name}.ts` });
    return exports;
  }

  // Evaluate the store first: api-client requires it at module
  // initialisation, and it has no requires of its own.
  await load("access-token-store");
  await load("api-client");
  return cache.get(moduleName);
}

/**
 * Recording Storage mock: captures every method call so tests can assert
 * both the data roundtrip and exactly which storage APIs were touched.
 */
function recordingStorage() {
  const calls = { get: [], set: [], remove: [], clear: [], key: [] };
  const map = new Map();
  return {
    calls,
    getItem(key) {
      calls.get.push(key);
      return map.has(key) ? map.get(key) : null;
    },
    setItem(key, value) {
      calls.set.push([key, value]);
      map.set(key, String(value));
    },
    removeItem(key) {
      calls.remove.push(key);
      map.delete(key);
    },
    clear() {
      calls.clear.push(true);
      map.clear();
    },
    key(index) {
      calls.key.push(index);
      return [...map.keys()][index] ?? null;
    },
    get size() {
      return map.size;
    },
  };
}

/** Storage mock that records every call and never stores anything. */
function trappedStorage() {
  const calls = [];
  const trap = (...args) => {
    calls.push(args);
    return null;
  };
  return { calls, getItem: trap, setItem: trap, removeItem: trap, clear: trap, key: trap };
}

function jsonResponse(overrides = {}) {
  return { ok: true, status: 200, headers: { get: () => null }, json: async () => ({}), ...overrides };
}

const TOKEN = "gr-test-token-0123456789abcdef";

test("store/read/clear roundtrip on sessionStorage; clear removes the key", async () => {
  const session = recordingStorage();
  const storeModule = await loadModule("access-token-store", { sessionStorage: session });
  const store = storeModule.accessTokenStore;
  store.storeAccessToken(TOKEN);
  assert.equal(store.readAccessToken(), TOKEN);
  store.clearAccessToken();
  assert.equal(store.readAccessToken(), null);
  assert.deepEqual(
    session.calls.get,
    [storeModule.ACCESS_TOKEN_STORAGE_KEY, storeModule.ACCESS_TOKEN_STORAGE_KEY],
  );
  assert.deepEqual(session.calls.set, [[storeModule.ACCESS_TOKEN_STORAGE_KEY, TOKEN]]);
  assert.ok(session.calls.remove.includes(storeModule.ACCESS_TOKEN_STORAGE_KEY));
  assert.equal(session.size, 0);
});

test("token is attached only as Authorization header; absent from URL and body", async () => {
  const session = recordingStorage();
  const storeModule = await loadModule("access-token-store", { sessionStorage: session });
  storeModule.accessTokenStore.storeAccessToken(TOKEN);

  const requests = [];
  const apiModule = await loadModule("api-client", {
    sessionStorage: session,
    fetch: async (input, init) => {
      requests.push({ input, init });
      return jsonResponse();
    },
  });
  const api = apiModule.createApiClient({
    accessTokenStore: storeModule.accessTokenStore,
  });

  await api.authenticatedFetch("/api/v1/interview-sessions/7");
  const request = requests[0];
  const url = String(request.input);
  const body = request.init?.body;
  assert.equal(request.init.headers.Authorization, `Bearer ${TOKEN}`);
  assert.ok(!url.includes(TOKEN), "token leaked into URL");
  assert.ok(!url.includes("?"), "unexpected query string on a token path");
  assert.ok(!(body ?? "").includes?.(TOKEN) ?? true, "body check");
  assert.equal(body, undefined, "GET must carry no body");
});

test("module never touches localStorage", async () => {
  const session = recordingStorage();
  const local = trappedStorage();
  const storeModule = await loadModule("access-token-store", {
    sessionStorage: session,
    localStorage: local,
  });
  const store = storeModule.accessTokenStore;
  store.storeAccessToken(TOKEN);
  assert.equal(store.readAccessToken(), TOKEN);
  store.clearAccessToken();
  assert.deepEqual(local.calls, [], "localStorage was accessed");
});

test("retry of the same creation operation reuses the same Idempotency-Key after a network failure", async () => {
  const session = recordingStorage();
  const storeModule = await loadModule("access-token-store", { sessionStorage: session });
  storeModule.accessTokenStore.storeAccessToken(TOKEN);

  let attempts = 0;
  const seenKeys = [];
  const apiModule = await loadModule("api-client", {
    sessionStorage: session,
    fetch: async (_input, init) => {
      attempts += 1;
      seenKeys.push(init.headers["Idempotency-Key"]);
      if (attempts === 1) {
        throw new TypeError("fetch failed: simulated network error");
      }
      return jsonResponse({ status: 201 });
    },
  });
  const api = apiModule.createApiClient({ accessTokenStore: storeModule.accessTokenStore });

  await assert.rejects(
    () => api.createInterviewSession({ targetRole: "Backend engineer", profileText: "p".repeat(10) }),
    TypeError,
    "first attempt must surface the network failure",
  );
  const retainedKey = api.getSessionCreationIdempotencyKey();
  assert.ok(retainedKey && retainedKey.length > 0, "key must be retained for retry");

  const response = await api.createInterviewSession({
    targetRole: "Backend engineer",
    profileText: "p".repeat(10),
  });
  assert.equal(attempts, 2);
  assert.equal(seenKeys[0], seenKeys[1], "retry must send the same key");
  assert.equal(api.getSessionCreationIdempotencyKey(), retainedKey);
  assert.equal(response.status, 201);
});

test("a new creation operation after explicit reset generates a different key", async () => {
  const session = recordingStorage();
  const storeModule = await loadModule("access-token-store", { sessionStorage: session });
  storeModule.accessTokenStore.storeAccessToken(TOKEN);

  let uuidCalls = 0;
  const apiModule = await loadModule("api-client", {
    sessionStorage: session,
    fetch: async () => jsonResponse({ status: 201 }),
    crypto: {
      randomUUID: () => {
        uuidCalls += 1;
        return `uuid-${uuidCalls}`;
      },
    },
  });
  const api = apiModule.createApiClient({ accessTokenStore: storeModule.accessTokenStore });
  api.resetSessionCreationIdempotencyKey();
  const firstKey = api.getSessionCreationIdempotencyKey();
  assert.equal(firstKey, "uuid-1", "fresh operation key comes from crypto.randomUUID");

  api.resetSessionCreationIdempotencyKey();
  const secondKey = api.getSessionCreationIdempotencyKey();
  assert.equal(secondKey, "uuid-2");
  assert.notEqual(firstKey, secondKey);
});

test("clear-after-delete and clear-on-unrecoverable-401; only the token key is ever written", async () => {
  // (a) deleteInterviewSession success clears the store.
  const deleteStorage = recordingStorage();
  const storeDelete = await loadModule("access-token-store", { sessionStorage: deleteStorage });
  storeDelete.accessTokenStore.storeAccessToken(TOKEN);
  const apiDeleteModule = await loadModule("api-client", {
    sessionStorage: deleteStorage,
    fetch: async () => jsonResponse({ ok: true, status: 204, json: async () => { throw new Error("no body"); } }),
  });
  const apiDelete = apiDeleteModule.createApiClient({ accessTokenStore: storeDelete.accessTokenStore });
  const deleteResult = await apiDelete.deleteInterviewSession(3);
  assert.equal(deleteResult.status, 204);
  assert.equal(deleteStorage.size, 0, "storage must be empty after delete");
  assert.deepEqual(
    deleteStorage.calls.set.map(([key]) => key),
    [storeDelete.ACCESS_TOKEN_STORAGE_KEY],
    "only the token key may ever be written",
  );

  // (b) unrecoverable 401 GRANT_INVALID clears the store.
  const invalidStorage = recordingStorage();
  const storeInvalid = await loadModule("access-token-store", { sessionStorage: invalidStorage });
  storeInvalid.accessTokenStore.storeAccessToken(TOKEN);
  const apiInvalidModule = await loadModule("api-client", {
    sessionStorage: invalidStorage,
    fetch: async () =>
      jsonResponse({
        ok: false,
        status: 401,
        json: async () => ({ code: "GRANT_INVALID" }),
      }),
  });
  const apiInvalid = apiInvalidModule.createApiClient({ accessTokenStore: storeInvalid.accessTokenStore });
  const invalidResult = await apiInvalid.authenticatedFetch("/api/v1/interview-sessions/7");
  assert.equal(invalidResult.status, 401);
  assert.equal(invalidStorage.size, 0, "storage must be cleared on unrecoverable 401");
  assert.deepEqual(
    invalidStorage.calls.set.map(([key]) => key),
    [storeInvalid.ACCESS_TOKEN_STORAGE_KEY],
  );

  // (c) unrecoverable 401 GRANT_EXPIRED clears the store too.
  const expiredStorage = recordingStorage();
  const storeExpired = await loadModule("access-token-store", { sessionStorage: expiredStorage });
  storeExpired.accessTokenStore.storeAccessToken(TOKEN);
  const apiExpiredModule = await loadModule("api-client", {
    sessionStorage: expiredStorage,
    fetch: async () =>
      jsonResponse({
        ok: false,
        status: 401,
        json: async () => ({ code: "GRANT_EXPIRED" }),
      }),
  });
  const apiExpired = apiExpiredModule.createApiClient({ accessTokenStore: storeExpired.accessTokenStore });
  const expiredResult = await apiExpired.authenticatedFetch("/api/v1/interview-sessions/7");
  assert.equal(expiredResult.status, 401);
  assert.equal(expiredStorage.size, 0);
});

test("static source scan: no console logging, no localStorage, no token in URL templates, no cookies/IndexedDB", async () => {
  const files = ["access-token-store.ts", "api-client.ts"];
  for (const file of files) {
    const source = await readFile(path.join(libDir, file), "utf8");
    // Comments legitimately document the prohibitions; strip them so the
    // scan judges code, not documentation.
    const code = transpile(source);
    assert.ok(!/\blocalStorage\b/.test(code), `${file} references localStorage`);
    assert.ok(!/console\.(log|info|debug|warn|error)/.test(code), `${file} uses console logging`);
    assert.ok(!/console\.\s*\[/.test(code), `${file} uses dynamic console access`);
    assert.ok(!/\bdocument\.cookie\b/.test(code), `${file} touches cookies`);
    assert.ok(!/\bindexedDB\b/.test(code), `${file} touches IndexedDB`);
    // No URL template may interpolate a token-ish identifier.
    assert.ok(
      !/(fetch|url|href|src)\s*=\s*`[^`]*\$\{[^}]*(token|Token|access)[^}]*\}/.test(code),
      `${file} interpolates a token into a URL template`,
    );
  }
});
