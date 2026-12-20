# Product Brief

Status: Canonical v0.4
Last updated: 2026-12-19

## 1. Product statement

Global-Ready is a zero-cost portfolio and relearning project for a Vietnamese
software developer. The **M2 anonymous draft interview slice** implements the
first product slice: the browser obtains a hash-only anonymous access grant,
creates a persisted `DRAFT` `InterviewSession` with owned `CandidateContext`
(target role, pasted CV/project text, and optional job description), reviews
the fixed configuration and 24-hour expiry, edits the draft context with
optimistic concurrency, freezes it once at `READY`, and deletes the owned
session and grant safely.

The deferred shadowing pilot remains a conditional later direction: help the
learner follow `guided imitation -> optional repetition -> independent transfer -> reflection`
over one public reference exercise with browser-direct media, without numeric
scoring or speech-verification claims. Adaptive interview execution (turns,
browser voice, AI providers, reports, and retention cleanup) remains future
scope.

## 2. Why this project exists

The primary goal is a zero-cost portfolio and relearning project that should:

- restore practical Java and Spring Boot skills after a long gap;
- demonstrate aggregate modelling, PostgreSQL/Flyway persistence, optimistic
  locking, idempotency, ownership, logical expiry, safe deletion, and
  privacy-preserving token handling in the M2 slice;
- demonstrate browser/API boundary tests and manual end-to-end verification
  before expanding into later milestone behaviour;
- produce a project the owner can explain and defend in an interview; and
- replace a weaker capstone entry on the CV only after the implementation and
  evidence are real.

## 3. Primary learner

The owner is the primary learner: a Vietnamese software developer who can read
technical English but hesitates when explaining work, clarifying requirements,
giving a status update, disagreeing in review, or answering an interview
question. An optional secondary learner is a Vietnamese fresher or junior
developer with the same practice need.

No account, team, recruiter, or long-term history model is required for the
current slice.

## 4. Active core loop

```text
anonymous grant -> create DRAFT session -> review/edit context -> prepare READY -> delete owned session
```

1. The browser requests one anonymous access grant; the raw token is returned
   once and stored only in `sessionStorage`.
2. The browser creates one `DRAFT` session bound to that grant with a fixed
   mode, six-turn cap, and `expiresAt = createdAt + 24 hours`.
3. The candidate reviews the fixed configuration and consent wording and may
   edit target role, CV/project text, and optional job description while the
   session is `DRAFT`.
4. Preparation validates and freezes the context once, moving the session to
   `READY`; repeated preparation returns the existing result without mutation.
5. The candidate may delete the owned session and bound grant atomically.

### Deferred shadowing loop

The previously planned shadowing loop (deferred):

```text
guided imitation -> optional repetition -> independent transfer -> reflection
```

This pilot is **deferred** to a conditional later milestone that requires a
separately approved canonical delta. It is not part of M2 and no shadowing
route, manifest, media, or playback code exists. When approved, the system
would observe reference playback only, never claim speech verification, and
keep transcript hiding as UI-only concealment. Public API, WebVTT, caches, and
developer tools may still expose source content.

## 5. Product principles

1. **Evidence before expansion:** complete and verify one small persisted slice
   before adding turns, providers, reports, media, or STT.
2. **Evidence before claims:** formative owner evidence may guide the next
   milestone but does not prove universal learning effectiveness.
3. **No scoring:** no numeric score, pronunciation score, or hiring-readiness
   claim is part of the product promise.
4. **Small and defensible:** prefer one complete flow over broad features.
5. **Privacy by enforceable boundary:** M2 never intentionally puts raw access
   tokens, candidate context, or request bodies in URLs, logs, analytics, or
   storage other than the existing browser token boundary. Candidate context
   is persisted only in the owned session row until access expiry or deletion.
6. **Zero-cost default:** a clean clone and deterministic verification require
   no paid service, cloud credential, or hosted media provider.
7. **Learning value matters:** backend and frontend code should remain simple
   enough for the owner to trace and explain.

## 6. Milestone cut lines

### M2 — Anonymous draft interview-session slice

