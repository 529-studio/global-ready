// Dependency-free unit/state tests for the M2 anonymous setup flow
// (Issue #10). They run on Node's built-in test runner via `npm test`.
//
// The production modules are TypeScript under src/lib and src/components.
// Following the Issue #9 harness pattern, the tests read the TS/TSX sources,
// strip types with the TypeScript compiler already in node_modules (no new
// dependency), and exercise the result in Node vm contexts whose globals are
// only what each test injects. No browser, no jsdom, no network; display
// semantics are checked with react-dom/server static markup only.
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
const componentDir = path.join(here, "..", "src", "components");

function transpile(source, { jsx = false } = {}) {
  return ts.transpileModule(source, {
    compilerOptions: {
      module: ts.ModuleKind.CommonJS,
      target: ts.ScriptTarget.ES2020,
      jsx: jsx ? ts.JsxEmit.ReactJSX : ts.JsxEmit.None,
      removeComments: true,
    },
  }).outputText;
}

const nodeRequire = createRequire(import.meta.url);

/**
 * Shared module runner: evaluates TS modules in one vm cache whose globals
 * are only what the test provides. Sibling src modules resolve from the same
 * cache; `react/jsx-runtime` resolves to the real installed React for TSX.
 * A throwing console proves the modules never log.
 */
function createModuleRunner(globals = {}) {
  const cache = new Map();
  async function load(directory, name, { jsx = false } = {}) {
    if (cache.has(name)) return cache.get(name);
    const source = await readFile(path.join(directory, `${name}.ts${jsx ? "x" : ""}`), "utf8");
    const js = transpile(source, { jsx });
    const exports = {};
    const moduleShim = { exports };
    const context = {
      exports,
      module: moduleShim,
      ...globals,
      require: (id) => {
        if (id === "crypto") return nodeRequire("crypto");
        if (id === "react/jsx-runtime") return nodeRequire("react/jsx-runtime");
        if (id.startsWith("./")) {
          const sibling = id.replace(/^\.\//, "").replace(/\.js$/, "");
          if (cache.has(sibling)) return cache.get(sibling);
          throw new Error(`sibling not loaded yet: ${id}`);
        }
        throw new Error(`unexpected require: ${id}`);
      },
      console: {
        log: () => {
          throw new Error("production module must not call console.log");
        },
        info: () => {
          throw new Error("production module must not call console.info");
        },
        warn: () => {
          throw new Error("production module must not call console.warn");
        },
        error: () => {
          throw new Error("production module must not call console.error");
        },
      },
    };
    cache.set(name, exports);
    vm.createContext(context);
    vm.runInContext(js, context, { filename: `${name}.ts${jsx ? "x" : ""}` });
    return exports;
  }
  return { load, cache };
}

/** Copies a vm-realm object into the test realm for deepStrictEqual. */
function plain(value) {
  return value && typeof value === "object" ? { ...value } : value;
}

/** Recording Storage mock (Issue #9 pattern): records every method call. */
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

function problem(code, status) {
  return {
    status,
    body: { type: "about:blank", title: "problem", status, detail: "SHOULD-NOT-APPEAR raw detail", code },
  };
}

const SEVEN_FIELD = {
  id: 42,
  state: "DRAFT",
  mode: "PROJECT_DEEP_DIVE",
  maxTurns: 6,
  answeredTurnCount: 0,
  createdAt: "2026-12-18T10:00:00Z",
  expiresAt: "2026-12-19T10:00:00Z",
};

const EIGHT_FIELD_V1 = { ...SEVEN_FIELD, version: 1 };

const VALID_INPUT = {
  targetRole: "Backend engineer",
  profileText: "Six years building payment APIs in Java and Spring.",
  jobDescriptionText: "Hiring for a platform team; strong REST skills.",
};

const CREATED_GRANT = {
  status: 201,
  body: { accessToken: "gr-test-token-0123456789abcdef", unboundExpiresAt: "2026-12-18T10:15:00Z" },
};

const DEP_NAMES = [
  "issueAccessGrant",
  "storeAccessToken",
  "clearAccessMetadata",
  "resetSessionCreationIdempotencyKey",
  "createSession",
  "readSession",
  "patchContext",
  "prepareSession",
  "deleteSession",
];

/** Fake dependency set; every dependency records its arguments. */
function fakeDeps(overrides = {}) {
  const calls = {
    issueAccessGrant: [],
    storeAccessToken: [],
    clearAccessMetadata: [],
    resetSessionCreationIdempotencyKey: [],
    createSession: [],
    readSession: [],
    patchContext: [],
    prepareSession: [],
    deleteSession: [],
  };
  const base = {
    issueAccessGrant: async () => CREATED_GRANT,
    storeAccessToken: () => {},
    clearAccessMetadata: () => {},
    resetSessionCreationIdempotencyKey: () => {},
    createSession: async () => ({ status: 201, body: SEVEN_FIELD }),
    readSession: async () => ({ status: 200, body: SEVEN_FIELD }),
    patchContext: async (_sessionId, _context, expectedVersion) => ({
      status: 200,
      body: { ...SEVEN_FIELD, version: expectedVersion + 1 },
    }),
    prepareSession: async () => ({ status: 200, body: EIGHT_FIELD_V1 }),
    deleteSession: async () => ({ status: 204, body: null }),
  };
  const merged = { ...base, ...overrides };
  const recorded = {};
  for (const name of DEP_NAMES) {
    const fn = merged[name];
    recorded[name] = async (...args) => {
      if (name === "storeAccessToken") calls[name].push([args[0]]);
      else if (name === "clearAccessMetadata" || name === "resetSessionCreationIdempotencyKey" || name === "issueAccessGrant") {
        calls[name].push([]);
      } else {
        calls[name].push(args);
      }
      return fn(...args);
    };
  }
  return { calls, ...recorded };
}

async function loadSetupFlow(globals = {}) {
  const runner = createModuleRunner(globals);
  const setup = await runner.load(libDir, "setup-flow");
  return { setup, runner };
}

async function createStartedFlow(overrides = {}) {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps(overrides);
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  assert.equal(flow.getState().phase, "draft");
  return { setup, deps, flow };
}

// --- Machine: initial and submit path ---

test("initial state is anonymous with empty form, no notice and no session", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);
  const state = flow.getState();
  assert.equal(state.phase, "anonymous");
  assert.equal(state.busy, null);
  assert.equal(state.notice, null);
  assert.equal(state.session, null);
  assert.equal(state.error, null);
  assert.deepEqual(plain(state.form), { targetRole: "", profileText: "", jobDescriptionText: "" });
  assert.deepEqual(deps.calls.issueAccessGrant, [], "no grant request before the candidate acts");
});

