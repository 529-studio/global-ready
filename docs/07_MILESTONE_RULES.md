# Milestone Execution Rules

Status: Canonical v0.4
Last updated: 2026-12-19

## 1. Core rules

1. Work one milestone at a time and keep the repository buildable.
2. Do not implement a later milestone's abstraction “for future use.”
3. Map each task and acceptance test to requirement IDs and approved ADRs.
4. Owner approval precedes every architecture, public-contract, security,
   privacy, or media-rights change.
5. Production behaviour records RED -> GREEN -> REFACTOR evidence. Documentation
   and configuration work uses executable validation when practical.
6. Every real human asset passes the media-rights gate before it is merged.
7. Keep normal CI independent of Gemini, paid services, public hosting, and
   real-media network dependencies; fake providers and deterministic fixtures
   remain the default.
8. Keep privacy, error handling, observability, accessibility, and the mandatory
   text fallback with the feature that needs them. No milestone may introduce
   learner-audio persistence or a numeric score.
9. One Issue maps to one branch and one PR. Every commit updates the applicable
   backend and/or frontend status ledger with exact verification evidence.
10. Human review and manual merge are mandatory. Auto-merge never runs.
11. Material deviations require a current canonical delta or ADR before merge.

## 2. Required milestone shape

Every milestone records:

- objective and observable demo;
- requirements covered;
- prerequisites;
- backend/frontend/data tasks;
- automated and manual tests;
- privacy and observability;
- definition of done;
- non-goals;
- risk/fallback;
- `HUMAN-FIRST`, `AI-REVIEW`, and `AI-IMPLEMENT` labels.

## 3. Definition of done baseline

A milestone is done only when:

- its acceptance scenarios pass;
- both applications still build independently;
- relevant migrations are versioned;
- core domain rules have tests;
- API documentation reflects implemented behaviour;
- errors use stable ProblemDetail codes;
- no secret or sensitive content appears in normal logs;
- no live Gemini call occurs in CI;
- docs and ADRs reflect material changes;
- the owner can explain the implemented request flow.

## 4. Scope-control gate

Before accepting a task, ask:

1. Which current canonical requirement or approved ADR requires it?
2. Does it help the current milestone's demo?
3. Can the fake-provider path test it?
4. Does it add a new service, framework, account model, audio pipeline, or long-term data?

If answers are missing, defer it.

## 5. AI usage labels

### HUMAN-FIRST

- state transitions and aggregate behaviour;
- validation and use-case orchestration;
- JPA transaction boundaries;
- idempotency/expiry/ownership rules;
- provider port design;
- core JUnit tests.

### AI-REVIEW

- explain or critique an owner implementation;
- enumerate edge cases;
- review concurrency/security;
- suggest modern Java after a baseline exists.

### AI-IMPLEMENT

- Gradle/Next/Docker/CI scaffold;
- formatting and static-analysis configuration;
- OpenAPI and actuator wiring;
- synthetic fixtures and approved fake adapters;
- repetitive DTO/UI wiring;
- documentation.

## 6. Review checkpoints

- **Checkpoint A — M1 scaffold:** reproducible foundation and no product domain.
- **Checkpoint B — M0.3 canonical closure (historical):** completed
  documentation/workflow-only delta with owner review and manual merge; no
  product source.
- **M2 closure gate — anonymous draft interview-session slice:** completed for
  Issues #2–#10 and closed via Issue #11. Verifies hash-only access grants,
  Flyway V1/V2 schema and constraints, ownership and uniform non-enumerating
  404, inclusive logical expiry, idempotent creation/replay/conflict,
  conflict-safe edit/prepare freeze, owned atomic deletion, browser token
  boundary, live compose Chromium E2E, and clean-clone smoke. This gate replaces
  the former ambiguous “Checkpoint B” label and requires no open P0/P1 finding.
- **Checkpoint D — M3 portfolio/CV (future):** M3 is not opened. M2 already
  delivered Spring persistence, transactions, idempotency, PostgreSQL/
  Testcontainers, and recovery evidence, so any M3 scope needs its own
  separately approved canonical delta before a backlog or code starts.
- **Deferred shadowing pilot checkpoint:** one browser-direct-media exercise,
  transient transfer/reflection, deterministic fixture, media-rights gate, and
  owner go/no-go only after a separately approved canonical delta.
- **Conditional later checkpoints:** scenario packs, post-shadow STT, adaptive
  interview execution, reports, retention/deletion, and portfolio hardening
  only after separately approved product/design deltas.

Review each checkpoint before starting the next one. No M3 or deferred-milestone
product Issue starts for M2/M3 work until its separately approved canonical
delta or backlog is in place. M2 is closed; the deferred shadowing pilot and
M3 remain unapproved.

## 7. CV rule

Global-Ready may support portfolio/CV claims based on verified M2 evidence
(persistence, transactions, idempotency, ownership, expiry, security) and later
demonstrated milestones. Do not claim users, scale, accuracy, pronunciation
quality, learning efficacy, or cost savings without evidence.
