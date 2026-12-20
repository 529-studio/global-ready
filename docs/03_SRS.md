# Software Requirements Specification

Product: Global-Ready
Status: Canonical v0.4
Last updated: 2026-12-19
Audience: Owner, implementation assistant, reviewer

## 1. Purpose

This SRS defines the zero-cost Global-Ready product contract. The active M2
baseline in v0.4 is the **M2 anonymous draft interview-session slice**
implemented by Issues #2–#10: hash-only anonymous access grants, a pure-Java
`InterviewSession` aggregate with owned `CandidateContext`, PostgreSQL/Flyway
persistence (V1/V2), idempotent session creation and grant binding, ownership
and inclusive logical-expiry reads and writes, conflict-safe context edit and
prepare freeze, owned atomic deletion, a browser token boundary, and an
accessible setup/READY UI. M2 has no turns, browser STT, AI provider, report,
background retention scheduler, or shadowing media path.

The shadowing pilot (FR-100–FR-109, BR-100–BR-103, NFR-050–NFR-054, AS-09–
AS-14) is **deferred** to a conditional later milestone requiring a separately
approved canonical delta. The retained adaptive interview execution
requirements (start, turns, voice, providers, reports, cleanup) are a
**future M3+ contract**. Requirements marked `MUST` form the relevant milestone
baseline.

## 2. Definitions

| Term | Meaning |
|---|---|
| Shadowing exercise | Deferred: a versioned public contract containing exercise metadata, ordered speaker cues, media/caption references, a transfer prompt, reflection checklist, and rights/integrity metadata. |
| Playback generation | Deferred: one reset-scoped media attempt whose events become stale when a new generation begins or the source is invalidated. |
| Independent transfer | Deferred: a response to a related prompt without source content in the product UI or accessibility tree; speaking is self-attested and text is transient. |
| UI concealment | Deferred: removal of source text and reveal controls from the rendered product UI and accessibility tree; it is not authentication, DRM, anti-cheat protection, or content secrecy. |
| Candidate context | Target role, pasted CV/project text, and optional pasted job description owned by one session. Implemented in M2. |
| Turn | Future execution: one English interviewer prompt followed by one candidate answer. A follow-up is another turn. |
| Final transcript | Future execution: the final candidate answer text persisted on a turn; interim browser STT text is not included. |
| Session | One anonymous project deep-dive interview and its owned context, turns, and report. M2 persists the draft session and context only. |
| Access grant | An anonymous bearer token used to create and access one session; it is not an account. Implemented in M2. |
| Provider | Future execution: a text-generation implementation behind an internal gateway, either fake or Gemini. |
| Report | Future execution: Vietnamese feedback grounded in completed turns, with English improved outlines. |
| Logical expiry | Immediate rejection of reads and writes when current time is at or after `expiresAt`. Implemented in M2. |
| Physical purge | Future retention: cascade deletion performed by cleanup when the application is running. |

## 3. Actors and boundaries

### 3.1 M2 anonymous draft interview-session slice

- **Candidate:** requests an anonymous access grant, creates one `DRAFT`
  session, reviews fixed configuration and expiry, edits the owned context,
  prepares `READY`, and deletes the owned session.
- **Browser:** stores the raw token only in `sessionStorage`, sends it only in
  the `Authorization` header, renders the accessible setup/READY view, clears
  the token on deletion or unrecoverable 401, and never persists candidate
  text outside request memory.
- **Spring backend:** owns the public access-grant and owned-session API,
  bearer authorisation, domain transitions, ProblemDetail errors, and
  transaction boundaries.
- **PostgreSQL:** stores exactly two application tables,
  `anonymous_access_grant` and `interview_session`, only through Flyway V1/V2
  and JPA.

M2 has no account, turn, STT, AI provider, report, retention scheduler,
media/caption transport, or `/practice` route. Browser/vendor speech
processing, media, and provider calls are absent from M2.

### 3.2 Deferred shadowing pilot

