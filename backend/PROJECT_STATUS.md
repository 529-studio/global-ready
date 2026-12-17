# Backend Project Status

Status: M1 runtime complete; interview domain model (Issue #2) landed; access-grant/session persistence mapping (Issue #3) landed with Flyway V1/JPA and Testcontainers evidence; anonymous access-grant issuance endpoint (Issue #4) landed with hash-only persistence and API-slice evidence
Last updated: 2026-12-17

## Current capability

- Java 25 and Spring Boot 4.2.0 modular-monolith scaffold.
- Spring MVC, validation, JPA, Flyway and PostgreSQL/Testcontainers wiring.
- Actuator health and OpenAPI endpoints.
- Application health contributor reports `UP` in `zero-cost-local` mode.
- Structured ECS logging, correlation IDs and an injected UTC `Clock`.
- Pure-Java `com.globalready.interview.domain` model (Issue #2): mutable
  `InterviewSession` aggregate root with DRAFT/READY lifecycle, owned
  `CandidateContext` frozen once at prepare, fixed mode/turns/24h expiry,
  inclusive effective-expiry rejection, and field-only validation messages.
  No endpoint, token, or provider wiring yet.
- Persistence mapping (Issue #3): Flyway `V1__interview_sessions.sql` creates
  `anonymous_access_grant` and `interview_session` (embedded CandidateContext
  columns) only, with unique `token_hash`, unique one-to-one `grant_id`,
  `expires_at` indexes, optimistic `version`, and `ON DELETE CASCADE` from
  grant to session. JPA entities/repositories live in `access.infrastructure`
  and `interview.infrastructure`; Hibernate stays `validate`.
- Anonymous access-grant issuance (Issue #4): `POST /api/v1/access-grants`
  returns `201` with only `accessToken` and `unboundExpiresAt`
  (`issuedAt + PT15M` from the injected application clock), backed by the
  `access.domain`/`access.application`/`access.infrastructure`/`access.api`
  layers. Production generation is `SecureRandom` 256-bit unpadded Base64URL;
  only the SHA-256 lowercase-hex token hash is persisted into the existing
  `token_hash`/`created_at`/`expires_at` columns (no schema change). The raw
  token is never stored, logged, or echoed; issuance takes no idempotency key,
  request body, or rate limiter.
- No session binding, session authorisation, turns, report, fake gateway or
  Gemini implementation yet.

## Current delivery boundary

The backend M1 runtime is complete. Canonical v0.3 defines the next boundary as
a public, read-only Spring shadowing exercise metadata/content-contract API;
the browser, not Spring or the database, carries media bytes. No M2 endpoint,
persistence, or media transport exists yet. M2 implementation may start only
after the canonical PR is manually merged and ticket-manager Phase A receives
the exact `APPROVE BOARD WRITE` approval to create implementation-ready M2
Issues. Until then no M2 backlog is approved for M2 shadowing work. Issue #2
(interview domain model), Issue #3 (access-grant/session persistence), and
Issue #4 (grant issuance endpoint) are owner-approved in-session work; the
adaptive interview runtime (session binding, turns, report, providers) remains
future milestone work with no endpoint or provider added.

## Verification

Run from the repository root:

```bash
./scripts/verify.sh backend
./scripts/verify.sh full
./scripts/verify.sh smoke
```

## Update rule

Every commit that changes backend production code, tests, build/runtime
configuration, contracts, or backend instructions must update this file in the
same commit. Record the new capability or limitation, exact verification, and
the Issue/PR or decision reference. Never copy credentials, candidate content,
provider payloads, or environment-file values here.

## Change log

| Date | Change | Verification | Reference |
|---|---|---|---|
| 2026-12-17 | Added owner-delegated anonymous access-grant issuance (Issue #4): `POST /api/v1/access-grants` (no request body) returns `201` with exactly `accessToken` and `unboundExpiresAt` (= `issuedAt + PT15M` from the injected `applicationClock`), never grant id/hash/DB metadata. New `access.domain.IssuedAccessGrant`, `access.application.IssueGrantUseCase`/`AccessGrantService` (`@Transactional` single short save) and `TokenGenerator` port, `access.infrastructure.SecureTokenGenerator` (production `SecureRandom` 256-bit unpadded Base64URL, SHA-256 lowercase-hex hash) and `AccessGrantController`/`AccessGrantResponse` with springdoc annotations and no token example. Existing V1 columns (`token_hash`, `created_at`, `expires_at`) are reused unchanged; no migration, dependency, rate limiter, or idempotency key added. | RED: with the `@PostMapping` mapping temporarily removed, all 6 API-slice tests failed (`Status expected:<201> but was:<404>`); mapping restored afterwards. GREEN: `cd backend && ./gradlew --no-daemon check` with `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` (colima) 77 tests / 0 failures across 10 suites, including 6 `AccessGrantIssuanceIntegrationTests` (exact 201 contract fields, `expires_at == created_at + PT15M` against a `@MockitoBean` fixed Clock, distinct tokens and hashes over two issuances, `select *` column scan proving no raw token in any persisted value, OpenAPI `/api-v1/access-grants` POST documented without token-like examples, token absent from captured ECS console output) and 3 `SecureTokenGeneratorTests` (43-char Base64URL shape over 100 draws, 64-char lowercase-hex SHA-256, clock-derived `issuedAt`); `./scripts/verify.sh fast` and `./scripts/verify.sh docs` exit 0 after the ledger row was added. | Issue #4 |
| 2026-12-17 | Added owner-approved M2 persistence for `AnonymousAccessGrant` and `InterviewSession` (embedded owned `CandidateContext`, no separate profile table): Flyway `V1__interview_sessions.sql` creates only `anonymous_access_grant` (token_hash varchar(64) unique, created_at/expires_at, expires_at index) and `interview_session` (one-to-one unique grant_id FK `on delete cascade`, state/mode/answered count, target_role/profile_text/job_description_text/interview_language/feedback_language/context_frozen_at, timestamps, expires_at index, optimistic `version` default 0, check `ck_interview_session_answered_turns` enforcing `0 <= answered_turn_count <= max_turns`), no raw token/audio/turn/report/provider columns. Added JPA entities and Spring Data repositories in `access.infrastructure` and `interview.infrastructure` (discovery points only, not controller-exposed), plus `CandidateContext.rehydrate` for honest round-trip mapping. Approved physical mapping does not change the canonical model, so `docs/09_TRACEABILITY.md` needs no row edit. Idempotency hash/fingerprint columns were omitted per the approved column list; additive migration can add them later. | RED: targeted Testcontainers integration test failed to compile with 27 `cannot find symbol` errors for missing entities/repositories/migration; review-round hardening failed 2 tests (`cleanMigration...` and `answeredTurnCountCheckConstraint...`) for the missing check constraint. GREEN: `cd backend && ./gradlew --no-daemon test` with `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` (colima) 68 tests / 0 failures, including 14 persistence tests proving clean V1 migration + Hibernate `validate`, exact two-table set and exact column allow-lists for both tables, both named `expires_at` indexes per table, `ck_interview_session_answered_turns` existence and enforcement (`-1`/`7` rejected, `6` accepted), duplicate `token_hash` rejection, second session per grant rejection, optimistic version increment + stale-update rejection, READY and DRAFT domain round-trips (including grantId/version), grant/session finder coverage, grant→session cascade delete, and session delete leaving grant; `./scripts/verify.sh fast` and `./scripts/verify.sh docs` exit 0. | Issue #3 |
| 2026-12-16 | Added the pure-Java interview domain model `com.globalready.interview.domain`: `InterviewSession` aggregate root (mutable, states DRAFT/READY/ACTIVE/ENDED/ABANDONED with no FAILED, only DRAFT/READY reachable now), owned immutable `CandidateContext` frozen once at DRAFT→READY prepare with `frozenAt` from the supplied `Clock`, fixed `PROJECT_DEEP_DIVE` mode and maxTurns 6, `expiresAt = createdAt + 24h`, inclusive effective expiry check `now >= expiresAt` with EXPIRED never stored, fail-closed context validation (non-blank targetRole/profileText, FR-013 length limits 200/20000/20000, C0+C1 control-character rejection permitting tab/newline/CR before stripping, EN interview / VI feedback languages), atomic copy-on-write edits, single clock read per operation, guarded `assertAccessible` read gate, fully invariant-enforcing `rehydrate`, and domain exception messages that name fields only without echoing candidate text. No Spring/JPA/HTTP imports, no repository, migration, token, or provider wiring. | RED: `./gradlew --no-daemon test --tests 'com.globalready.interview.domain.*'` failed to compile with 164 `cannot find symbol` errors for the missing domain types, then failed 4 invariant tests against the unhardened `rehydrate`/mutation design. GREEN: domain run 47 tests / 0 failures; full `./gradlew --no-daemon test` 52 tests / 0 failures with `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` (Testcontainers PostgreSQL 18.6 via colima); `./scripts/verify.sh fast` exits 0. Review round: rehydrate rejection classes (id, expiry drift, turn count, freeze/timestamp consistency per state), length-boundary, C1 control chars, atomic-edit, single-clock, assertAccessible all covered. | Issue #2 |
| 2026-12-16 | Corrected README Docker instructions for Compose v2 and standalone Compose across startup, logs, stop, database-only, and port-change paths; backend runtime remains unchanged. | RED: `./scripts/verify.sh docs` reported the intended missing README markers. GREEN: `./scripts/verify.sh docs` exits 0; `git diff --check` exits 0. | README cross-platform fix |
| 2026-12-12 | Added Dependabot `ignore` rules for major `eslint` in `/frontend` and major `eclipse-temurin`/`node` docker image updates, because ESLint 10 crashes `eslint-plugin-react` and the JDK 27/Node 26 images break the Java 25 toolchain and the unvalidated frontend build. Backend runtime, Gradle toolchain and images are unchanged. | `./scripts/verify.sh docs`; YAML parse of `.github/dependabot.yml`; PR CI `Documentation and contracts` | PR #31 / closed #27, #28 |
| 2026-11-23 | Recorded the dependency line the merged Dependabot bumps actually left in place: Spring Boot 4.2.0, Springdoc 3.2.0 and Gradle wrapper 9.9.2; base image stays `eclipse-temurin:25`. No Java source change. | `./scripts/verify.sh docs`; `./scripts/verify.sh backend` on the merge result | PR #20 / PR #22 / PR #24 |
| 2026-11-23 | Exempted `dependabot[bot]` commits from the `PROJECT_STATUS.md` ledger requirement in `scripts/docs-check.mjs` so automated dependency PRs are not blocked on manual status-ledger edits; backend runtime remains unchanged. | `node scripts/docs-check.mjs` (`VERIFY_BASE_REF=origin/dev`); `node --test .codex/hooks/tests/hooks.test.mjs`; `./scripts/verify.sh docs` | Dependabot CI unblocking (`#14`, `#20`, `#22`) |
| 2026-08-28 | Rewrote the publish-ready README with verified application startup, local backend/frontend development, shared verification, configuration, and troubleshooting paths; backend runtime remains unchanged. | RED: `./scripts/verify.sh docs` reported the four intended missing README markers. GREEN: `./scripts/verify.sh docs` exits 0; `git diff --check` exits 0. | PR #18 / README clarity update |
| 2026-08-28 | Reconciled the M0.3 design record as adopted audit input and set the honest runtime gate: M1 backend is complete, M2 Spring metadata is ready only for backlog planning, and no M2 endpoint, persistence, or media transport exists. | `./scripts/verify.sh fast`; `./scripts/verify.sh full`; `./scripts/verify.sh docs`; `./scripts/verify.sh smoke`; `git diff --check` | Issue #17 / Task 7 |
| 2026-08-28 | Added M0.3 delivery-contract intake checks for architecture approval, executable RED/GREEN/refactor evidence, media-rights provenance, status-ledger readback, and explicit manual-merge policy; backend runtime remains M1 and no M2 endpoint, persistence, or media transport was added. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 6 |
| 2026-08-28 | Corrected the current delivery boundary so manual canonical merge and separately approved ticket-manager Phase A are explicit prerequisites for ready M2 Issues; backend runtime remains M1, no M2 backlog/product endpoint exists, and Issue #2 remains stale. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 5 fix round 1 |
| 2026-08-28 | Aligned effective repository instructions with the M2 Spring metadata/content-contract and browser-direct-media boundary; backend runtime remains M1 and no M2 endpoint, persistence, media transport, or backlog implementation exists. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 5 instruction alignment |
| 2026-08-28 | Corrected the empty media registry so no sentinel row can evade the required provenance fields; no real human media, cloud storage, or product code was added, and backend runtime remains M1. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 4 fix round 1 / D-039 |
| 2026-08-28 | Defined the fail-closed media publication and non-personal provenance gate; no real human media, cloud storage, or product code was added, and backend runtime remains M1. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / D-034, D-035, D-039 / ADR-0005 |
| 2026-08-28 | Clarified that M0.3 completes at manual canonical merge plus post-merge readback, while ticket-manager Phase A and exact board approval remain a separate prerequisite for M2 product coding; backend runtime remains M1, with no M2 backlog or product endpoint implemented. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / Task 3 fix round 1 |
| 2026-08-27 | Recorded the approved M0.3 canonical closure, M2 shadowing pilot MVP, and product-justified M3 portfolio/CV ordering; backend runtime remains M1, no M2 backlog is approved, and no M2 product endpoint exists. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / M0.3–M3 owner-approved cut lines |
| 2026-08-27 | Corrected the canonical system-context diagram so Spring receives only public exercise metadata while browser media/caption requests terminate at the deterministic or separately approved media origin; backend runtime remains M1 and no endpoint exists yet. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / ADR-0005 / Task 2 fix round 1 |
| 2026-08-27 | Defined canonical v0.3 SRS, architecture, public exercise API, and RTM for Spring metadata with browser-direct media; backend runtime remains M1 and the planned M2 GET is not implemented. | `./scripts/verify.sh docs` | Issue #17 / D-032–D-041 / ADR-0005 |
| 2026-08-27 | Established v0.3 product authority and ADR-0005 for shadowing-first, Spring metadata, direct media, privacy, rights, and M2/M3 cut lines; backend product runtime remains unchanged and M0.3 is still in progress. | `./scripts/verify.sh docs` | Issue #17 / owner-approved `docs/13_SHADOWING_FIRST_IMPLEMENTATION_PLAN.md` |
| 2026-08-27 | Preserved the owner-approved architecture/TDD instruction seed and non-canonical shadowing design input before coordinated v0.3 adoption; backend runtime remains M1. | `./scripts/verify.sh docs`; `git diff --check` | Issue #17 / M0.3 approved design seed |
| 2026-08-25 | Established human architecture authority and a RED-GREEN-REFACTOR delivery contract; no backend runtime behavior changed. | `./scripts/verify.sh docs`; `./scripts/verify.sh fast` | Owner development-style decision / `docs/12_CODEX_WORKFLOW.md` |
| 2026-08-25 | Recorded that the shadowing-first v0.3 proposal is non-canonical and blocks stale M2 backend implementation pending external audit; backend runtime is unchanged. | `./scripts/verify.sh docs` | Owner-approved audit-plan decision / `docs/13_SHADOWING_FIRST_IMPLEMENTATION_PLAN.md` |
| 2026-08-24 | Recorded the approved built-in Project intake, Backlog and Done automation; no backend runtime behavior changed. | GitHub Project workflow UI; GraphQL workflow readback | Project #1 / PR #12 |
| 2026-08-24 | Added the explicit application health contributor while retaining `/actuator/health` as the canonical endpoint. | `./scripts/verify.sh backend`; `./scripts/verify.sh full`; `./scripts/verify.sh smoke` | PR #12 |