test("client validation blocks blank or oversized input before any request", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);

  flow.submit({ targetRole: "   ", profileText: "", jobDescriptionText: "" });
  await Promise.resolve();
  await Promise.resolve();
  let state = flow.getState();
  assert.equal(state.phase, "anonymous", "validation failure must not advance the flow");
  assert.deepEqual(deps.calls.issueAccessGrant, [], "no grant request on invalid input");
  assert.ok(state.fieldErrors.targetRole);
  assert.ok(state.fieldErrors.profileText);

  const oversize = "x".repeat(setup.PROFILE_TEXT_MAX_LENGTH + 1);
  flow.submit({ targetRole: "Role", profileText: oversize, jobDescriptionText: "" });
  await Promise.resolve();
  await Promise.resolve();
  state = flow.getState();
  assert.deepEqual(deps.calls.issueAccessGrant, [], "no grant request on oversized input");
  assert.match(state.fieldErrors.profileText, /20\s*000/);
  const surfaced = JSON.stringify({
    error: state.error,
    notice: state.notice,
    fieldErrors: state.fieldErrors,
  });
  assert.ok(!surfaced.includes("xxxxx"), "surfaced error text must not echo candidate content");
});

test("control characters are rejected client-side before any request", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);
  flow.submit({ targetRole: "Role\u0007", profileText: "Profile", jobDescriptionText: "" });
  await Promise.resolve();
  await Promise.resolve();
  assert.deepEqual(deps.calls.issueAccessGrant, []);
  assert.ok(flow.getState().fieldErrors.targetRole);
});