When separately approved, the shadowing pilot would use a **Learner** who
follows a reference, optionally repeats it, completes independent transfer,
and reflects; a **Browser** that requests metadata from Spring, fetches
media/captions directly from a deterministic local or approved public origin,
owns playback state and transient learner input; a **Spring backend** that
serves only the public exercise metadata/content contract; and a **Media
origin** that supplies fixtures or approved public assets. The deferred pilot
has no learner account, anonymous token, attempt persistence, STT, AI
provider, report, or backend/database media-byte path. Application-controlled
privacy covers intentional persistence, logging, analytics, and transmission;
UI concealment covers only the product UI and accessibility tree.

### 3.3 Future adaptive interview execution (M3+)

When separately approved, the **Candidate** performs and reviews an interview;
the **Browser** performs speech recognition/synthesis and renders the UI; the
**Backend** owns access, state, persistence, orchestration, expiry, and
provider calls; and a **Text AI provider** generates prompts and reports from
bounded untrusted inputs. The browser or its vendor may process microphone
input; Global-Ready itself must not upload or persist raw audio.

## 4. Primary journeys

### UJ-01 — Create and prepare a draft session (M2, implemented slice)

1. The candidate opens the application and the browser receives an anonymous
   access grant with a 15-minute unbound expiry.
2. The candidate supplies a target role, pasted CV/profile text, and optional
   pasted job description.
3. The system creates one `DRAFT` session bound to the grant with fixed mode
   `PROJECT_DEEP_DIVE`, a six-turn cap, and fixed 24-hour expiry.
4. The UI shows the context summary, fixed configuration, consent wording,
   and 24-hour expiry notice.
5. The candidate may edit the draft context with optimistic version checking
   while the session remains `DRAFT`.
6. The candidate explicitly prepares the session; the backend validates and
   freezes the context and transitions to `READY`. Repeating prepare in
   `READY` returns the existing result without mutation.
7. The candidate may delete the owned session; the backend removes the
   session, its bound access grant, and idempotency metadata atomically.

Future execution steps not in M2: microphone permission, starting an `ACTIVE`
session, first prompt, turns, ending, and reports belong to §4 UJ-02/UJ-03 and
require a separately approved execution milestone.

### UJ-02 — Complete a turn (future execution M3+)

1. Browser speaks one interviewer prompt.
2. Candidate answers through Chrome speech recognition or text.
3. Interim STT text is displayed only in browser memory.
4. Frontend submits final answer text once.
5. Backend commits the answer before calling the text provider.
6. Backend returns the next grounded prompt, or clearly reports a retryable provider failure while preserving the answer.

### UJ-03 — End and review (future execution M3+)

1. Candidate ends early or the sixth answered turn reaches the cap.
2. Sessions with at least two answered turns become `ENDED`; shorter sessions become `ABANDONED`.
3. Candidate requests report generation for an `ENDED` session.
4. System returns a grounded report or an independently retryable report failure.
5. Candidate can delete the whole session immediately.

### UJ-100 — Shadow, transfer, and reflect (deferred shadowing pilot)

1. The learner opens `/practice` and the browser loads one available public
   shadowing exercise contract from Spring.
2. The browser fetches reference media and derived WebVTT directly from the
   configured deterministic public origin.
3. The learner explicitly starts reference playback.
4. Guided imitation identifies the active speaker and target developer cue
   from the media/WebVTT clock; repetition, pausing, backward seeking, and
   supported rate changes are optional.
5. Transfer unlocks only after a new playback generation resets to the
   beginning, starts, is not forward-seeked, and receives its own native
   `ended` event.
6. During transfer, source text and reveal controls are absent from the product
   UI and accessibility tree.
7. The learner self-attests speaking completion or submits non-empty transient
   text; the system does not claim speech verification.
8. Source content returns with the four-part reflection checklist: Context,
   Decision or action, Reasoning or evidence, and Result or next step.

This journey is deferred and must not be treated as M2 implementation or
evidence.

