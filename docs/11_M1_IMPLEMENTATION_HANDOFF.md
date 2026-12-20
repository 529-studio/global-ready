# M1 Implementation Handoff

Status: Scaffold generated; local Docker gate pending  
Date: 2026-08-24  
Authority: progress record only; current requirements are in canonical v0.4 documents

## Scope completed

- Java 25 / Spring Boot 4.1.1 Gradle backend with MVC, validation, Actuator, JPA, Flyway, PostgreSQL, Springdoc, virtual threads, injected UTC `Clock`, structured logs, and correlation IDs.
- Next.js 16.3.2 App Router frontend with a minimal M1 checkpoint page.
- Exact dependency and container-image pins, Gradle Wrapper, `.nvmrc`, lockfile, environment example, Dockerfiles, Compose, and independent GitHub Actions jobs.
- Testcontainers PostgreSQL 18.6 wiring, context test, database/Flyway integration test, and correlation-ID unit tests.
- No session, turn, report, provider, token, or speech domain implementation.

## Verification evidence in the generation environment

| Gate | Result |
|---|---|
| Backend production sources compile with Java 25 | Passed |
| Backend test sources compile with Java 25 | Passed |
| `CorrelationIdFilterTests` | Passed: 2 tests |
| Frontend ESLint | Passed |
| Next route-type generation | Passed |
| TypeScript `--noEmit` | Passed |
| Next production build | Passed |
| Compose and CI YAML parsing | Passed |
| Full Spring context + PostgreSQL Testcontainers | Not run: Docker unavailable in generation environment |
| `docker compose config` semantic validation | Not run: Docker Compose unavailable in generation environment |

The PostgreSQL 18 volume target is `/var/lib/postgresql`. Do not change it to the pre-18 `/var/lib/postgresql/data` path.

## Owner acceptance commands

Run from the repository root on a machine with JDK 25, Node 24, and Docker:

```bash
cp .env.example .env
docker compose config
docker compose --profile app config
docker compose up -d postgres

cd backend
./gradlew check

cd ../frontend
npm ci
npm run check
```

Then verify:

- `http://localhost:8080/actuator/health` returns an up status while the backend is running;
- `http://localhost:8080/api-docs` returns OpenAPI JSON;
- `http://localhost:3000` renders the M1 page;
- stopping and recreating the PostgreSQL container retains a deliberately created test database object through the named volume.

## Review before M2

This 2026-08-24 review list is retained as generation history; the addendum
below supersedes its former M2 boundary.

- Explain why M1 contains no empty domain entities or repositories.
- Review every dependency and confirm it has a near-term M2/M3 use.
- Confirm no request body, token, CV, JD, answer, or provider payload is logged.
- Confirm the fake-provider path will remain the clean-clone default.
- Keep M2 domain modelling owner-led and use AI for critique/tests rather than unattended aggregate generation.

## Next gate

M1 becomes fully accepted when the Docker-backed commands pass and the owner
has reviewed the scaffold. The current next-delivery boundary is defined by the
dated addendum below rather than the former anonymous-draft-session plan.

## 2026-08-27 addendum

The tables above preserve the exact limitations of the 2026-08-24 generation
environment: Docker-backed Testcontainers and Compose semantic validation were
not run in that environment. Later verification did not rewrite that dated
fact.

Subsequent repository evidence closed the M1 acceptance gap:

- PR #12 status-ledger evidence records successful backend, frontend, full,
  and isolated clean-clone smoke verification;
- the Issue #17 audit baseline
  `29732f9d3198e3f1a66149051dee0cb552f3f63d` records green backend, frontend,
  documentation/contracts, and clean-clone smoke CI; and
- M1 still contains no shadowing, learner, interview, provider, token, report,
  or other product-domain behaviour.

### M2 — Anonymous draft interview-session slice

Canonical v0.3 once planned the shadowing pilot as M2. Canonical v0.4
supersedes that cut line: the implemented M2 milestone is the **anonymous
draft interview-session slice** (Issues #2–#10) — hash-only anonymous access
grants, the pure-Java `InterviewSession`/`CandidateContext` aggregate, Flyway
V1/V2 persistence, idempotent creation and grant binding, ownership and
logical expiry, conflict-safe context edit/prepare, owned atomic deletion, the
browser token boundary, and the accessible anonymous setup/READY UI. The
shadowing pilot is deferred to a conditional later milestone requiring a
separately approved canonical delta; the backend and database still carry no
media bytes.

M3 remains a future product milestone and is not yet opened. The v0.3 goal of
first product-justified Spring persistence, transactions, idempotency,
PostgreSQL/Testcontainers, security/privacy, and recovery evidence was
delivered by M2. M1 remains the historical scaffold boundary; M2 evidence is
recorded in the status ledgers and
`docs/reports/issue11_checkpoint_b_review.md`.

## 2026-12-19 addendum — canonical v0.4

Canonical v0.4 records the M2 canonical-alignment delta closing the Issue #11
P1 findings: M2 is the implemented anonymous draft interview-session slice
(ADR-0006), the shadowing pilot and its requirements are deferred (ADR-0005
governs that deferred boundary), the API contract folds recorded deviations
D-1..D-6, the RTM maps implemented M2 requirements to named tests and live
evidence, and the review gate is named the M2 closure gate. No M1 historical
rows above were rewritten.