test("successful submit: grant POSTed once, token stored, session created, DRAFT summary held", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });

  assert.equal(deps.calls.issueAccessGrant.length, 1, "exactly one grant issuance");
  assert.deepEqual(deps.calls.storeAccessToken, [["gr-test-token-0123456789abcdef"]]);
  assert.equal(deps.calls.resetSessionCreationIdempotencyKey.length, 1);
  assert.equal(deps.calls.createSession.length, 1);
  assert.deepEqual(plain(deps.calls.createSession[0][0]), {
    targetRole: VALID_INPUT.targetRole,
    profileText: VALID_INPUT.profileText,
    jobDescriptionText: VALID_INPUT.jobDescriptionText,
  });

  const state = flow.getState();
  assert.equal(state.phase, "draft");
  assert.equal(state.busy, null);
  assert.equal(state.error, null);
  assert.equal(state.session.sessionId, 42);
  assert.equal(state.session.state, "DRAFT");
  assert.equal(state.session.mode, "PROJECT_DEEP_DIVE");
  assert.equal(state.session.maxTurns, 6);
  assert.equal(state.session.answeredTurnCount, 0);
  assert.equal(state.session.createdAt, "2026-12-18T10:00:00Z");
  assert.equal(state.session.expiresAt, "2026-12-19T10:00:00Z");
  assert.equal(state.session.version, 0, "create response has no version; the domain row starts at 0");
  assert.deepEqual(plain(state.savedContext), {
    targetRole: VALID_INPUT.targetRole,
    profileText: VALID_INPUT.profileText,
    jobDescriptionText: VALID_INPUT.jobDescriptionText,
  });
  assert.equal(state.form.targetRole, VALID_INPUT.targetRole);
});

test("blank optional JD is normalised to null in the create request", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ targetRole: "Role", profileText: "Profile", jobDescriptionText: "   " });
  assert.equal(deps.calls.createSession[0][0].jobDescriptionText, null);
});

test("create network failure keeps retry with the SAME operation (no key reset); retry succeeds", async () => {
  const { setup } = await loadSetupFlow();
  let attempts = 0;
  const deps = fakeDeps({
    createSession: async () => {
      attempts += 1;
      if (attempts === 1) throw new TypeError("fetch failed: simulated network error");
      return { status: 201, body: SEVEN_FIELD };
    },
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });

  let state = flow.getState();
  assert.equal(state.phase, "submitting");
  assert.equal(state.canRetryCreate, true);
  assert.equal(state.error.kind, "network");
  assert.ok(state.error.message.length > 0, "safe network message shown");

  await flow.retryCreate();
  state = flow.getState();
  assert.equal(state.phase, "draft");
  assert.equal(state.canRetryCreate, false);
  assert.equal(deps.calls.resetSessionCreationIdempotencyKey.length, 1, "retry of the same operation must not reset the key");
  assert.equal(deps.calls.issueAccessGrant.length, 1, "retry must not issue a second grant");
  assert.equal(deps.calls.createSession.length, 2);
});