## 5. Functional requirements

### 5.1 M2 anonymous draft interview-session slice (implemented)

#### 5.1.1 Anonymous access and persistence

- **FR-001 MUST:** The system shall issue a high-entropy anonymous access token without requiring an account or invite code.
- **FR-002 MUST:** An unbound access grant shall expire after 15 minutes, bind to at most one interview session, and authorise only that session after binding.
- **FR-004 MUST:** The candidate shall be able to delete the owned session and all dependent context, idempotency metadata, and access grant; turns and report do not exist in M2 and remain future-scoped.
- **FR-005 MUST:** The application shall never persist raw audio, audio blobs, audio URLs, or browser interim transcript text; M2 has no audio or STT path.
- **FR-006 MUST:** The system shall set session `expiresAt` once at creation to `createdAt + 24h`.
- **FR-007 MUST:** Every owned read and write shall reject a logically expired session even if physical purge has not yet run.

#### 5.1.2 Candidate context

- **FR-010 MUST:** The candidate shall provide a non-blank target role.
- **FR-011 MUST:** The candidate shall paste non-blank CV, profile, or project text.
- **FR-012 MUST:** The candidate may paste a job description.
- **FR-013 MUST:** The system shall validate blank input, configured length limits, control characters, and malformed requests before persistence or provider use.
- **FR-015 MUST:** Candidate context shall be editable only while the session is `DRAFT`.
- **FR-016 MUST:** Candidate context shall become immutable when the session enters `READY`.

#### 5.1.3 Session configuration and lifecycle

- **FR-020 MUST:** The MVP shall use the fixed mode `PROJECT_DEEP_DIVE`.
- **FR-021 MUST:** The session shall define at most six turns; each follow-up counts toward that cap. M2 stores the fixed cap; turn execution is future-scoped.
- **FR-022 MUST:** The MVP shall not expose mode, difficulty, or duration selectors.
- **FR-023 MUST:** Before preparation, the UI shall show the context summary, fixed mode, turn cap, language behaviour, and expiry notice.
- **FR-024 MUST:** A newly created session shall be `DRAFT`.
- **FR-025 MUST:** The backend shall enforce the approved state-transition table and reject invalid transitions with `409 Conflict`. In M2 the implemented transitions are creation to `DRAFT` and `DRAFT -> READY`; later transitions are future-scoped.

### 5.2 Deferred shadowing pilot (not M2)

- **FR-100 MUST:** The browser shall load one available public shadowing exercise contract from Spring without learner identity or attempt persistence.
- **FR-101 MUST:** Audible reference playback shall start only after an explicit learner action.
- **FR-102 MUST:** Guided imitation shall identify the active speaker and target developer cue from the media/WebVTT clock.
- **FR-103 MUST:** The learner may pause, move backward, change supported rate, and optionally repeat reference material without a mandatory replay count.
- **FR-104 MUST:** Transfer shall unlock only after a playback generation is reset to the beginning, started, not forward-seeked, and completed by a non-stale native ended event.
- **FR-105 MUST:** A forward seek, reset, source replacement, unmount, or fatal media error shall invalidate the current playback generation.
- **FR-106 MUST:** During transfer, transcript, cue text, key chunks, and reveal controls shall not be rendered or exposed in the product accessibility tree.
- **FR-107 MUST:** The learner shall complete transfer through speaking self-attestation or non-empty transient text; the system shall not claim speech verification.
- **FR-108 MUST:** After transfer completion, the source and four-part reflection checklist shall become available.
- **FR-109 MUST:** Media/caption loading failures shall keep transfer locked and provide truthful retry or fatal-error guidance.

### 5.3 Future adaptive interview execution (M3+)

The following requirements preserve the approved interview contract for future
execution slices. They are not implemented by M2.

#### 5.3.1 Consent, context grounding, and provider boundaries

