# Architecture

Status: Canonical v0.4
Last updated: 2026-12-19

## 1. Architectural goals and milestone boundary

- run locally at zero monetary cost with deterministic fixtures;
- deliver the **M2 anonymous draft interview-session slice** with a real
  Spring persistence, transaction, idempotency, ownership, and expiry boundary;
- keep `InterviewSession`, `CandidateContext`, token hashing, Flyway/V1-V2
  migrations, and safe deletion mechanically aligned;
- preserve the modular monolith and independent frontend/backend builds;
- retain the deferred shadowing pilot architecture (`com.globalready.shadowing`,
  browser-direct media, ADR-0005) without reporting it implemented; and
- retain future adaptive interview execution contracts for M3+ without
  reporting them implemented.

The current runtime implements M2 (Issues #2–#10). Architecture for the
deferred shadowing pilot and future interview execution is planning authority
only until a separately approved canonical delta opens that milestone.

## 2. M2 system context

```text
Desktop Chrome
├── Next.js setup UI (/)
├── browser token store (sessionStorage only) + fetch adapter
│      └── same-origin /api/v1 rewrite ──> Spring Boot modular monolith
│                                           ├── com.globalready.access
│                                           └── com.globalready.interview
│                                                   └── JPA/Flyway ──> PostgreSQL
└── no browser speech, media, or provider path
```

Spring owns the `/api/v1/access-grants` and `/api/v1/interview-sessions`
contracts. The backend stores only `anonymous_access_grant` and
`interview_session` rows. M2 has no account, turn, report, provider, speech,
retention scheduler, media upload, media proxy, or media database table.

### 2.1 Deferred shadowing pilot context

When separately approved, the shadowing pilot would use:

```text
Desktop Chrome
├── Next.js /practice UI
├── API adapter ── GET public exercise metadata ──> Spring Boot modular monolith
│                                                    └── com.globalready.shadowing
├── playback state machine
└── media adapter + <video>/<track>
      └── browser-direct media/caption GET/HEAD/range ──> local/static media origin
```

Spring would return public exercise metadata and content references only. The
browser, not Spring or PostgreSQL, would request media/caption bytes directly.
That pilot has no learner identity, account, anonymous token, learner
persistence, STT, AI provider, report, media upload, media proxy, or media
table. `ADR-0005` remains the authority for the deferred shadowing content and
media boundary.

## 3. Technology baseline

| Area | Decision |
|---|---|
| Repository | Existing monorepo; independently buildable backend/frontend |
| Backend | Java 25, Spring Boot, Spring MVC, modular monolith |
| M2 persistence | JPA, Flyway V1/V2, PostgreSQL, Testcontainers integration tests |
| API errors | Spring `ProblemDetail` with correlation ID and stable codes |
| Frontend | Pinned Next.js, React, TypeScript, App Router |
| M2 browser boundary | `sessionStorage` token store, Authorization-header client, same-origin `/api/v1` rewrite |
| M2 tests | JUnit/MockMvc, PostgreSQL/Testcontainers, dependency-free Node state tests, live compose Chromium E2E evidence |
| Deferred media/voice | Vitest/RTL/Playwright, browser-direct fixture media, browser speech (future only) |
| Local orchestration | Existing Docker Compose and repository verification harness |

## 4. M2 Spring interview and access boundary

M2 adds two feature packages inside the existing modular monolith:

```text
com.globalready.access
├── api                 # POST /access-grants controller and DTO
├── application         # issuance use case, token generator port
├── domain              # issued access grant
└── infrastructure      # entity, repository, SecureRandom generator, hash config

com.globalready.interview
├── api                 # owned session controller/DTOs and status codes
├── application         # create/read/edit/prepare/delete use cases/services
├── domain              # InterviewSession, CandidateContext, state/errors
└── infrastructure      # entities, repositories, embedded context
```

Boundaries:

- controllers call application use cases, not repositories;
- domain/application types do not depend on JPA or provider SDK types;
- `shared.api.InterviewProblemDetailHandler` maps stable error codes without
  echoing candidate text, tokens, hashes, or fingerprints;
- `shared.security.Sha256Hasher` stores only token/key hashes server-side;
- M2 has no provider, turn, report, speech, or media path.

## 5. M2 persistence and API contract

Flyway migrations:

- `V1__interview_sessions.sql` creates exactly `anonymous_access_grant` and
  `interview_session` with unique `token_hash`, unique `interview_session.grant_id`
  (one-to-one binding, `ON DELETE CASCADE`), `expires_at` indexes, a
  non-negative bounded `answered_turn_count` check constraint, and optimistic
  `version`;
- `V2__grant_binding.sql` adds nullable
  `session_creation_idempotency_key_hash` and
  `session_creation_request_fingerprint` to `anonymous_access_grant`.

Canonical M2 API behaviour (folded from recorded ledger deviations D-1..D-6):

- session `id` is the persisted bigint exposed as a JSON number (D-1);
- GET returns the seven-field summary only (D-4);
- PATCH and prepare return the same summary plus an eighth `version` field
  (D-2);
- DELETE replay after grant deletion returns the uniform 401 `GRANT_INVALID`
  identical to an unknown token (D-3);
- grant binding is the unique `interview_session.grant_id` FK plus V2
  idempotency metadata, with no duplicate `session_id` bookkeeping (D-5);
- foreign, unbound, nonexistent, and logically expired session reads unify to
  one non-enumerating 404 `SESSION_NOT_FOUND` (D-6).

Exact request/response shapes, error codes, and endpoint details are in
`docs/05_DATA_AND_API.md`.

## 6. M2 security, privacy, and transaction boundary

- Anonymous tokens use 256-bit `SecureRandom`, returned once and stored only as
  SHA-256 hashes; they are never placed in URLs, query strings, logs, or error
  bodies.
- The browser keeps the raw token only in `sessionStorage` under one key and
  sends it only in the Authorization header; it clears it after DELETE and on
  unrecoverable 401 responses.
- Create, edit/prepare, and delete run in short transactions. Concurrency is
  protected by a pessimistic grant lock, optimistic session `version`, unique
  constraints, and rollback-tested operations.
- The backend never logs raw tokens, idempotency keys, candidate context, or
  request bodies; public DTOs never expose hashes or fingerprints.
- M2 has no media, speech, provider, background scheduler, or physical purge
  path; deletion removes the owned session, bound grant, and idempotency
  metadata atomically.

## 7. Deferred shadowing pilot architecture (not M2)

### 7.1 Spring shadowing boundary

The deferred pilot would add `com.globalready.shadowing` inside the existing
modular monolith:

```text
com.globalready.shadowing
├── api                 # public HTTP contract and ProblemDetail mapping
├── application-domain  # read/validate available exercise contract
└── content-adapter     # versioned manifest and configured public references
```

It would load one versioned manifest, validate it before exposure, return
public exercise metadata, ordered cues, transfer/reflection fields, media
references, and rights/integrity status, reject unknown/inactive content with
correlated 404, fail closed on invalid manifests, and depend on no JPA,
Flyway, provider ports, learner identity, or media-byte transport.

### 7.2 Manifest and WebVTT authority

One machine-readable manifest would be the source of truth for exercise/cue
IDs, version, title, target role, timing, speaker, text, Vietnamese intent,
key chunks, transfer prompt, checklist, duration, asset version/hash, and
non-personal rights metadata. WebVTT would be derived and validated as a
one-to-one mapping across cue identity, order, speaker, text, timing,
duration, version, and integrity evidence. Drift fails closed.

### 7.3 Media delivery boundary and browser-direct media

- Spring response JSON would contain media/caption references but no bytes.
- The browser would fetch those references directly.
- The deterministic repository fixture would be the clean-clone and CI path.
- The deferred pilot selects no R2, GCS, Drive, CDN, object store, or hosted
  media service.
- The backend never uploads, stores, proxies, or streams media bytes.
- PostgreSQL never stores video, image, caption, or audio bytes.

A later public media origin requires a separate owner-approved decision and
ADR.

### 7.4 Deferred frontend, playback, and concealment

Planned `/practice` responsibilities would be: API adapter, playback state
machine owning generation identity, media adapter translating native events
without a second clock, guided view, transfer view, and reflection view.
Playback would use reset/start/no-forward-seek/non-stale-native-ended
semantics; forward seek, reset, source replacement, unmount, or fatal error
invalidates the active generation and keeps transfer locked. Retry creates a
new generation. Audible playback starts only after explicit learner action.

Deferred transfer concealment is UI-only: transcript, cue text, key chunks,
and reveal controls would be absent from the rendered product UI and
accessibility tree, while public API/VTT content may remain visible through
caches, developer tools, or a modified client. This is not authentication,
anti-cheat, DRM, content security, or secure erasure. The deferred pilot does
not intentionally persist, log, analytics-track, or transmit learner transfer
text and does not capture learner audio.

### 7.5 Deferred rights and integrity boundary

Real human media would be rejected unless private releases cover every
audible/visible participant and the public contract includes approved
publication scope, media-specific notice, non-personal release-record
reference, and matching hashes for the exact media, manifest, VTT, and
script/version. Private releases and identities stay outside Git.

## 8. Future adaptive interview execution architecture (M3+)

When a separately approved milestone opens turns, voice, providers, reports,
and retention, the following v0.2/v0.3 contracts remain authoritative:

- `InterviewResponseGateway` and `ReportGenerationGateway` remain the
  domain-oriented provider ports; fake providers stay default and Gemini is
  opt-in.
- The backend commits an answer or report intent before invoking a provider,
  invokes providers outside database transactions, and persists success or
  failure in a second short transaction.
- Turns are bounded to six, follow-ups consume a turn, operation-specific
  idempotency keys and request fingerprints cover start/answer/report, and
  report states remain `NOT_STARTED`, `PENDING`, `COMPLETE`, `FAILED`.
- Reports contain strengths, one to three priorities, valid evidence turn IDs,
  and improved outlines, with no numeric score or full sample answer.
- Scheduled/startup physical purge remains best-effort while the service is
  offline; timeout, retry, and model-failure recovery remain future work.
- Verification would require aggregate/state tests, Flyway/Testcontainers
  persistence tests, transaction/idempotency component tests, bearer/expiry
  API tests, deterministic fake-provider flows, and small manual
  Gemini/browser-speech evaluation.

## 9. Verification levels

| Level | Evidence |
|---|---|
| Backend JUnit/MockMvc | aggregate/domain invariants, validation, ProblemDetail codes, OpenAPI documentation, snapshot/error bodies |
| PostgreSQL/Testcontainers | clean Flyway V1/V2 migration, Hibernate validation, schema allow-lists, constraints, optimistic locking, rollback, delete cascade/transaction |
| Frontend Node tests | dependency-free state machine, token store, API client, browser adapter, static privacy scans |
| Live compose Chromium E2E | real setup/edit/prepare/delete with DB readbacks, storage/network/microphone inspection, screenshots in `docs/evidence/` |
| Smoke | clean-clone zero-key compose build/start, health, OpenAPI, frontend reachability |
| Deferred shadowing pilot | planned Vitest/React Testing Library/Playwright/content-validator/media-rights evidence only after approval |
| Future interview execution | planned fake-provider, transaction, idempotency, report-schema, and manual evaluation evidence |

## 10. ADR index

- `ADR-0001`: modular monolith and monorepo;
- `ADR-0002`: browser speech plus text-provider topology (future M3+);
- `ADR-0003`: session aggregate and 24-hour retention (M2 persistence slice implemented; future turn/report retention);
- `ADR-0004`: external provider calls outside transactions (future M3+);
- `ADR-0005`: deferred shadowing content and media boundary;
- `ADR-0006`: M2 anonymous draft interview-session slice.
