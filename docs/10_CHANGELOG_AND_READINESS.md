# Changelog and Implementation Readiness

Status: Canonical v0.4
Date: 2026-12-19

## 1. v0.1 -> v0.2 changes

### Product

- Reframed from commercial/private-alpha validation to a zero-cost Java/Spring
  portfolio project.
- Made the owner the primary user; removed the tester gate and product-growth
  metrics.
- Fixed one `PROJECT_DEEP_DIVE` mode and a maximum of six turns.
- Fixed English interview output and Vietnamese feedback.
- Removed account/history, mode/difficulty/duration selection, transcript
  correction, weakest-question retry, usefulness rating, numeric score, and
  full sample answer.

### Voice and providers

- Removed direct provider WebRTC, backend audio relay, temporary audio storage,
  provider browser credentials, `VoiceSessionGateway`, and
  `TranscriptGateway`.
- Selected Chrome speech recognition and browser speech synthesis with
  mandatory text/visible-prompt fallback.
- Reduced backend ports to `InterviewResponseGateway` and
  `ReportGenerationGateway`.
- Made deterministic fake adapters default and Gemini opt-in.

### Domain and lifecycle

- Replaced `CandidateSubject` and reusable `CandidateProfile` with
  session-owned `CandidateContext`.
- Made `InterviewSession` the aggregate root.
- Split session lifecycle from report lifecycle.
- Session states are `DRAFT -> READY -> ACTIVE -> ENDED|ABANDONED`, with
  effective `EXPIRED`.
- Report states are `NOT_STARTED -> PENDING -> COMPLETE|FAILED`.
- Moved context freeze from “after start” to `READY`.
- Defined two answered turns as minimum report evidence.

### Persistence, API, and reliability

- Removed duplicated transcript-segment persistence; ordered turns are the
  final transcript.
- Removed the client-facing interviewer-output write endpoint.
- Defined answer-first persistence and two short transactions around provider
  calls.
- Defined operation-specific idempotency keys and request fingerprints.
- Defined anonymous bearer token issuance, hash-only storage, one-session
  binding, and expiry.
- Replaced 30-day/indefinite policies with one fixed session TTL of 24 hours.
- Distinguished immediate logical expiry from best-effort physical purge.

### Milestones

- M1 was the mechanical scaffold only.
- The former M2 was the first human-first Java domain checkpoint.
- The former M3 proved one answer and provider-failure recovery before broad
  multi-turn/report work.
- Public hosting and rate limiting were conditional, not completion blockers.

## 2. v0.2 -> v0.3 changes

### Product and delivery order

- Changed the active product loop to guided imitation, optional repetition,
  independent transfer, and reflection for workplace/interview English.
- Defined M0.3 as one canonical/workflow-only delta with no product source.
- Defined M2 as the shadowing pilot MVP: one Spring metadata/content-contract
  endpoint plus browser-direct deterministic media, transient transfer, and
  reflection.
- Defined M3 as the first portfolio/CV MVP, with persistence, transactions,
  idempotency, PostgreSQL/Testcontainers, security/privacy, and recovery only
  where the owner decision justifies that persisted capability.
- Moved scenario packs, post-shadow STT, adaptive interview, reports,
  retention/deletion, deployment, and portfolio hardening to conditional later
  milestones.

### Owner decisions adopted

| ID | Adopted v0.3 authority |
|---|---|
| D-032 | Shadowing uses guided imitation, optional repetition, independent transfer, and reflection. |
| D-033 | M2 includes a public read-only Spring shadowing metadata/content-contract API. |
| D-034 | Browsers fetch media/captions directly; backend and database carry no media bytes. |
| D-035 | One versioned manifest is authoritative and WebVTT is derived and bijection-validated. |
| D-036 | Repetition is optional in M2. |
| D-037 | A reset/start/no-forward-seek/current native-ended generation gates transfer. |
| D-038 | M2 learner text is transient; privacy is app-controlled and source concealment is UI/accessibility-tree only. |
| D-039 | Real human media is fail-closed on releases, rights, notice, record ID, and multi-artifact hashes. |
| D-040 | M2 is the pilot MVP and M3 is the portfolio/CV MVP. |
| D-041 | M2 frontend evidence uses Vitest, React Testing Library, and one focused Playwright Chromium flow. |

ADR-0005 records the shadowing content, browser-direct media, manifest/WebVTT,
playback-generation, transient privacy, UI-only concealment, and no-migration
boundary. In v0.4 that boundary governs the deferred shadowing pilot.

### External audit disposition

| Finding | v0.3 closure |
|---|---|
| GR-A01 | Kept Spring metadata in the planned pilot and made product-justified persistence/transaction evidence the portfolio gate. |
| GR-A02 | Replaced fixed controlled repetition with optional repetition. |
| GR-A03 | Replaced percentage/tolerance coverage with generation-based reset/start/no-forward-seek/native-ended semantics; speaking remains self-attested. |
| GR-A04 | Scoped privacy to intentional application behaviour and documented the browser/OS boundary. |
| GR-A05 | Defined transcript/source hiding as product-UI/accessibility-tree concealment, never security, anti-cheat, or DRM. |
| GR-A06 | Added private releases, explicit rights, media notice, non-personal record ID, hashes, and deterministic-fixture fallback. |
| GR-A07 | Coordinated canonical documents, workflow contracts, status ledgers, validation, and historical guidance. |
| GR-A08 | Limited evidence to an owner formative pilot without learning-speed, retention, pronunciation, or population claims. |
| GR-A09 | Made one manifest authoritative and WebVTT derived with bijection validation. |
| GR-A10 | Added browser transport, generation lifecycle, media error, MIME/range, and clean-clone evidence boundaries. |
| GR-A11 | Added captions, non-colour speaker semantics, keyboard/focus/error/reduced-motion checks, and live-region restraint. |
| GR-A12 | Left exact symbols, reducer internals, codec, media budget, provider, and rendering optimisation to later approved Issues. |
| GR-A13 | Removed stale Issues #2–#11 from active M2 selection pending a separately approved backlog migration. |