- **FR-003 MUST:** The UI shall show consent before microphone capture, stating that Global-Ready stores no audio and that browser/vendor speech processing may occur.
- **FR-014 MUST:** Interview prompts and reports shall not assert candidate experience absent from the supplied context or completed answers.

#### 5.3.2 Ending, turn cap, and status

- **FR-026 MUST:** The candidate may end an `ACTIVE` session at any time.
- **FR-027 MUST:** Ending with two or more answered turns shall produce `ENDED`; ending with fewer shall produce `ABANDONED`.
- **FR-028 MUST:** The sixth accepted answer shall end the session automatically without generating a seventh prompt.
- **FR-029 MUST:** Session and report state shall be queried independently.

#### 5.3.3 Device readiness and browser voice

- **FR-030 MUST:** The UI shall request microphone permission only after an explicit user action.
- **FR-031 MUST:** The UI shall distinguish denied, unavailable, unsupported, and runtime microphone/STT failures and show recovery guidance.
- **FR-032 MUST:** Text input shall be available for every candidate answer, including when speech recognition is unavailable.
- **FR-033 MUST:** The browser shall offer interviewer speech through `speechSynthesis`; visible interviewer text shall remain available when TTS fails.
- **FR-034 SHOULD:** The setup flow should provide a short microphone/STT test before starting.

#### 5.3.4 Interview execution and recovery

- **FR-040 MUST:** The system shall present one interviewer prompt at a time.
- **FR-041 MUST:** The frontend shall submit only final candidate answer text and its input source, never raw audio.
- **FR-042 MUST:** The UI shall expose at least `READY`, `LISTENING`, `PROCESSING`, `SPEAKING`, `COMPLETED`, and `ERROR` states.
- **FR-043 MUST:** Every generated next prompt shall be grounded in immutable candidate context, the current answer, previous completed turns, or the project deep-dive objective.
- **FR-044 MUST:** Candidate context and answers shall be delimited as untrusted data in provider prompts and shall not be treated as system instructions.
- **FR-045 MUST:** The backend shall commit a valid final answer before invoking the provider for the next prompt.
- **FR-046 MUST:** The backend shall not hold a database transaction open across a provider network call.
- **FR-047 MUST:** When next-prompt generation fails, the accepted answer shall remain stored and the operation shall expose a retryable state without creating a duplicate turn.
- **FR-048 MUST:** Successful replay of the same answer operation and idempotency key shall return the existing result.
- **FR-049 MUST:** Reusing an idempotency key with a different request payload shall return a conflict.
- **FR-050 MUST:** Provider timeouts and retries shall be bounded. Only transient failures may retry, and a server-provided retry delay shall be respected when available.

#### 5.3.5 Transcript

- **FR-060 MUST:** Each persisted turn shall contain sequence, interviewer prompt, final candidate answer, input source, and timing/status metadata.
- **FR-061 MUST:** Interim speech-recognition text shall remain client-side and shall never overwrite persisted final text.
- **FR-062 MUST:** The report input transcript shall be derived from ordered answered turns.
- **FR-063 MUST:** The MVP shall not edit or correct a persisted final transcript.
- **FR-064 MUST:** Relevant technical terms from candidate context should be included in bounded provider context where supported.
- **FR-065 MUST:** Missing or blank final text shall not count as an answered turn or report evidence.

#### 5.3.6 Feedback and report

- **FR-070 MUST:** A report may be requested only for an `ENDED` session with at least two answered turns.
- **FR-071 MUST:** The report shall contain strengths and between one and three prioritised improvement areas.
- **FR-072 MUST:** Every strength, priority, and answer observation shall reference one or more valid evidence turn IDs.
- **FR-073 MUST:** Feedback dimensions shall cover relevance, structure, clarity, ownership, technical communication, and English expression when evidence exists.
- **FR-074 MUST:** The report shall state that technical correctness and hiring readiness are not verified.
- **FR-075 MUST:** Each priority shall include a Vietnamese explanation and a concrete next-attempt action.
- **FR-076 MUST:** Answer feedback shall include an improved English outline but no generated full sample answer.
- **FR-077 MUST:** The system shall mark insufficient evidence instead of inventing an observation.
- **FR-078 MUST:** Report generation shall be idempotent, schema-validated, and independently retryable.
- **FR-079 MUST:** Report status shall be `NOT_STARTED`, `PENDING`, `COMPLETE`, or `FAILED` without changing the session from `ENDED`.