M2 is implemented by Issues #2–#10 and verified through the M2 closure gate
(Issue #11). It includes:

- high-entropy hash-only anonymous access grants with 15-minute unbound expiry;
- a pure-Java `InterviewSession` aggregate root with owned `CandidateContext`;
- Flyway V1/V2 migrations for `anonymous_access_grant` and
  `interview_session` only;
- idempotent session creation with grant binding and request fingerprints;
- ownership and inclusive logical-expiry enforcement on reads and writes;
- conflict-safe draft context edit and freeze-once `READY` preparation;
- owned atomic deletion of session, grant, and idempotency metadata;
- a browser token boundary restricted to `sessionStorage` and Authorization
  headers; and
- an accessible anonymous setup and `READY` frontend flow with live-browser
  end-to-end evidence.

M2 excludes:

- shadowing pilot media, manifests, captions, playback gating, or `/practice`;
- speech-to-text (STT), microphone capture, speech synthesis, speech
  verification, raw audio, and pronunciation assessment;
- interview turns, `ACTIVE`/`ENDED`/`ABANDONED` transitions, AI providers,
  prompts, reports, background cleanup, and retention scheduling;
- accounts, cross-session history, scenario packs, and content marketplaces;
- deployment, cloud SDKs, signed URL services, and public hosting; and
- selection or configuration of an object-storage provider or CDN.

### M3 portfolio/CV MVP

M3 is the next product milestone and is **not yet opened**. The former v0.3
M3 goal — first product-justified Spring persistence, transactions,
idempotency, PostgreSQL/Testcontainers, security/privacy, and recovery
evidence — was delivered by M2. Any M3 scope (for example adaptive interview
execution with browser voice, turns, providers, reports, and cleanup) requires
its own separately approved canonical delta and backlog before implementation.

### Deferred shadowing pilot

The shadowing pilot is a conditional later milestone, not M2. Its content,
media boundary, rights/integrity gate, and planned requirement IDs (FR-100–
FR-109, BR-100–BR-103, NFR-050–NFR-054, AS-09–AS-14) remain documented as
deferred authority and require a separately approved delta before any work
starts.

## 7. M2 closure gate rubric

After the implemented M2 slice, the owner records:

- the M2 closure gate result with no open P0 or P1 findings;
- truthful README and Compose startup instructions;
- live-browser evidence of the anonymous setup, edit, prepare, and delete flow
  against real PostgreSQL row readbacks; and
- the dated verification evidence in both `PROJECT_STATUS.md` ledgers.

This gate confirms delivery and evidence quality. It does not prove learning
speed, retention, pronunciation quality, or population-level effectiveness.

## 8. Engineering and portfolio acceptance

M2 is successful when:

1. the owner can run the application from a clean clone without a paid
   dependency or cloud credential;
2. Spring serves only the documented M2 interview/access API contract with
   Flyway V1/V2 migrations and no provider, turn, report, media, or STT path;
3. anonymous tokens are hash-only server-side and confined to
   `sessionStorage` and Authorization headers in the browser;
4. ownership, inclusive logical expiry, idempotent creation, conflict-safe
   context edit/prepare, and owned deletion are proven by deterministic
   JUnit/MockMvc/Testcontainers and Node tests;
5. the live compose flow proves the real browser boundary with database
   readbacks and no token or candidate text in logs; and
6. the owner can explain the M2 request flow, state transitions, transaction
   boundaries, privacy limitations, and recovery strategy.

These are portfolio criteria, not claims of product-market fit or learning
superiority.

## 9. Key risks and fallbacks

| Risk | Required fallback |
|---|---|
| Anonymous token leaks through URL, log, or browser storage | Keep tokens in `sessionStorage` and Authorization headers only; clear on delete and unrecoverable 401; fail closed on schema drift. |
| Candidate context leaks into logs or error bodies | Log metadata only; ProblemDetail errors never echo candidate text, tokens, hashes, or fingerprints. |
| Concurrent edits/creates corrupt state | Optimistic `version` with `expectedVersion`, pessimistic grant lock, unique constraints, and rollback-tested transactions. |
| Expired or foreign sessions leak existence | Uniform non-enumerating 404 for foreign/unbound/nonexistent/expired sessions; inclusive `now >= expiresAt` rejection. |
| Migration or rehydration drift | Flyway V1/V2 with Hibernate `validate`, schema allow-list tests, and fail-closed `rehydrate`. |
| Scope expands into deferred shadowing or interview execution | Stop; require a separately approved canonical delta, ADR, and backlog. |
| Portfolio claims outrun backend evidence | Treat verified M2 evidence as the basis for claims; do not claim unimplemented milestones. |