test("grant-issuance failure stays anonymous and the full submit can be retried", async () => {
  const { setup } = await loadSetupFlow();
  let attempts = 0;
  const deps = fakeDeps({
    issueAccessGrant: async () => {
      attempts += 1;
      if (attempts === 1) throw new TypeError("fetch failed");
      return CREATED_GRANT;
    },
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  assert.equal(flow.getState().phase, "anonymous");
  assert.equal(flow.getState().error.kind, "network");
  assert.deepEqual(deps.calls.storeAccessToken, [], "no token stored when issuance failed");

  await flow.submit({ ...VALID_INPUT });
  assert.equal(flow.getState().phase, "draft");
  assert.equal(deps.calls.issueAccessGrant.length, 2);
});

// --- Machine: edit path ---

test("edit path: PATCH carries expectedVersion from the last confirmed state; version advances", async () => {
  const { deps, flow } = await createStartedFlow();
  const edited = {
    targetRole: "Senior backend engineer",
    profileText: "Updated profile text.",
    jobDescriptionText: "New JD.",
  };
  flow.updateForm(edited);
  await flow.saveDraft();

  assert.equal(deps.calls.patchContext.length, 1);
  assert.equal(deps.calls.patchContext[0][0], 42, "patch targets the created session id");
  assert.deepEqual(plain(deps.calls.patchContext[0][1]), edited);
  assert.equal(deps.calls.patchContext[0][2], 0, "first patch uses the post-create version 0");

  const state = flow.getState();
  assert.equal(state.phase, "draft");
  assert.equal(state.session.version, 1, "version advances from the patch response");
  assert.deepEqual(plain(state.savedContext), {
    ...edited,
    jobDescriptionText: "New JD.",
  });

  flow.updateForm({ targetRole: "Staff engineer" });
  await flow.saveDraft();
  assert.equal(deps.calls.patchContext[1][2], 1, "next patch uses the advanced version");
  assert.equal(flow.getState().session.version, 2);
});

test("save with invalid edited values is blocked client-side; the confirmed state survives", async () => {
  const { deps, flow } = await createStartedFlow();
  flow.updateForm({ targetRole: "", profileText: "kept" });
  await flow.saveDraft();
  assert.deepEqual(deps.calls.patchContext, [], "no patch on client-invalid values");
  assert.equal(flow.getState().phase, "draft");
  assert.equal(flow.getState().session.version, 0);
  assert.ok(flow.getState().fieldErrors.targetRole);
});

// --- Machine: prepare path ---

test("prepare path: blocked while unsaved changes exist; DRAFT becomes READY", async () => {
  const { deps, flow } = await createStartedFlow();
  flow.updateForm({ targetRole: "Changed but unsaved" });
  await flow.prepare();
  assert.deepEqual(deps.calls.prepareSession, [], "prepare must not freeze unsaved edits");
  assert.equal(flow.getState().phase, "draft");
  assert.ok(flow.getState().error, "a safe hint explains why prepare is blocked");

  await flow.saveDraft();
  await flow.prepare();
  assert.equal(deps.calls.prepareSession.length, 1);
  assert.equal(deps.calls.prepareSession[0][0], 42);
  const state = flow.getState();
  assert.equal(state.phase, "ready");
  assert.equal(state.session.state, "READY");
  assert.equal(state.session.version, 1);
  assert.equal(state.savedContext.targetRole, "Changed but unsaved");
});

// --- Machine: server error mapping ---

test("422 validation error: safe field-only message, DRAFT state usable, version unchanged", async () => {
  const { setup } = await loadSetupFlow();
  const failing = fakeDeps({
    patchContext: async () => problem("SESSION_CONTEXT_INVALID", 422),
  });
  const flow = setup.createSetupFlow(failing);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "Anything" });
  await flow.saveDraft();

  const state = flow.getState();
  assert.equal(state.phase, "draft", "stays in DRAFT after a validation rejection");
  assert.equal(state.error.kind, "validation");
  assert.ok(state.error.message.includes("rejected"), "safe message rendered");
  assert.ok(!state.error.message.includes("SHOULD-NOT-APPEAR"), "raw server detail must never render");
  assert.equal(state.session.version, 0, "version unchanged after rejection");
  assert.equal(state.session.sessionId, 42);
  // The flow remains usable: correcting the values and saving succeeds.
  failing.patchContext = async () => ({ status: 200, body: EIGHT_FIELD_V1 });
  flow.updateForm({ targetRole: "Corrected role" });
  await flow.saveDraft();
  assert.equal(flow.getState().phase, "draft");
  assert.equal(flow.getState().session.version, 1);
});

test("409 version conflict: safe error, saving paused, resync offers a truthful reload", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    patchContext: async () => problem("SESSION_VERSION_CONFLICT", 409),
    readSession: async () => ({ status: 200, body: SEVEN_FIELD }),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "Concurrent edit" });
  await flow.saveDraft();

  let state = flow.getState();
  assert.equal(state.phase, "draft");
  assert.equal(state.error.kind, "conflict");
  assert.ok(!state.error.message.includes("SHOULD-NOT-APPEAR"), "raw detail never rendered");
  assert.equal(state.editingPaused, true, "saving paused after a version conflict");
  assert.equal(deps.calls.readSession.length, 0, "no automatic request after the conflict");

  await flow.saveDraft();
  assert.equal(deps.calls.patchContext.length, 1, "saving stays blocked while paused");

  await flow.resync();
  state = flow.getState();
  assert.equal(deps.calls.readSession.length, 1, "explicit resync reads the owned session");
  assert.equal(state.phase, "draft");
  assert.equal(state.session.state, "DRAFT");
  assert.equal(state.session.version, null, "GET summary carries no version");
  assert.equal(state.editingPaused, true, "saving remains paused without a known version");
  assert.ok(state.notice || state.error !== null, "the paused-editing explanation is visible");
  // Prepare (no version needed) and delete remain available after resync.
  deps.prepareSession = async () => ({ status: 200, body: { ...SEVEN_FIELD, version: 2, state: "READY" } });
  await flow.prepare();
  assert.equal(flow.getState().phase, "ready");
});

