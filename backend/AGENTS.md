# Backend instructions

These instructions supplement the repository root instructions for `backend/`.

- Use Java 25, the checked-in Gradle Wrapper, Spring MVC, JPA, Flyway, and
  PostgreSQL versions already selected by the build.
- Keep the backend a package-by-feature modular monolith under
  `com.globalready`; controllers call application use cases, not repositories.
- Do not create empty layers or provider abstractions ahead of their milestone.
- Keep domain/application types independent of JPA and provider SDK types.

## M2 anonymous draft interview boundary

- The implemented M2 slice lives in `com.globalready.access` and
  `com.globalready.interview` with Flyway V1/V2 creating exactly
  `anonymous_access_grant` and `interview_session`.
- Anonymous access grants are hash-only access grants: high-entropy
  `SecureRandom` tokens returned once, stored only as SHA-256 hashes, never
  logged or placed in URLs, and expiring 15 minutes after issuance while
  unbound.
- Keep `InterviewSession` the aggregate root with owned `CandidateContext`,
  fixed `PROJECT_DEEP_DIVE` mode, fixed six-turn cap, `DRAFT -> READY`
  transitions, freeze-once context at `READY`, and `expiresAt = createdAt + 24h`
  using the injected `Clock`.
- Preserve optimistic `version`/`expectedVersion`, pessimistic grant locking
  for creation, idempotency key/fingerprint comparison, uniform non-enumerating
  404/401 behaviour, inclusive logical expiry, transactional rollback, and
  owned atomic deletion of session + grant + idempotency metadata.
- Use an injected `Clock` for time-sensitive behavior. Never log raw tokens,
  raw idempotency keys, candidate context, hashes, fingerprints, or request
  bodies.
- Follow RED -> GREEN -> REFACTOR for backend behavior. Start with the smallest
  failing domain/unit, API slice, or PostgreSQL integration test that proves
  the Issue outcome; do not mock away transactions, constraints, ownership,
  expiry, idempotency, or migration behavior that the test must establish.
- Run backend-only checks from this directory with
  `./gradlew --no-daemon check`; use the root harness for repository gates.
- Every commit that changes backend source, tests, build/runtime configuration,
  API/data contracts, or these instructions must update
  `backend/PROJECT_STATUS.md` with evidence in the same commit.

## Deferred shadowing boundary

The invariants below apply only to the deferred shadowing pilot after a
separately approved canonical delta (ADR-0005). They do not describe M2 or the
current runtime.

- The deferred `com.globalready.shadowing` module would serve a public,
  read-only exercise metadata/content contract only; it does not implement
  learner sessions.
- Spring must not transport media bytes. The backend and database never upload,
  store, proxy, stream, or persist video, image, caption, or audio bytes; the
  browser requests approved media/captions directly.
- Do not add a repository, JPA entity, Flyway migration, transaction, token,
  provider adapter, or learner persistence to the deferred shadowing module.
- Validate the manifest/content contract fail-closed and use deterministic
  fixture plus JUnit/MockMvc evidence for success, safe `ProblemDetail` errors,
  and the browser-direct boundary.

## Future adaptive interview execution boundary

- Turns, session start/end, browser voice, providers, reports, retention
  cleanup, and any new aggregate/state/transaction/idempotency/security or
  migration change are HUMAN-FIRST work only after a separately approved
  canonical delta opens that milestone.
- Keep external provider calls outside database transactions and logs free of
  sensitive content.