#### 5.3.7 Retention and deletion

- **FR-090 MUST:** Cleanup shall select sessions whose `expiresAt` is not after the injected application clock.
- **FR-091 MUST:** Cleanup shall physically delete the session aggregate and bound access grant by database cascade.
- **FR-092 MUST:** Cleanup shall be safe to rerun and shall run on a schedule and once at application startup.
- **FR-093 MUST:** Manual deletion and cleanup commands shall be safe to retry. After the access grant has been deleted, a repeated client request may receive the same success result or a non-enumerating not-found result.
- **FR-094 MUST:** The UI and documentation shall not promise exact physical purge timing while the service is stopped or asleep.

## 6. Business rules

### 6.1 M2 anonymous draft interview-session slice (implemented)

- **BR-001:** `InterviewSession` is the aggregate root and owns exactly one `CandidateContext`; zero to six turns and at most one report are future-scoped additions.
- **BR-002:** An unbound access grant may create at most one session.
- **BR-003:** The context freeze point is the successful `DRAFT -> READY` transition.
- **BR-004:** A session expires at a fixed instant and activity does not extend it.
- **BR-011:** Operation-specific idempotency keys and request fingerprints are compared together. M2 implements session creation; other operations are future-scoped.
- **BR-012:** Expired resources are inaccessible before physical deletion.

### 6.2 Deferred shadowing pilot (not M2)

- **BR-100:** Playback completion is scoped to one source generation and stale events cannot complete a newer generation.
- **BR-101:** Reference playback is system-observed; learner speaking is self-attested.
- **BR-102:** The versioned manifest is the exercise source of truth and WebVTT is derived with one-to-one cue validation.
- **BR-103:** The deferred M2 shadowing pilot would create no persisted learner attempt, progress, transcript, audio, or report.

### 6.3 Future adaptive interview execution (M3+)

- **BR-005:** A turn is answered only after non-blank final text is committed.
- **BR-006:** A provider failure after answer commit cannot undo or duplicate that answer.
- **BR-007:** No seventh turn may be created.
- **BR-008:** At least two answered turns are required for a report.
- **BR-009:** Report evidence IDs must belong to the same session and reference answered turns.
- **BR-010:** Numeric scores and full sample answers do not exist in MVP schemas.

## 7. State models

### 7.1 M2 session (implemented DRAFT/READY slice)

```text
DRAFT -> READY
At now >= expiresAt, any retained session is effectively EXPIRED.
```

Allowed commands:

| Current | Command | Next | Guard |
|---|---|---|---|
| (new) | create | `DRAFT` | Bound unexpired grant; fixed mode/maxTurns/24-hour expiry; context empty/editable. |
| `DRAFT` | edit context | `DRAFT` | Valid replacement context and matching `expectedVersion`; context not frozen. |
| `DRAFT` | prepare | `READY` | Context is valid; freeze it once at the injected clock instant. |
| `READY` | prepare (replay) | `READY` | Return the existing result without mutation. |
| retained | clock reaches expiry | effective `EXPIRED` | Reject access immediately (inclusive `now >= expiresAt`). |

`ACTIVE`, `ENDED`, and `ABANDONED` are declared in the canonical aggregate enum
but are not reachable in M2. No session `FAILED` state exists. M2 has no
persisted turn or report rows.

### 7.2 Future adaptive interview execution models (M3+)

```text
READY -> ACTIVE -> ENDED
                 |
                 +---------> ABANDONED
```

Future allowed commands:

