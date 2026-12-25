# Frontend Project Status

Status: M1 shell superseded by the M2 anonymous draft interview-session slice; Issue #9 browser access-token boundary and Issue #10 M2 anonymous setup flow (state machine, browser adapter, accessible view, page integration) implemented with dependency-free Node tests and live compose E2E evidence; canonical v0.4 aligns M2 with the implemented slice and defers shadowing
Last updated: 2026-12-19

## Current capability

- Node 24.19.0, Next.js 16.3.2 App Router, React 19.2.8 and strict TypeScript.
- M2 anonymous setup page at `/` replacing the M1 checkpoint, with same-origin
  `/api/v1/*` rewrite proxy in `next.config.ts` and truthful local/zero-cost
  messaging.
- Deterministic lint, type generation/typecheck and production build.
- Anonymous access-token boundary (Issue #9): `src/lib/access-token-store.ts`
  retains the raw bearer token in sessionStorage only under one constant key;
  `src/lib/api-client.ts` supplies Authorization-only bearer headers (never in
  URLs, bodies, or logs), reuses one session-creation Idempotency-Key per
  operation across retries (fresh key on explicit reset), clears the token
  after successful session DELETE (204) and unrecoverable 401
  GRANT_INVALID/GRANT_EXPIRED responses, and persists no CV/JD/session/error
  content. Issue #10 wires these modules into the setup flow.
- M2 anonymous setup flow (Issue #10): pure state machine in
  `src/lib/setup-flow.ts`, browser adapter in `src/lib/setup-flow-browser.ts`,
  accessible presentational view in `src/components/setup-flow-view.tsx`, and
  client host in `src/components/setup-flow.tsx`; candidate content stays in
  component/request memory only.
- No speech controls, turns, reports, shadowing `/practice` route, player, or
  media path exist.

## Current delivery boundary

M2 is the implemented anonymous draft interview-session slice (Issues #2–#10,
canonical v0.4). The frontend implements the anonymous setup/DRAFT/READY flow
with owned deletion and the browser token boundary. The shadowing pilot and
future adaptive interview execution (voice, turns, providers, reports) are
deferred and require separately approved canonical deltas and backlogs before
any frontend work starts.

## Verification

Run from the repository root:

```bash
./scripts/verify.sh frontend
./scripts/verify.sh full
./scripts/verify.sh smoke
```

## Update rule

Every commit that changes frontend production code, tests, build/runtime
configuration, visible behavior, or frontend instructions must update this
file in the same commit. Record the new capability or limitation, exact
verification, and the Issue/PR or decision reference. Never include tokens,
CV/JD content, candidate answers, provider payloads, or environment-file
values.

## Change log

| Date | Change | Verification | Reference |
|---|---|---|---|
| 2026-12-25 | Mirrored the M2 sprint handoff record at `docs/HANDOFF-s2.md` (projectKV-style path) while keeping root `HANDOFFS.md`; updated both headers and the board-bookkeeping item. Docs-only commit; frontend runtime/dependencies unchanged. | `node scripts/docs-check.mjs`; `./scripts/verify.sh docs`; `git diff --check` | M2 close-out / `docs/HANDOFF-s2.md` / `HANDOFFS.md` |
| 2026-12-25 | Finalized `HANDOFFS.md` after M2 close and dependency maintenance: recorded canonical v0.4 (PR #51), Issue #38 hardening (PR #52), and merged Dependabot PRs #53/#47/#33; removed stale open Issue #38 entry and updated snapshot to dev `02d8e15`. Frontend runtime/dependencies unchanged in this docs-only commit. | `node scripts/docs-check.mjs`; `./scripts/verify.sh docs`; `git diff --check` | M2 close-out / HANDOFFS.md / PR #51, #52, #53, #47, #33 |
| 2026-12-19 | Updated `HANDOFFS.md` at M2 close: the Issue #11 review gate is marked resolved by owner-approved canonical v0.4 (PR #51, commit `4240eea`), open work is reduced to Issue #38 and bookkeeping, and M3/deferred shadowing remain unapproved. Frontend runtime unchanged. | `node scripts/docs-check.mjs`; `./scripts/verify.sh docs`; `git diff --check` | Issue #11 / PR #51 / canonical v0.4 |
| 2026-12-19 | Canonical v0.4 delta (Issue #11 P1 resolution): redefined M2 as the implemented anonymous draft interview-session slice (Issues #2–#10; ADR-0006), deferred the shadowing pilot to a conditional later milestone (ADR-0005 remains Accepted for that deferred boundary), folded recorded API deviations D-1..D-6 into canonical contract text, renamed the review gate to the M2 closure gate, and added RTM rows mapping implemented M2 frontend/browser requirements to named Node tests and live compose Chromium E2E evidence. Updated root/backend/frontend `AGENTS.md`, both repository skills and trigger fixture, README, and obsolete status-ledger headers. Frontend runtime/source, components, and tests are unchanged (still 39/0 Node tests; M2 setup/READY view and sessionStorage token boundary). | RED (executable validation): updated docs-check v0.4 markers failed until the canonical docs, instructions, marker list, and ledgers matched; GREEN: `node scripts/docs-check.mjs` → `docs: ok (35 Markdown files, 2 skills)`, `./scripts/verify.sh docs` exit 0, `./scripts/verify.sh fast` exit 0, `git diff --check` clean. | Issue #11 / canonical v0.4 / D-042, D-043 / ADR-0006 |
| 2026-12-19 | Fixed two live-browser E2E defects found by the mandatory compose+Playwright pass (Issue #10): (1) the frontend called same-origin relative `/api/v1/...` paths but `next.config.ts` had no rewrite proxy (the #9 modules documented one that never existed), so every browser API call hit the Next server and 404'd — added an explicit `rewrites()` proxy `/api/v1/:path*` → `API_PROXY_ORIGIN` (default `http://backend:8080` for compose) keeping the token same-origin by construction; (2) the client host component subscribed to the state machine and immediately unsubscribed, so server-side creations succeeded (rows appeared in PostgreSQL) while the UI never advanced past anonymous — the subscription is now returned as the effect cleanup so React state mirrors the machine for the component's lifetime. Live E2E after the fixes (compose stack, Playwright Chromium): anonymous form → fill + submit → DRAFT view with fixed configuration (Project deep-dive, English/VI, 6 turns, 24 hours, UTC expiry timestamp), consent wording and no microphone request; PATCH edit persisted (DB `version=1`, role updated); prepare → READY badge, disabled inputs, locked wording, prepare control absent, delete present; delete → anonymous form with neutral notice, sessionStorage key count 0, DB session row and its grant gone; keyboard Tab moves through labelled controls; backend logs contain no token/candidate text. Screenshots: `docs/evidence/draft-view.png`, `docs/evidence/ready-view.png`, `docs/evidence/after-delete.png`. | `cd frontend && npm test` 39/0; `npm run check` exit 0; `./scripts/verify.sh fast` exit 0; live compose E2E steps above with DB row readbacks (`select id, state, version, target_role from interview_session` showing `5 | DRAFT | 1 | Staff Platform Engineer` before prepare, absent after delete). | Issue #10 |
| 2026-12-19 | Implemented the M2 anonymous setup flow (Issue #10) on top of the Issue #9 boundary: `src/lib/setup-flow.ts` is a pure dependency-free state machine (phases anonymous/submitting/draft/ready) that validates client-side (blank, length 200/20000/20000, control characters), issues grant → create via injected deps, tracks the optimistic version (create response carries no version → confirmed version starts at 0; PATCH/prepare responses advance it), pauses editing after a 409 SESSION_VERSION_CONFLICT (GET resync restores truthful state but never invents an expectedVersion), auto-resyncs on 409 SESSION_INVALID_STATE, clears access metadata and returns to anonymous on 401 GRANT_INVALID/GRANT_EXPIRED, 404 SESSION_NOT_FOUND, 409 GRANT_ALREADY_BOUND/IDEMPOTENCY_KEY_REUSED and after DELETE 204, retains the same creation operation (no key reset) across network failures with an explicit retry, and maps all errors to a fixed machine-safe message catalogue that never echoes server detail. `src/lib/setup-flow-browser.ts` wires the machine to fetch + the #9 store/client (grant POST anonymous; same-origin relative paths so the token never crosses origins). `src/components/setup-flow-view.tsx` is a presentational accessible view (labelled inputs, role="alert" errors, aria-busy submitting state, fixed-configuration summary with mode/turns/languages/24h expiry formatted UTC, consent wording that M2 never requests microphone access, no Start-interview control) and `src/components/setup-flow.tsx` is the client host; `src/app/page.tsx` now renders the setup flow, replacing the M1 checkpoint. Candidate content stays in component/request memory only. | RED: 12 of the 39 `node --test` state tests failed against the missing components/behaviors (ENOENT on setup-flow-view.tsx, DRAFT-not-READY after prepare, paused-editing prepare block, missing READY badge). GREEN: `cd frontend && npm test` → 39 tests / 0 fail (machine paths: submit/edit/prepare/delete/resync/error mapping/network retry/privacy under trapped storage; browser adapter: anonymous grant POST, token only under the #9 key, no candidate content ever stored, static source scan proving no console/localStorage/cookies/IndexedDB/media APIs/token-in-URL; display: labelled anonymous view, draft fixed summary, READY disabled inputs with locked wording, alert errors with recovery actions, submitting retry affordance, UTC-safe expiry formatter). `npm run check` (lint + typegen + tsc + next build) exit 0; `./scripts/verify.sh fast` exit 0; `git diff --check` clean. Live-browser compose E2E recorded in the delivery session (Playwright flow, storage/network/microphone inspection). | Issue #10 |
| 2026-12-18 | Established the browser session-token boundary as unused infrastructure: sessionStorage-only token store under one constant key, dependency-free api-client supplying Authorization-only bearer headers and operation-scoped session-creation Idempotency-Key reuse (fresh key on explicit reset), clearing after successful session DELETE (204) and unrecoverable 401 GRANT_INVALID/GRANT_EXPIRED, and no CV/JD/session-response/error-body persistence; M1 static page unchanged and no UI consumes the modules yet. Capability/limitation: token boundary proven at module level; setup-form wiring deliberately deferred to Issue #10. | RED→GREEN: `cd frontend && node --test tests/*.test.mjs` failed 7/7 on missing modules, then passed 7/7 (store/read/clear roundtrip; Authorization-header-only placement with URL/body exclusion; zero localStorage calls; same-operation Idempotency-Key reuse after simulated network failure; new-operation key separation; clear-after-DELETE and clear-on-401 with only-token-key write evidence; static source scan for console/localStorage/cookie/IndexedDB/token-in-URL). Same 7/7 inside pinned `node:24.19.0-alpine3.24` container. `npm run check` exit 0; `./scripts/verify.sh fast` → `verify: fast ok`. No live-browser E2E run — that gate lands with Issue #10's Playwright flow. | Issue #9 / feat/9-frontend-token-boundary |
| 2026-12-16 | Corrected README Docker instructions for Compose v2 and standalone Compose across startup, logs, stop, database-only, and port-change paths; frontend runtime remains unchanged. | RED: `./scripts/verify.sh docs` reported the two intended missing README markers. GREEN: `./scripts/verify.sh docs` exits 0; `git diff --check` exits 0. | README cross-platform fix |
| 2026-08-28 | Rewrote the publish-ready README with verified application startup, local backend/frontend development, shared verification, configuration, and troubleshooting paths; frontend runtime remains unchanged. | RED: `./scripts/verify.sh docs` reported the four intended missing README markers. GREEN: `./scripts/verify.sh docs` exits 0; `git diff --check` exits 0. | PR #18 / README clarity update |
| 2026-08-28 | Reconciled the M0.3 design record as adopted audit input and set the honest runtime gate: M1 frontend shell is complete, M2 `/practice` is ready only for backlog planning, and no M2 route, learner state, or media path exists. | `./scripts/verify.sh fast`; `./scripts/verify.sh full`; `./scripts/verify.sh docs`; `./scripts/verify.sh smoke`; `git diff --check` | Issue #17 / Task 7 |
| 2026-08-28 | Added M0.3 delivery-contract intake checks for architecture approval, executable RED/GREEN/refactor evidence, media-rights provenance, status-ledger readback, and explicit manual-merge policy; frontend runtime remains the M1 shell and no `/practice`, learner state, or media path was added. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 6 |
| 2026-08-28 | Corrected the current delivery boundary so manual canonical merge and separately approved ticket-manager Phase A are explicit prerequisites for ready M2 Issues; frontend runtime remains the M1 shell, no M2 backlog or `/practice` exists, and Issues #9/#10 remain stale. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 5 fix round 1 |
| 2026-08-28 | Aligned effective repository instructions with the M2 shadowing UI and browser-direct-media boundary backed by Spring metadata; frontend runtime remains the M1 shell and no `/practice`, learner state, media, or backlog implementation exists. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 5 instruction alignment |
| 2026-08-28 | Corrected the empty media registry so no sentinel row can evade the required provenance fields; no real human media, cloud storage, or product code was added, and frontend runtime remains the M1 shell. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 4 fix round 1 / D-039 |
| 2026-08-28 | Defined the fail-closed media publication and non-personal provenance gate; no real human media, cloud storage, or product code was added, and frontend runtime remains the M1 shell. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / D-034, D-035, D-039 / ADR-0005 |
| 2026-08-28 | Clarified that M0.3 completes at manual canonical merge plus post-merge readback, while ticket-manager Phase A and exact board approval remain a separate prerequisite for M2 product coding; frontend runtime remains the M1 shell, with no M2 backlog or `/practice` implementation. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 3 fix round 1 |
| 2026-08-27 | Recorded the approved M0.3 canonical closure, M2 shadowing pilot MVP, and product-justified M3 portfolio/CV ordering; frontend runtime remains the M1 shell, no M2 backlog is approved, and `/practice` does not exist. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / M0.3–M3 owner-approved cut lines |
| 2026-08-27 | Corrected the canonical system-context diagram so the browser sends only exercise metadata requests to Spring and sends media/caption requests directly to the deterministic or separately approved media origin; frontend runtime remains the M1 shell and `/practice` is not implemented. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / ADR-0005 / Task 2 fix round 1 |
| 2026-08-27 | Defined canonical v0.3 SRS, architecture, public exercise API, and RTM for Spring metadata with browser-direct media; frontend runtime remains the M1 shell and `/practice` is not implemented. | `./scripts/verify.sh docs` | Issue #17 / D-032–D-041 / ADR-0005 |
| 2026-08-27 | Established v0.3 product authority and ADR-0005 for shadowing-first, Spring metadata, direct media, privacy, rights, and M2/M3 cut lines; frontend product runtime remains unchanged and M0.3 is still in progress. | `./scripts/verify.sh docs` | Issue #17 / owner-approved `docs/13_SHADOWING_FIRST_IMPLEMENTATION_PLAN.md` |
| 2026-08-27 | Preserved the owner-approved architecture/TDD instruction seed and non-canonical shadowing design input before coordinated v0.3 adoption; frontend runtime remains M1. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / M0.3 approved design seed |
| 2026-08-25 | Established human architecture authority and a RED-GREEN-REFACTOR delivery contract; no frontend runtime behavior changed. | `./scripts/verify.sh docs`; `./scripts/verify.sh fast` | Owner development-style decision / `docs/12_CODEX_WORKFLOW.md` |
| 2026-08-25 | Recorded the non-canonical shadowing-first proposal and paused the stale interview-first frontend boundary pending external audit; frontend runtime is unchanged. | `./scripts/verify.sh docs` | Owner-approved audit-plan decision / `docs/13_SHADOWING_FIRST_IMPLEMENTATION_PLAN.md` |
| 2026-08-24 | Recorded the approved built-in Project intake, Backlog and Done automation; no frontend runtime behavior changed. | GitHub Project workflow UI; GraphQL workflow readback | Project #1 / PR #12 |
| 2026-08-24 | Established the frontend status ledger and confirmed that PR #12 changes workflow only, not product UI. | `./scripts/verify.sh frontend`; `./scripts/verify.sh full`; `./scripts/verify.sh smoke` | PR #12 |