test("resync after conflict that finds READY renders the READY state", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    patchContext: async () => problem("SESSION_VERSION_CONFLICT", 409),
    readSession: async () => ({ status: 200, body: { ...SEVEN_FIELD, state: "READY" } }),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "Edited elsewhere" });
  await flow.saveDraft();
  await flow.resync();
  const state = flow.getState();
  assert.equal(state.phase, "ready");
  assert.equal(state.session.state, "READY");
});

test("409 SESSION_INVALID_STATE resyncs automatically and surfaces the current state", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    prepareSession: async () => problem("SESSION_INVALID_STATE", 409),
    readSession: async () => ({ status: 200, body: { ...SEVEN_FIELD, state: "READY" } }),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  await flow.prepare();
  const state = flow.getState();
  assert.equal(deps.calls.readSession.length, 1, "invalid-state conflict triggers a resync");
  assert.equal(state.phase, "ready");
  assert.ok(state.error, "safe state-conflict message shown");
  assert.ok(!state.error.message.includes("SHOULD-NOT-APPEAR"));
});

test("401 GRANT_EXPIRED clears access metadata and returns to anonymous with a neutral notice", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    patchContext: async () => problem("GRANT_EXPIRED", 401),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "Any" });
  await flow.saveDraft();

  const state = flow.getState();
  assert.deepEqual(deps.calls.clearAccessMetadata, [[]], "access metadata cleared");
  assert.equal(state.phase, "anonymous");
  assert.equal(state.session, null);
  assert.ok(state.notice, "neutral notice shown");
  assert.ok(!state.notice.includes("GRANT_EXPIRED"), "no raw problem codes in the notice");
  assert.ok(!state.notice.includes("gr-test-token"), "no token in the notice");
});

test("404 SESSION_NOT_FOUND clears access metadata and returns to anonymous neutrally", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    prepareSession: async () => problem("SESSION_NOT_FOUND", 404),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  await flow.prepare();
  assert.deepEqual(deps.calls.clearAccessMetadata, [[]]);
  assert.equal(flow.getState().phase, "anonymous");
  assert.ok(flow.getState().notice);
  assert.ok(!flow.getState().notice.includes("SESSION_NOT_FOUND"));
});

// --- Machine: delete path ---

test("delete: 204 clears access metadata and returns to anonymous; next submit uses a fresh key", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  await flow.deleteSession();

  assert.equal(deps.calls.deleteSession.length, 1);
  assert.equal(deps.calls.deleteSession[0][0], 42);
  assert.deepEqual(deps.calls.clearAccessMetadata, [[]], "metadata cleared after delete");
  const state = flow.getState();
  assert.equal(state.phase, "anonymous");
  assert.equal(state.session, null);
  assert.ok(state.notice, "neutral confirmation shown");

  await flow.submit({ ...VALID_INPUT });
  assert.equal(deps.calls.resetSessionCreationIdempotencyKey.length, 2, "each new creation operation resets the key");
  assert.equal(deps.calls.createSession.length, 2);
});

test("delete network failure keeps the draft usable and retries safely", async () => {
  const { setup } = await loadSetupFlow();
  let attempts = 0;
  const deps = fakeDeps({
    deleteSession: async () => {
      attempts += 1;
      if (attempts === 1) throw new TypeError("fetch failed");
      return { status: 204, body: null };
    },
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  await flow.deleteSession();
  assert.equal(flow.getState().phase, "draft");
  assert.equal(flow.getState().error.kind, "network");

  await flow.deleteSession();
  assert.equal(flow.getState().phase, "anonymous");
});

test("save network failure keeps values and the retry succeeds", async () => {
  const { setup } = await loadSetupFlow();
  let attempts = 0;
  const deps = fakeDeps({
    patchContext: async () => {
      attempts += 1;
      if (attempts === 1) throw new TypeError("fetch failed");
      return { status: 200, body: EIGHT_FIELD_V1 };
    },
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "Network save" });
  await flow.saveDraft();
  assert.equal(flow.getState().phase, "draft");
  assert.equal(flow.getState().error.kind, "network");
  assert.equal(flow.getState().form.targetRole, "Network save", "values kept after failure");

  await flow.saveDraft();
  assert.equal(flow.getState().error, null);
  assert.equal(flow.getState().session.version, 1);
});

test("409 on create clears metadata and returns to anonymous with a neutral notice", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    createSession: async () => problem("GRANT_ALREADY_BOUND", 409),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  assert.deepEqual(deps.calls.clearAccessMetadata, [[]]);
  const state = flow.getState();
  assert.equal(state.phase, "anonymous");
  assert.ok(state.notice, "neutral already-bound notice shown");
  assert.ok(!state.notice.includes("GRANT_ALREADY_BOUND"));
});

test("malformed session response is refused safely with no session rendered", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    createSession: async () => ({
      status: 201,
      body: { id: 42, state: "DRAFT", mode: "PROJECT_DEEP_DIVE" }, // missing fields
    }),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  const state = flow.getState();
  assert.notEqual(state.phase, "draft", "a malformed body must never become a session view");
  assert.equal(state.session, null);
  assert.equal(state.error.kind, "unexpected");
  assert.ok(!state.error.message.includes("SHOULD-NOT-APPEAR"));
});

