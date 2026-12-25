# HANDOFFS — M2 sprint (anonymous draft interview session)

Sprint window: 2026-12-17 → 2026-12-19 (M2 delivery). Close-out follow-ups
(canonical v0.4, Issue #38, dependency maintenance) landed through 2026-12-25.
One conversation covered the whole sprint; this file is the handoff boundary
record (AGENTS.md sprint-handoff rule; the projectKV-style
`docs/HANDOFF-s<N>.md` template is not present in this repository, so the root
`HANDOFFS.md` location agreed for this sprint is used).

## What was delivered

Board-approved M2 milestone (Issues #2–#10, all CLOSED) implemented the
anonymous draft interview-session slice end to end, on `dev`:

| PR | Issue | Capability | Merge |
|---|---|---|---|
| #37 | #2 | Pure-Java `InterviewSession` aggregate: DRAFT/READY lifecycle (no FAILED), `CandidateContext` frozen once at prepare, fixed mode/turns, `expiresAt = createdAt + 24h`, inclusive effective expiry, guarded `assertAccessible`, fail-closed `rehydrate` | `8475049` |
| #39 | #3 | Flyway V1 + JPA persistence: `anonymous_access_grant` + `interview_session` (embedded context), unique `token_hash`, one-to-one `ON DELETE CASCADE`, check constraint, optimistic `@Version` | `8e65159` |
| #40 | #4 | `POST /api/v1/access-grants`: 256-bit SecureRandom token, hash-only persistence, 15-min unbound expiry, live compose E2E | `75dc369` |
| #41 | #5 | Idempotent session creation with grant binding: `Idempotency-Key`, fingerprint replay 200 / conflict 409, pessimistic grant lock, rollback atomicity; fingerprint canonicalization made injective after review round 1 | `1cc361e` |
| #42 | #6 | `GET /interview-sessions/{id}`: single authorisation discovery point, uniform non-enumerating 404 (foreign/unbound/nonexistent/expired), expiry boundary proven with row retained | `027dbb6` |
| #44 | #7 | `PATCH .../context` (optimistic `expectedVersion`, managed-entity update path closing the #39 insert-only finding) + `POST .../prepare` (freeze once, idempotent READY replay) | `7cd5b47` |
| #46 | #8 | `DELETE /interview-sessions/{id}`: session + bound grant + idempotency metadata in one transaction, rollback-proven; deleted-token replay is the safe 401 `GRANT_INVALID` | `d45e8d9` |
| #45 | #9 | Browser token boundary: sessionStorage-only store, Authorization-only api-client, idempotency-key lifecycle, dependency-free Node tests | `b773eef` |
| #48 | #10 | M2 anonymous setup flow: pure state machine + accessible view replacing the M1 page; live Playwright E2E found and fixed the missing `/api/v1` rewrite proxy and an unsubscribe bug | `d43b467` |
| #36 / #43 | — | README Compose clarity; `AGENTS.md` aligned with `529-studio/projectKV` rules | `522fe78` / `499df7a` |
| #51 | #11 | Canonical v0.4 delta: M2 = anonymous draft interview-session slice (ADR-0006), deferred shadowing (ADR-0005), D-1..D-6 folded, M2 closure gate, RTM evidence rows | `a5c0dbd` |
| #52 | #38 | Domain hardening: stepping-clock single-read tests for `prepare`/`editContext`, corrupted DRAFT rehydration + raw stored-length guards, skewed-clock rejection, named unsupported-state message, Testcontainers reload test | `98ed60f` |
| #53 / #47 / #33 | — | Dependabot updates: Spring Boot 4.2.1 / springdoc 3.3.0 / Gradle wrapper; Next 16.5.3 + React/eslint-config-next types; `@types/node` 26.6.12 (rebased on current `dev`) | `d27e73e` / `a8378fa` / `02d8e15` |

## Review gate (Issue #11 — resolved by canonical v0.4)

PR #49 merged the AI-REVIEW evidence pack (`docs/reports/
issue11_checkpoint_b_review.md`, merge `d785e13`):

- **Verdict: CHECKPOINT B PASS WITH FINDINGS** — 0 P0, 3 P1, 5 P2.
- All four harnesses exit 0 at the reviewed checkout; every M2 acceptance
  scenario maps to a named passing test; privacy/secrets sweep clean.
- The 3 P1 findings were canonical-alignment and HUMAN-FIRST: canonical v0.3
  still defined M2 as the shadowing pilot while the board-defined M2 interview
  slice was implemented and green.

PR #51 resolves those findings with the owner-approved canonical v0.4 delta
(commit `4240eea`): M2 is now the implemented anonymous draft interview-session
slice (ADR-0006), the shadowing pilot is deferred (ADR-0005), D-1..D-6 are
folded into the canonical API contract, the review gate is named the M2 closure
gate, and the RTM maps every implemented M2 requirement to named tests and
live-browser evidence. PR #51 merged at `a5c0dbd`; Issue #11 closed and M2 is
Done.

## Open work for the next conversation

1. Sprint-close bookkeeping: decide whether this file also lands as
   `docs/HANDOFF-s2.md`; update GitHub Project fields for #2–#11 and #38 if the
   board is used (requires the exact `APPROVE BOARD WRITE`; no board writes
   were made this sprint).
2. Note: the local root `.env` was edited during the sprint
   (`POSTGRES_DB=global_ready`); it is gitignored and never committed.
3. M3 is not opened; adaptive interview execution (turns, browser voice,
   providers, reports, retention scheduling) and the deferred shadowing pilot
   require a separately approved canonical delta and backlog.
4. Dependency maintenance is current as of 2026-12-25: PRs #53, #47, and #33
   are merged, no open PRs remain, and dev CI + Security scanning are green.
   Any new Dependabot PR should go through the normal review/CI/merge gate.

## Process notes (what worked, what to keep)

- Delegated review/merge authority (on record) worked: every PR got an
  independent reviewer round (≤3), merged with create-merge-commit only after
  CI 5/5 green AND live E2E evidence.
- TDD held on every issue: RED first (proven against the missing behavior),
  GREEN, refactor; ledger rows in each commit (docs-check enforces).
- Live E2E caught two unit-tested-invisible defects in #10 (missing Next
  rewrites proxy; host unsubscribe) — keep mandatory live-browser E2E for UI
  issues (#10 pattern: compose + Playwright MCP + DB readbacks + screenshots
  in `docs/evidence/`).
- One flaky CI mode remains: clean-clone smoke occasionally fails on Maven
  Central resolution of `spring-boot-buildpack-platform:4.2.0`; re-run passes
  (seen on PR #35 and the #44 dev-merge run).
- Commit single-purpose: docs-check requires each commit to carry its own
  ledger row — never split a report and its ledger row into two commits
  (cost one force-push on PR #49).

## Verification snapshot at handoff

- `dev` HEAD `02d8e15`; dev CI + Security scanning green after the #33 merge
  (and after #51, #52, #53, #47).
- Backend: **133 tests / 0 failures / 0 errors / 0 skipped** across 14 suites
  (Issue #38 hardening); Frontend: 39/0 Node tests.
- `./scripts/verify.sh docs`, `./scripts/verify.sh fast`,
  `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock ./gradlew
  --no-daemon test --rerun-tasks`, and `git diff --check` exit 0 locally; CI
  full/smoke green after each merge.
- Canonical v0.4 delta merged in PR #51 (`a5c0dbd`); Issue #38 hardening merged
  in PR #52 (`98ed60f`); dependency PRs #53/#47/#33 merged through `02d8e15`.
- No open Issues and no open PRs as of 2026-12-25.