| Current | Command | Next | Guard |
|---|---|---|---|
| `READY` | start | `ACTIVE` | First prompt can be created or retried idempotently. |
| `ACTIVE` | submit sixth answer | `ENDED` | Answer is committed first. |
| `ACTIVE` | end | `ENDED` | At least two answered turns. |
| `ACTIVE` | end | `ABANDONED` | Fewer than two answered turns. |

#### Turn (future)

```text
AWAITING_ANSWER -> ANSWERED
AWAITING_ANSWER -> CANCELLED   # only when session ends before answering
```

The answered turn separately records next-prompt generation as `NOT_REQUESTED | PENDING | COMPLETE | FAILED | CANCELLED`. A retry resumes only the failed generation stage. `CANCELLED` means the session ended while generation was in flight, so returned provider output was discarded.

#### Report (future)

```text
NOT_STARTED -> PENDING -> COMPLETE
                  |
                  v
                FAILED -> PENDING
```

## 8. Non-functional requirements

### 8.1 M2 implementation requirements (implemented)

- **NFR-005 MUST:** Normal CI shall make no live Gemini request.
- **NFR-021 MUST:** Secrets shall come from environment or platform secret configuration.
- **NFR-022 MUST:** Authorisation shall compare a hash of the presented anonymous token with the stored grant and verify session binding.
- **NFR-023 MUST:** Access tokens shall never appear in URL paths, query parameters, logs, or error bodies.
- **NFR-024 MUST:** Normal logs and traces shall exclude raw CV, JD, transcript, report, prompt, and provider response text.
- **NFR-025 MUST:** Anonymous tokens shall use cryptographically secure randomness, be stored only as hashes server-side, be scoped to one bound session, and become invalid at session expiry.
- **NFR-041 MUST:** Public API behaviour shall have an OpenAPI contract.
- **NFR-042 MUST:** State, idempotency, ownership, expiry, and evidence rules shall have automated tests at the lowest useful level.
- **NFR-043 MUST:** Schema changes shall use Flyway migrations.
- **NFR-044 MUST:** Frontend and backend shall build independently.
- **NFR-045 MUST:** Keyboard use and visible text fallback shall cover the essential setup flow; future interview/report flow coverage follows with that milestone.
- **NFR-046 MUST:** Production code shall use an injected `Clock` for expiry decisions.

### 8.2 Deferred shadowing pilot requirements (not M2)

- **NFR-050 MUST:** The deferred shadowing M2 application shall not intentionally persist, log, analytics-track, or transmit learner transfer content.
- **NFR-051 MUST:** Clean clone and CI shall run with deterministic local media/caption fixtures and no provider or cloud-storage key.
- **NFR-052 MUST:** Human media publication shall fail closed without approved rights metadata, media notice, release-record reference, and matching artifact hashes.
- **NFR-053 MUST:** Essential deferred shadowing controls, state, errors, transfer concealment, text fallback, and reflection shall be keyboard and accessibility-tree usable without live-region spam or visual-only instruction.
- **NFR-054 MUST:** The backend and database shall not upload, store, proxy, stream, or persist video, image, caption, or audio bytes.

### 8.3 Future adaptive interview execution requirements (M3+ / conditional)

- **NFR-001 MUST:** Record stage durations for final-answer persistence, provider generation, next-turn persistence, report generation, and cleanup without recording raw content.
- **NFR-002 TARGET:** Backend-owned non-provider operations should complete within 500 ms at p95 in local evaluation.
- **NFR-003 MUST:** The UI shall show processing feedback after 300 ms.
- **NFR-004 MUST:** Provider calls shall have explicit connect/read/overall timeouts.
- **NFR-006 MUST:** Five concurrent fake-provider sessions shall not mix data.
- **NFR-020 MUST:** Non-local public deployment shall use TLS.
- **NFR-026 CONDITIONAL:** Public deployments shall rate-limit anonymous grant creation and Gemini-backed operations. Local-only mode does not require persistent rate limiting.
- **NFR-040 MUST:** Domain/application code shall not depend on provider SDK types.