test("unexpected server status maps to a safe error and keeps the draft", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    patchContext: async () => problem("SOMETHING_ELSE", 500),
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "Any" });
  await flow.saveDraft();
  const state = flow.getState();
  assert.equal(state.phase, "draft");
  assert.equal(state.error.kind, "unexpected");
  assert.ok(!state.error.message.includes("SHOULD-NOT-APPEAR"));
});

// --- Machine: privacy under a trapped storage environment ---

test("machine and browser deps never log and never touch forbidden storage", async () => {
  const trappedLocalStorage = {
    getItem: () => {
      throw new Error("localStorage touched");
    },
    setItem: () => {
      throw new Error("localStorage touched");
    },
    removeItem: () => {
      throw new Error("localStorage touched");
    },
    clear: () => {
      throw new Error("localStorage touched");
    },
  };
  const { setup } = await loadSetupFlow({ localStorage: trappedLocalStorage });
  const deps = fakeDeps();
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  flow.updateForm({ targetRole: "No storage writes" });
  await flow.saveDraft();
  await flow.prepare();
  await flow.deleteSession();
  assert.equal(flow.getState().phase, "anonymous");
});

// --- Browser dependency adapter over the Issue #9 boundary ---

async function loadBrowserStack(fetchImpl) {
  const session = recordingStorage();
  const runner = createModuleRunner({ sessionStorage: session, fetch: fetchImpl });
  const storeModule = await runner.load(libDir, "access-token-store");
  await runner.load(libDir, "api-client");
  const browser = await runner.load(libDir, "setup-flow-browser");
  return { session, storeModule, browser };
}

test("browser deps: grant POST has no Authorization header, token lands only under the #9 key", async () => {
  const requests = [];
  const { session, storeModule, browser } = await loadBrowserStack(async (input, init) => {
    requests.push({ input, init });
    return {
      ok: true,
      status: 201,
      headers: { get: () => null },
      json: async () => CREATED_GRANT.body,
    };
  });
  const apiClient = nodeRequire("react-dom/server") && null;
  void apiClient;
  const deps = browser.createBrowserSetupFlowDeps({
    accessTokenStore: storeModule.accessTokenStore,
  });
  const grant = await deps.issueAccessGrant();
  assert.equal(grant.status, 201);
  assert.equal(grant.body.accessToken, CREATED_GRANT.body.accessToken);
  assert.equal(requests[0].input, "/api/v1/access-grants");
  assert.equal(requests[0].init.method, "POST");
  const headers = requests[0].init.headers ?? {};
  assert.ok(!headers.Authorization, "grant issuance is anonymous");
  assert.ok(!String(requests[0].input).includes("gr-test-token"), "token never in URL");

  deps.storeAccessToken(CREATED_GRANT.body.accessToken);
  assert.equal(storeModule.accessTokenStore.readAccessToken(), CREATED_GRANT.body.accessToken);
  assert.deepEqual(
    session.calls.set.map(([key]) => key),
    [storeModule.ACCESS_TOKEN_STORAGE_KEY],
    "only the #9 token key is ever written",
  );

  const result = await deps.createSession({ ...VALID_INPUT, jobDescriptionText: null });
  assert.equal(result.status, 201);
  const sessionRequest = requests[1];
  assert.equal(sessionRequest.input, "/api/v1/interview-sessions");
  assert.equal(sessionRequest.init.headers.Authorization, `Bearer ${CREATED_GRANT.body.accessToken}`);
  assert.ok(sessionRequest.init.headers["Idempotency-Key"], "session creation carries the idempotency key");
  assert.ok(!String(sessionRequest.input).includes(CREATED_GRANT.body.accessToken), "token never in URL");
  const body = JSON.parse(sessionRequest.init.body);
  assert.equal(body.targetRole, VALID_INPUT.targetRole);
  assert.ok(!("jobDescriptionText" in body), "blank JD omitted from the create body");

  await deps.clearAccessMetadata();
  assert.equal(storeModule.accessTokenStore.readAccessToken(), null);
  assert.equal(session.size, 0);
});