## 3. v0.3 -> v0.4 changes

Owner-approved canonical delta closing the Issue #11 canonical-alignment
findings after the implemented M2 slice on `dev`:

- Redefined **M2** as the implemented **anonymous draft interview-session
  slice** (Issues #2–#10): hash-only anonymous access grants, aggregate
  `InterviewSession`/`CandidateContext`, Flyway V1/V2 persistence, idempotent
  creation and grant binding, ownership and inclusive logical expiry,
  conflict-safe edit/prepare freeze, owned atomic deletion, browser token
  boundary, and accessible setup/READY UI (D-042).
- Moved the **shadowing pilot** (FR-100–FR-109, BR-100–BR-103, NFR-050–NFR-054,
  AS-09–AS-14) to a **deferred** conditional later milestone requiring a
  separately approved delta; ADR-0005 remains Accepted and governs that
  deferred boundary.
- Added **ADR-0006** for the M2 anonymous draft interview-session slice and
  indexed it in architecture §10.
- Folded recorded API deviations **D-1..D-6** into canonical contract text and
  D-043 (JSON-number ids, write responses returning `version`, uniform 404,
  deleted-token DELETE replay as 401 `GRANT_INVALID`, unique `grant_id` binding
  with V2 idempotency columns).
- Renamed the ambiguous review gate to **M2 closure gate** (retaining
  Checkpoint B as the historical M0.3 closure).
- Added RTM rows mapping every implemented M2 interview requirement to named
  backend/frontend tests and live-browser evidence; marked deferred shadowing
  and future execution rows explicitly.
- Updated repository instructions (root/backend/frontend `AGENTS.md`), skills,
  docs-check markers, and historical annotations; corrected stale status-ledger
  headers in both `backend/PROJECT_STATUS.md` and `frontend/PROJECT_STATUS.md`.
- Updated M3 framing: v0.3's "first Spring persistence/portfolio cut" goal was
  delivered by M2; M3 is now the next milestone and is not yet opened.

## 4. Explicit sign-offs incorporated

The v0.2 session/report state split, context freeze, anonymous-token,
no-raw-audio, six-turn, report-schema, no-score, fake-provider, and zero-cost
rules apply to M2 where implemented (session states, context freeze,
anonymous hash-only token, fixed 24h expiry, no raw audio, fake/no-provider
CI) and otherwise remain future-scoped. The owner also approved D-032 through
D-043, ADR-0005 (deferred boundary), ADR-0006 (implemented M2 slice), the
media-rights gate for any real human media, HUMAN-FIRST
architecture/privacy/security decisions, RED/GREEN/REFACTOR evidence, human
review, and manual merge with no auto-merge.

## 5. Remaining decisions and blockers

No unresolved product or architecture decision blocks **M2 closure**. M2
implementation and live E2E evidence are complete; the Issue #11 canonical
alignment is resolved by this v0.4 delta. Real human media remains blocked
until its rights/provenance gate passes and the deferred shadowing pilot is
approved. Opening M3, adaptive interview execution, voice/STT, providers,
reports, retention scheduling, a public storage provider, or the deferred
shadowing pilot requires separate owner decisions, canonical deltas, and
approved backlogs.

## 6. v0.4 readiness checklist

- [x] Product Brief, decisions, SRS, architecture, API/data, open questions,
  milestone rules/plan, RTM, changelog, and M1 handoff agree on M1 ->
  M0.3 (historical) -> M2 implemented -> M3 not opened -> deferred shadowing.
- [x] D-042/D-043 and ADR-0006 define the M2 slice and recorded API contract.
- [x] M2 implemented requirement rows map to named tests and live evidence;
  deferred shadowing rows are explicitly not M2.
- [x] Hash-only anonymous tokens, uniform 404/401 behaviour, inclusive expiry,
  optimistic versioning, idempotent creation, and owned safe deletion are
  documented in canonical contract text.
- [x] Shadowing pilot media/content/rights boundaries remain documented only
  as deferred authority; no `/practice` or media path is claimed.
- [x] No paid provider, cloud credential, public hosting, or real-media
  network dependency is required for clean clone or normal CI.
- [x] HUMAN-FIRST architecture review, executable RED/GREEN evidence, status
  ledgers, human review, and manual merge are explicit.
- [x] Stale ledger headers and ambiguous checkpoint labels are corrected.

## 7. Gate result

**CANONICAL v0.4 READY; M2 IMPLEMENTED SLICE**

The canonical specification now matches the implemented M2 checkout and the
Issue #11 review evidence. M2 closure does not implement or authorise M3,
adaptive interview execution, voice/STT, providers, reports, retention
scheduling, or the deferred shadowing pilot.

## 8. Implementation evidence boundary

The M2 runtime is present on `dev` at the Issue #2–#10 merges (backend 122
tests / 0 failures across 14 suites; frontend 39/0 Node tests; live compose
Playwright E2E evidence in `docs/evidence/{draft-view,ready-view,after-delete}.png`;
all verify modes exit 0). `docs/11_M1_IMPLEMENTATION_HANDOFF.md` preserves the
2026-08-24 M1 generation limitations as dated history. M1 remains the
historical scaffold boundary; M2 evidence is recorded in the status ledgers
and `docs/reports/issue11_checkpoint_b_review.md`.