## 9. Acceptance scenarios

### 9.1 M2 implemented slice acceptance scenarios

- **AS-06 — Resource isolation:** Given two access grants bound to separate sessions, when either token requests the other session, then the server denies access without revealing whether sensitive content exists. (Implemented: uniform 404.)
- **AS-07 — Logical expiry (M2 slice):** Given a session clock has reached `expiresAt`, reads and writes are rejected immediately. Scheduled physical purge is future-scoped. (Implemented: inclusive expiry rejection with rows retained.)
- **AS-08 — Idempotency conflict (M2 slice):** Given a session-creation request was accepted with an idempotency key, replaying the same payload returns the existing session while replaying a different payload with that key returns `409 Conflict`. Other operations' idempotency is future-scoped.

### 9.2 Deferred shadowing pilot acceptance scenarios (not M2)

- **AS-09 — Complete reference pass:** Given a ready exercise, when the learner resets, starts from the beginning, does not seek forward, and the current playback generation receives a native ended event, then transfer becomes available and the UI states only that reference playback completed.
- **AS-10 — Forward seek invalidates completion:** Given an active playback generation, when the learner seeks forward, then that generation cannot unlock transfer and a new pass must restart from the beginning.
- **AS-11 — Transfer privacy and concealment:** Given transfer mode, when the rendered UI, accessibility tree, application storage, URL, logs, analytics, and app-originated network sinks are inspected, then source content is absent from the UI/accessibility tree and learner text is absent from every intentional persistence, logging, analytics, and transmission sink.
- **AS-12 — Media failure and stale recovery:** Given a media/caption failure, when Retry resets the exercise, then transfer remains locked and late events from the failed generation cannot mutate the new generation.
- **AS-13 — Zero-key direct media path:** Given a clean clone with no Gemini or cloud-storage key, when the fixture exercise runs, then Spring serves metadata, the browser fetches media/captions directly, and no hosted media/provider service is required.
- **AS-14 — Rights and integrity fail closed:** Given incomplete rights metadata or an artifact hash mismatch, when content validation runs, then the human media asset is rejected and the deterministic fixture remains available for automated verification.

### 9.3 Future adaptive interview execution acceptance scenarios (M3+)

- **AS-01 — Fake-provider happy path:** Given a clean local environment, when the candidate creates access and a session, freezes valid context, answers at least two turns, ends, and requests a report, then a deterministic grounded report is displayed without any API key.
- **AS-02 — Voice unavailable:** Given Chrome speech recognition is denied or unsupported, when the candidate continues with text, then the same interview/report flow remains usable and no audio is sent to the backend.
- **AS-03 — Provider failure after answer:** Given an active session, when a valid answer is committed and next-prompt generation fails, then the answer remains visible, no duplicate next turn exists, and the same idempotent operation can resume.
- **AS-04 — Hallucination guard:** Given neither context nor answers state team-lead experience, when interviewer/report fixtures are validated, then no accepted output asserts that experience and all report observations use valid evidence turn IDs.
- **AS-05 — Turn cap:** Given five answered turns and one open sixth turn, when the sixth answer is accepted, then the session becomes `ENDED` and no seventh turn is created.

## 10. Deferred requirements

- shadowing pilot content, media/captions, playback-generation gating, and
  `com.globalready.shadowing` (deferred conditional later milestone);
- adaptive interview execution: turns, browser voice/STT/TTS, provider
  integration, reports, and retention cleanup (future M3+);
- file upload and parsing;
- additional modes, difficulty, and duration choices;
- future interview transcript correction;
- raw audio replay/storage;
- session history and cross-session comparison;
- weakest-question retry;
- usefulness feedback;
- numeric scoring and full sample answers;
- public deployment and persistent distributed rate limiting;
- mobile/browser compatibility outside desktop Chrome.

Deferred items are recorded in the RTM with their future or deferred status
and are not M2 evidence.