test("browser storage never receives candidate content through the full flow", async () => {
  const { session, storeModule, browser } = await loadBrowserStack(async () => ({
    ok: true,
    status: 204,
    headers: { get: () => null },
    json: async () => null,
  }));
  const deps = browser.createBrowserSetupFlowDeps({
    accessTokenStore: storeModule.accessTokenStore,
  });

  deps.storeAccessToken("gr-token");
  await deps.issueAccessGrant();
  await deps.createSession({ ...VALID_INPUT, jobDescriptionText: null });
  await deps.patchContext(42, VALID_INPUT, 0);
  await deps.prepareSession(42);
  await deps.deleteSession(42);
  await deps.clearAccessMetadata();

  const storedValues = session.calls.set.map(([, value]) => value);
  assert.ok(storedValues.every((value) => !value.includes(VALID_INPUT.profileText)), "profile text never stored");
  assert.ok(storedValues.every((value) => !value.includes(VALID_INPUT.jobDescriptionText)), "JD text never stored");
  assert.ok(storedValues.every((value) => !value.includes(VALID_INPUT.targetRole)), "target role never stored");
  assert.equal(session.calls.clear.length, 0, "clear() must never be used; only the token key is removed");
});

test("static source scan: setup modules never log, touch forbidden storage, or use media APIs", async () => {
  const files = [
    path.join(libDir, "setup-flow.ts"),
    path.join(libDir, "setup-flow-browser.ts"),
    path.join(componentDir, "setup-flow-view.tsx"),
    path.join(componentDir, "setup-flow.tsx"),
  ];
  for (const file of files) {
    const source = await readFile(file, "utf8");
    const code = transpile(source, { jsx: file.endsWith(".tsx") });
    assert.ok(!/\blocalStorage\b/.test(code), `${file} references localStorage`);
    assert.ok(!/console\.(log|info|debug|warn|error)/.test(code), `${file} uses console logging`);
    assert.ok(!/console\.\s*\[/.test(code), `${file} uses dynamic console access`);
    assert.ok(!/\bdocument\.cookie\b/.test(code), `${file} touches cookies`);
    assert.ok(!/\bindexedDB\b/.test(code), `${file} touches IndexedDB`);
    assert.ok(
      !/getUserMedia|mediaDevices|SpeechRecognition|webkitSpeechRecognition|AudioContext/.test(code),
      `${file} references media/speech APIs`,
    );
    assert.ok(!/\.setItem\(/.test(code), `${file} writes browser storage directly`);
    assert.ok(
      !/(fetch|url|href|src|action)\s*[=:]\s*`[^`]*\$\{[^}]*(token|Token|access)[^}]*\}/.test(code),
      `${file} interpolates a token into a URL`,
    );
  }
});

// --- Display semantics via dependency-free static markup (no RTL available) ---

const noops = {
  updateForm: () => {},
  submit: async () => {},
  retryCreate: async () => {},
  saveDraft: async () => {},
  prepare: async () => {},
  deleteSession: async () => {},
  resync: async () => {},
};

async function renderView(state) {
  const runner = createModuleRunner();
  await runner.load(libDir, "setup-flow");
  const view = await runner.load(componentDir, "setup-flow-view", { jsx: true });
  const React = nodeRequire("react");
  const { renderToStaticMarkup } = nodeRequire("react-dom/server");
  return renderToStaticMarkup(React.createElement(view.SetupFlowView, { state, actions: noops }));
}

