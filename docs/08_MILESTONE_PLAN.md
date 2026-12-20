# Milestone Plan

Status: Canonical v0.4
Last updated: 2026-12-19

No calendar estimate is attached. Complete and review each checkpoint before
opening the next one. Implemented order: M1 scaffold -> M0.3 canonical closure
-> M2 anonymous draft interview-session slice. M3 is the next product
milestone and is not yet opened. The shadowing pilot is deferred.

## M1 — Reproducible monorepo scaffold

**Status:** completed historical foundation evidence.

M1 established the Java 25/Spring Boot and Next.js scaffold, PostgreSQL/Flyway
and Testcontainers wiring, health/OpenAPI, safe structured logging, pinned
tooling, Compose, and independent checks. It intentionally implemented no
learner, media, shadowing, interview, provider, token, or report product
behaviour.

## M0.3 — Shadowing canonical closure

**Status:** completed historical canonical closure (v0.3).

**Objective (historical):** merge one owner-reviewed documentation/workflow
delta that made the shadowing-first product boundary canonical at v0.3.

**Scope (historical):** product brief, SRS, architecture, API/data contract,
decisions, ADR-0005, milestones, RTM, readiness, handoff, status ledgers, and
executable documentation checks. M0.3 contained no product source, dependency,
media, cloud, CI, hook, or board mutation.

**Definition of done:** the canonical documentation/workflow PR was manually
merged, and post-merge readback confirmed the canonical documents, status
ledgers, and CI result agreed. Its shadowing-first cut line was later superseded
by the owner-approved M2 interview slice in canonical v0.4 (ADR-0006).

## M2 — Anonymous draft interview-session slice

**Status:** implemented by Issues #2–#10 (all closed) and verified by the
M2 closure gate (Issue #11,
`docs/reports/issue11_checkpoint_b_review.md`).

**Objective:** deliver one full-stack, persistence-backed anonymous draft
interview-session slice with deterministic zero-cost verification.

**Scope:** high-entropy hash-only access grants with 15-minute unbound expiry;
pure-Java `InterviewSession` aggregate with owned `CandidateContext`;
Flyway V1/V2 migrations for `anonymous_access_grant` and `interview_session`
only; idempotent creation and grant binding; ownership and inclusive logical
expiry; conflict-safe context edit and freeze-once prepare; owned atomic
delete; browser token boundary (`sessionStorage` + Authorization header);
accessible setup/READY UI; and OpenAPI/ProblemDetail evidence.

**Evidence:** JUnit/MockMvc domain and API tests, PostgreSQL/Testcontainers
migrations and concurrency/rollback tests, dependency-free Node frontend
state/token/privacy tests, live compose Chromium E2E with database readbacks
and screenshots, clean-clone smoke, and dated status-ledger rows.

**Non-goals:** shadowing media/manifest/captions/playback, turns,
`ACTIVE`/`ENDED`/`ABANDONED` execution, browser voice/STT/TTS, AI providers,
reports, background purge/retention scheduling, accounts/history, scenario
packs, cloud storage, provider selection, deployment, and numeric scoring.

## M3 — Next product milestone (not yet opened)

**Status:** not opened; no backlog or implementation authorised.

M2 already delivered the Spring persistence, transactions, idempotency,
PostgreSQL/Testcontainers, and recovery evidence that v0.3 previously assigned
to M3. Any M3 scope (for example adaptive interview execution with turns,
browser voice, providers, reports, and retention cleanup) requires a separately
approved canonical delta and backlog before work starts. M3 must first define
its own observable demo, requirements, risks, and evidence plan.

## Deferred shadowing pilot

**Status:** deferred conditional later milestone; requires a separately
approved canonical delta.

If approved, this pilot would validate one active workplace/interview-English
exercise: guided imitation -> optional repetition -> independent transfer ->
reflection. Planned scope: one public read-only Spring metadata/content API,
browser-direct deterministic media and derived WebVTT, explicit start,
accessible captions, optional repetition, generation-based complete-pass
gating, transient self-attested transfer text, UI-only concealment, rights
validation, and reflection. The backend and database never carry media bytes.
FR-100–FR-109, BR-100–BR-103, NFR-050–NFR-054, and AS-09–AS-14 remain deferred
planning authority and are not M2 evidence.

## Conditional later milestones

Scenario packs, post-shadow STT, adaptive interview execution, reports,
retention scheduling, public deployment, provider integration, and portfolio
hardening are conditional later work. Each needs its own approved
requirement/design delta, backlog Issue, evidence, and human review.

## Global constraints

The no-score rule, mandatory text fallback when voice exists, fake-provider CI
default, app-controlled privacy boundary, browser-direct media boundary for
any future shadowing work, no learner-audio persistence, and zero-cost local
clean-clone operation apply throughout. A formative future pilot does not prove
learning speed, retention, pronunciation quality, or population-level
effectiveness.