test("anonymous view: labelled controls, submit action, privacy and consent copy", async () => {
  const { setup } = await loadSetupFlow();
  const html = await renderView(setup.initialSetupState());
  assert.ok(html.includes('type="text"'), "target role input rendered");
  assert.ok(html.includes("Target role"), "visible label for target role");
  assert.ok(html.includes("profile"), "profile field present");
  assert.ok(html.includes("Job description"), "optional JD field present");
  assert.ok(html.includes("session storage"), "token privacy wording present");
  assert.ok(html.includes("microphone"), "no-microphone consent statement present");
  assert.ok(!/disabled(=|>|\s)/.test(html.replace(/-disabled/g, "")), "anonymous inputs are enabled");
  assert.ok(!html.includes("Prepare session"), "no prepare control before a session exists");
  assert.ok(!html.includes("Start interview"), "no M3 start control anywhere");
});

test("draft view: fixed summary, editable inputs, prepare and delete actions", async () => {
  const { flow } = await createStartedFlow();
  const html = await renderView(flow.getState());
  assert.ok(html.includes("Project deep-dive"), "fixed mode shown");
  assert.ok(html.includes("English"), "interview language shown");
  assert.ok(html.includes("Vietnamese"), "feedback language shown");
  assert.ok(html.includes("19 Dec 2026"), "expiry date rendered from the response");
  assert.ok(html.includes("24 hours"), "24-hour notice shown");
  assert.ok(html.includes("6"), "six-turn cap shown");
  assert.ok(html.includes("Prepare session"), "prepare action available");
  assert.ok(html.includes("Delete draft"), "delete action available");
  assert.ok(html.includes("microphone"), "consent wording remains visible in DRAFT");
});

test("ready view: inputs disabled, prepare absent, delete present, context locked", async () => {
  const { flow } = await createStartedFlow();
  await flow.prepare();
  const html = await renderView(flow.getState());
  assert.ok(html.includes("READY"));
  assert.ok(/disabled/.test(html), "inputs disabled in READY");
  assert.ok(!html.includes("Prepare session"), "no prepare control once READY");
  assert.ok(html.includes("Delete draft"), "delete remains available");
  assert.ok(html.includes("locked") || html.includes("Locked"), "context-locked wording present");
  assert.ok(!html.includes("Start interview"), "no M3 start control");
});

test("error states render an alert with the safe message and recovery actions", async () => {
  const { flow } = await createStartedFlow();
  flow.updateForm({ targetRole: "Unsaved" });
  await flow.prepare(); // blocked: dirty
  const blockedHtml = await renderView(flow.getState());
  assert.ok(blockedHtml.includes('role="alert"'), "blocked-prepare hint uses an alert region");

  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    patchContext: async () => problem("SESSION_VERSION_CONFLICT", 409),
  });
  const flow2 = setup.createSetupFlow(deps);
  await flow2.submit({ ...VALID_INPUT });
  flow2.updateForm({ targetRole: "Any" });
  await flow2.saveDraft();
  const conflictHtml = await renderView(flow2.getState());
  assert.ok(conflictHtml.includes('role="alert"'));
  assert.ok(!conflictHtml.includes("SHOULD-NOT-APPEAR"), "raw server detail never rendered");
  assert.ok(conflictHtml.includes("Check current session"), "recovery action offered");
});

test("submitting view: busy status and retry affordance after network failure", async () => {
  const { setup } = await loadSetupFlow();
  const deps = fakeDeps({
    createSession: async () => {
      throw new TypeError("fetch failed");
    },
  });
  const flow = setup.createSetupFlow(deps);
  await flow.submit({ ...VALID_INPUT });
  const html = await renderView(flow.getState());
  assert.ok(/aria-busy="true"/.test(html), "busy region marked for assistive tech");
  assert.ok(html.includes("Try again"), "retry affordance after uncertain create");
  assert.ok(html.includes("reus"), "retry wording explains the same safe request is reused");
});

test("expiry formatter renders UTC safely and hides malformed values", async () => {
  const runner = createModuleRunner();
  await runner.load(libDir, "setup-flow");
  const view = await runner.load(componentDir, "setup-flow-view", { jsx: true });
  assert.equal(view.formatExpiryUtc("2026-12-19T10:00:00Z"), "19 Dec 2026, 10:00 UTC");
  assert.equal(view.formatExpiryUtc("not-a-date"), "");
  assert.equal(view.formatExpiryUtc(""), "");
});
