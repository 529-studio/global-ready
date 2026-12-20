# Data and API Contract

Status: Canonical v0.4
Last updated: 2026-12-19

This document defines the implemented M2 anonymous draft interview-session
data/API contract, the deferred shadowing public exercise contract, and the
future adaptive interview execution contract for M3+. Generated OpenAPI is
executable authority for implemented endpoints; material divergence requires
an owner-approved spec delta. The implemented M2 API folds the recorded ledger
deviations D-1..D-6 into canonical text.

## 1. M2 implemented anonymous draft interview contract

The API uses this convention:

- base path: `/api/v1`;
- JSON: camelCase;
- session identifiers: JSON numbers over persisted bigint ids (D-1);
- timestamps: ISO-8601 UTC;
- access: `Authorization: Bearer <anonymous-token>` on owned session calls;
- mutating creation requires an `Idempotency-Key`; PATCH, prepare, and DELETE
  do not use a new operation-specific key;
- errors use `application/problem+json` with Spring `ProblemDetail`,
  correlation id, stable `code`, and `retryable` extensions;
- public DTOs never expose JPA entities, token hashes, request fingerprints,
  candidate context beyond documented responses, or provider types.

### 1.1 Persisted data model

Flyway `V1__interview_sessions.sql` creates exactly two application tables.
`V2__grant_binding.sql` adds the session-creation idempotency columns to the
grant.

`anonymous_access_grant`:

```text
id: bigint generated identity primary key
token_hash: varchar(64) not null, unique
created_at: timestamptz not null
expires_at: timestamptz not null         # unboundExpiresAt = createdAt + 15 minutes
session_creation_idempotency_key_hash: nullable varchar(64)
session_creation_request_fingerprint: nullable varchar(64)
```

`interview_session`:

```text
id: bigint generated identity primary key
grant_id: bigint not null, unique, FK -> anonymous_access_grant(id) ON DELETE CASCADE
state: varchar(32) not null              # DRAFT | READY | ACTIVE | ENDED | ABANDONED
mode: varchar(32) not null               # fixed PROJECT_DEEP_DIVE
max_turns: integer not null              # fixed 6
answered_turn_count: integer not null    # check 0 <= count <= max_turns
target_role: varchar(200) not null
profile_text: varchar(20000) not null
job_description_text: nullable varchar(20000)
interview_language: varchar(8) not null  # fixed EN
feedback_language: varchar(8) not null   # fixed VI
context_frozen_at: nullable timestamptz
started_at: nullable timestamptz
ended_at: nullable timestamptz
created_at: timestamptz not null
expires_at: timestamptz not null         # createdAt + 24 hours
version: bigint not null default 0       # optimistic lock
```

Both tables have named `expires_at` indexes. `CandidateContext` is embedded in
the session row, not a separate entity. Grant/session binding is the unique
`interview_session.grant_id` foreign key plus the V2 idempotency columns on
the grant; no duplicate `session_id` is stored (D-5). Exactly two application
tables exist; there is no turn, report, attempt, media, or profile table.

### 1.2 Anonymous access grant

#### `POST /access-grants`

Issues an unbound grant. No authentication, account, invite code, request
body, or `Idempotency-Key` is required.

Response `201 application/json`:

```json
{
  "accessToken": "[REDACTED:secret]",
  "unboundExpiresAt": "2026-08-24T01:15:00Z"
}
```

Rules:

- generate at least 256 random bits with `SecureRandom` and return the raw
  token only once;
- store only the SHA-256 lowercase-hex hash in `token_hash` and never log or
  echo the raw token;
- set `unboundExpiresAt = issuedAt + PT15M` from the injected application
  clock and reject the grant at or after that instant;
- after binding, authorisation lifetime is derived from the bound session's
  `expiresAt`;
- one grant binds to at most one session.

### 1.3 Owned session creation and binding

#### `POST /interview-sessions`

Requires the bearer token of an unbound grant and a session-creation
`Idempotency-Key`. One transaction atomically creates a `DRAFT` session,
binds the grant, and stores the hashed key plus canonical request
fingerprint. The grant row is locked during creation so concurrent requests
on one grant yield exactly one session.

Request:

```json
{
  "targetRole": "Java Backend Engineer",
  "profileText": "Pasted CV or project context...",
  "jobDescriptionText": "Optional pasted JD..."
}
```

Response `201` with exactly seven fields (the creation response carries no
`version`; confirmed optimistic version starts at 0):

```json
{
  "id": 103,
  "state": "DRAFT",
  "mode": "PROJECT_DEEP_DIVE",
  "maxTurns": 6,
  "answeredTurnCount": 0,
  "createdAt": "2026-08-24T00:00:00Z",
  "expiresAt": "2026-08-25T00:00:00Z"
}
```

Idempotency and conflict rules:

- same key + same request fingerprint replays and returns the existing
  session with `200`;
- same key + different fingerprint returns `409 IDEMPOTENCY_KEY_REUSED`;
- a different key on an already-bound grant returns `409 GRANT_ALREADY_BOUND`
  without exposing session content;
- an expired unbound grant returns `401 GRANT_EXPIRED` on creation;
- a missing, malformed, or unknown bearer returns `401 GRANT_INVALID`;
- validation failure returns `422 SESSION_CONTEXT_INVALID` (or documented
  malformed-request `400`) with field-only messages.

If persistence fails, the transaction rolls back both the session and the
idempotency metadata.

### 1.4 Owned reads, edits, prepare, and delete

#### `GET /interview-sessions/{sessionId}`

Requires the bearer token bound to the session (no `Idempotency-Key`). Returns
`200` with exactly the seven-field summary only (D-4):

```json
{
  "id": 103,
  "state": "DRAFT",
  "mode": "PROJECT_DEEP_DIVE",
  "maxTurns": 6,
  "answeredTurnCount": 0,
  "createdAt": "2026-08-24T00:00:00Z",
  "expiresAt": "2026-08-25T00:00:00Z"
}
```

It never returns token metadata, hashes, fingerprints, context text, turn
prose, provider data, or internal fields. A foreign session id, an unbound
grant, a nonexistent session id, and a logically expired session all return
one uniform `404 SESSION_NOT_FOUND` with the same detail and requested-path
instance (D-6). Missing, malformed, or unknown bearer headers return uniform
`401 GRANT_INVALID`.

#### `PATCH /interview-sessions/{sessionId}/context`

Requires the bound bearer token (no `Idempotency-Key`). Replaces the complete
context only while `DRAFT`; request:

```json
{
  "targetRole": "Java Backend Engineer",
  "profileText": "Updated CV or project context...",
  "jobDescriptionText": "Optional updated JD...",
  "expectedVersion": 0
}
```

Response `200` with the seven summary fields plus an eighth field `version`
(D-2). A stale `expectedVersion` or lost concurrent update returns
`409 SESSION_VERSION_CONFLICT`; a `READY` session returns
`409 SESSION_INVALID_STATE`; invalid context returns
`422 SESSION_CONTEXT_INVALID`; expired/foreign/nonexistent/unbound requests
use the unified `404`/`401` rules above.

#### `POST /interview-sessions/{sessionId}/prepare`

Requires the bound bearer token (no `Idempotency-Key`). Validates the stored
context, freezes it once at the injected clock instant, and transitions
`DRAFT -> READY` (or rejects blank/invalid context with
`422 SESSION_CONTEXT_INVALID` without mutating state). Response `200` with the
eight-field versioned body (`version` incremented). Repeated prepare in
`READY` is idempotent: it returns the existing result without a second
mutation or freeze timestamp change. Expired/foreign requests use the unified
`404`/`401` rules.

#### `DELETE /interview-sessions/{sessionId}`

Requires the bound bearer token (no `Idempotency-Key`). In one transaction it
removes the session row, the bound grant row (which carries the V2
idempotency metadata), and flushes both; success returns `204` with no body.
A logically expired session returns the unified `404 SESSION_NOT_FOUND` and
keeps both rows. After successful deletion the token no longer resolves to a
grant, so a repeated DELETE with the deleted token returns the uniform
`401 GRANT_INVALID` identical to any unknown token (D-3, non-enumerating by
construction).

### 1.5 Stable error codes

ProblemDetail types use `https://global-ready.dev/problems/...` with the
request-aware `instance` path and these stable `code` values:

- `GRANT_INVALID` (401)
- `GRANT_EXPIRED` (401 on creation)
- `SESSION_NOT_FOUND` (404 uniform)
- `IDEMPOTENCY_KEY_REUSED` (409)
- `GRANT_ALREADY_BOUND` (409)
- `SESSION_CONTEXT_INVALID` (422; field-only messages)
- `SESSION_VERSION_CONFLICT` (409)
- `SESSION_INVALID_STATE` (409)

Errors never echo candidate text, raw tokens, raw idempotency keys, hashes,
fingerprints, provider payloads, or stack traces. There is no session
list/history endpoint, turn endpoint, start/end endpoint, or report endpoint
in M2.

### 1.6 M2 retention and deletion

| Data | Policy |
|---|---|
| Raw access token | Browser-only in `sessionStorage`; removed on DELETE and unrecoverable 401. |
| Token hash | Stored in the grant row; removed when the grant is deleted. |
| Candidate context | Owned by the session row; logically inaccessible at `now >= expiresAt`; removed with session deletion. |
| Idempotency key hash/fingerprint | Stored on the grant; removed with grant deletion; raw key values are never logged or stored. |
| Operational logs | IDs, sizes, status, duration, and error category only; no candidate text, tokens, or keys. |
| Turns, report, raw audio, media | Do not exist in M2. |

Logical expiry is enforced immediately and inclusively (`now >= expiresAt`).
M2 has no scheduled or startup physical purge job; deletion is an explicit
owned API operation.

## 2. Deferred shadowing public exercise contract (not M2)

Everything in this section is **deferred** for the shadowing pilot and
requires a separately approved canonical delta before implementation. M2 has
no shadowing endpoint, manifest, media, captions, and adds no table or
migration for this boundary.

The deferred contract defines
`GET /shadowing-exercises/{exerciseId}` as a public, read-only
metadata/content request. The complete planned path is
`GET /api/v1/shadowing-exercises/{exerciseId}`.

It requires no authentication, anonymous access token, account, cookie, or
`Idempotency-Key` because the operation reads public content and creates no
learner state. Spring returns JSON metadata; the browser requests the
referenced media and captions directly. The backend never proxies media bytes,
and the database stores no media, caption, or audio bytes.

### 2.1 Successful response

An available, active, fully validated exercise would return `200
application/json` with this stable planning shape:

```json
{
  "id": "architecture-trade-off",
  "version": 1,
  "title": "Explain an architecture trade-off",
  "targetRole": "DEVELOPER",
  "media": {
    "url": "/media/shadowing/architecture-trade-off-v1.mp4",
    "captionsUrl": "/media/shadowing/architecture-trade-off-v1.vtt",
    "expectedDurationMs": 45000,
    "assetVersion": "v1",
    "sha256": "synthetic-documentation-example-not-an-asset-hash"
  },
  "cues": [
    {
      "id": "cue-001",
      "startMs": 0,
      "endMs": 4000,
      "speaker": "DEVELOPER",
      "text": "I chose the modular approach because the transaction boundary stays explicit.",
      "intentVi": "Nêu quyết định và lý do",
      "keyChunks": ["I chose", "because", "transaction boundary"]
    }
  ],
  "transfer": {
    "prompt": "Explain a trade-off from your own project.",
    "checklist": ["Context", "Decision or action", "Reasoning or evidence", "Result or next step"]
  },
  "rights": {
    "recordId": "FIXTURE-NONPERSON-001",
    "publicationScope": "PUBLIC_REPOSITORY_AND_DEMO",
    "coveredAssetSha256": "synthetic-documentation-example-not-an-asset-hash",
    "status": "CLEARED"
  }
}
```

The two `synthetic-documentation-example-not-an-asset-hash` values are
documentation literals, never accepted asset hashes. Content validation must
require real SHA-256 values that match the exact approved artifacts before any
human media is made available.

The response is a public contract, not a learner record. `media.url` and
`media.captionsUrl` reference browser-direct resources; Spring and PostgreSQL
must not upload, store, serve, stream, or proxy their bytes.

### 2.2 Unknown or inactive exercise

An unknown or inactive exercise returns correlated `404
application/problem+json` and does not reveal unpublished content:

```json
{
  "type": "https://global-ready.dev/problems/shadowing-exercise-not-found",
  "title": "Shadowing exercise not found",
  "status": 404,
  "detail": "The requested shadowing exercise is unavailable.",
  "instance": "/api/v1/shadowing-exercises/unknown",
  "code": "SHADOWING_EXERCISE_NOT_FOUND",
  "correlationId": "7ca...",
  "retryable": false
}
```

### 2.3 Invalid manifest

A manifest with invalid cue order/identity/timing/text/role, a WebVTT mismatch,
unsupported publication status, incomplete rights metadata, duration drift, or
an artifact hash mismatch fails closed. It is never exposed as a partial `200`
response. The adapter may make it unavailable during startup/build validation
or return a correlated non-content-leaking server problem; the implementation
Issue must choose and test one representation without weakening the gate.

## 3. Future adaptive interview execution contracts (M3+)

Everything from this section onward is a retained planning contract for M3 or
a conditional later adaptive interview execution milestone. It is not
implemented by M2 and must not be used to infer M2 turns, provider, report,
speech, or cleanup behaviour.

### 3.1 Future data models

#### InterviewTurn

```text
id: UUID
sessionId: UUID
sequenceNumber: integer 1..6
status: AWAITING_ANSWER | ANSWERED | CANCELLED
questionText: text
questionKind: INITIAL | FOLLOW_UP | NEXT_TOPIC
candidateFinalText: nullable text
inputSource: nullable BROWSER_STT | TEXT
answerIdempotencyKeyHash: nullable string
answerRequestFingerprint: nullable string
nextPromptStatus: NOT_REQUESTED | PENDING | COMPLETE | FAILED | CANCELLED
providerOperationRef: nullable string
providerErrorCategory: nullable string
askedAt: Instant
answeredAt: nullable Instant
nextPromptCompletedAt: nullable Instant
createdAt: Instant
updatedAt: Instant
version: long
```

Constraints: unique `(session_id, sequence_number)`; sequence between 1 and 6;
answered text non-blank only when status is `ANSWERED`; only one open
`AWAITING_ANSWER` turn per active session, enforced in application logic and
concurrency tests; provider error metadata contains category/code only, never
provider payload.

#### InterviewReport

```text
id: UUID
sessionId: UUID, unique
status: PENDING | COMPLETE | FAILED
generationIdempotencyKeyHash: string
generationRequestFingerprint: string
rubricVersion: string
generatorVersion: string
providerOperationRef: nullable string
providerErrorCategory: nullable string
overallSummary: nullable text
strengths: nullable JSONB
priorities: nullable JSONB
answerFeedback: nullable JSONB
evidenceCoverage: nullable JSONB
createdAt: Instant
updatedAt: Instant
version: long
```

API status `NOT_STARTED` means no report row exists.

#### Future relationships and indexes

```text
InterviewSession 1 ---- 0..6 InterviewTurn
InterviewSession 1 ---- 0..1 InterviewReport
```

Future migrations add unique turn sequence per session, unique report per
session, optimistic `version` on turn/report, database checks for maximum turn
sequence and non-negative answered count, and `ON DELETE CASCADE` from session
to turn/report. Sensitive text remains in PostgreSQL for at most the logical
session lifetime and is never duplicated into idempotency response blobs.

### 3.2 Future endpoint contract

The retained endpoints in this section remain planned rather than implemented.
They are future-scoped and are not mapped to M2.

#### `POST /interview-sessions/{sessionId}/start`

Requires a start-specific `Idempotency-Key`. Transitions `READY -> ACTIVE`,
generates/stores exactly one first turn outside the state transaction, and
returns it.

```json
{
  "sessionState": "ACTIVE",
  "turn": {
    "id": "uuid",
    "sequenceNumber": 1,
    "questionText": "Tell me about the project and the problem it solved.",
    "status": "AWAITING_ANSWER"
  }
}
```

If provider generation fails, return a retryable problem. Reusing the same
start key resumes generation and cannot create two turn-1 rows.

#### `POST /interview-sessions/{sessionId}/end`

Ends early. It cancels an unanswered open turn and returns `ENDED` when at
least two answers exist, otherwise `ABANDONED`. Repeated calls return the
terminal result.

#### `PUT /interview-sessions/{sessionId}/turns/{turnId}/answer`

Requires an answer-specific `Idempotency-Key`.

Request:

```json
{
  "finalText": "I built the order workflow using Spring Boot...",
  "inputSource": "BROWSER_STT"
}
```

Behaviour:

1. authorise and reject expired/non-active/wrong-open-turn requests;
2. persist the final answer and increment answered count in a short transaction;
3. if this is turn six, transition to `ENDED` and return without provider call;
4. otherwise call the interview gateway outside a transaction;
5. create exactly one next turn in a second transaction;
6. on provider failure, mark next-prompt status `FAILED` while preserving the answer;
7. if the session ends or expires while generation is in flight, discard provider output and never create or reopen a turn.

Successful response:

```json
{
  "acceptedTurn": {
    "id": "uuid",
    "sequenceNumber": 1,
    "status": "ANSWERED"
  },
  "nextTurn": {
    "id": "uuid",
    "sequenceNumber": 2,
    "questionText": "Why did you choose that transaction boundary?",
    "status": "AWAITING_ANSWER"
  },
  "sessionState": "ACTIVE",
  "turnLimitReached": false
}
```

Provider failure response uses `502` or `503` ProblemDetail extensions with
`code: "NEXT_PROMPT_GENERATION_FAILED"`, `retryable: true`,
`answerSaved: true`, and `acceptedTurnId`. Retry the same endpoint with the
same key and payload; the backend resumes only next-prompt generation.

#### `GET /interview-sessions/{sessionId}/turns`

Returns ordered turns. Candidate final text appears only for answered turns.
Interim STT never appears. There is no candidate-facing interviewer-output
write endpoint.

#### `POST /interview-sessions/{sessionId}/report`

Requires a report-specific `Idempotency-Key`. Valid only for unexpired `ENDED`
with at least two answered turns. The backend persists `PENDING`, calls the
report gateway outside a transaction, validates output, then stores `COMPLETE`
or `FAILED`. Reusing the same key resumes a retryable failure.

#### `GET /interview-sessions/{sessionId}/report`

Returns `NOT_STARTED` when no row exists, or the persisted status/result.
There is no usefulness-feedback endpoint.

### 3.3 Future report schema

```json
{
  "sessionId": "uuid",
  "status": "COMPLETE",
  "rubricVersion": "communication-v1",
  "overallSummaryVi": "Bạn giải thích rõ vai trò của mình...",
  "strengths": [
    {
      "titleVi": "Nêu rõ quyền sở hữu công việc",
      "evidenceTurnIds": ["uuid"],
      "explanationVi": "..."
    }
  ],
  "priorities": [
    {
      "dimension": "STRUCTURE",
      "titleVi": "Nêu kết quả trước",
      "evidenceTurnIds": ["uuid"],
      "explanationVi": "...",
      "nextAttemptActionVi": "..."
    }
  ],
  "answerFeedback": [
    {
      "turnId": "uuid",
      "observationsVi": ["..."],
      "improvedOutlineEn": [
        "Result",
        "Context and responsibility",
        "Decision and trade-off",
        "Measured outcome"
      ],
      "technicalCorrectness": "NOT_VERIFIED"
    }
  ],
  "evidenceCoverage": {
    "sufficient": true,
    "missingDimensions": []
  },
  "limitationsVi": "Hệ thống không xác minh tính đúng kỹ thuật hoặc mức độ sẵn sàng tuyển dụng."
}
```

Validation: one to three priorities; every evidence turn ID belongs to the
session and is answered; no numeric score; no full sample answer; required
Vietnamese and English fields are non-blank; invalid structured output is not
persisted as `COMPLETE`.

### 3.4 Future idempotency rules

| Operation | Key storage | Same key + same fingerprint | Same key + different fingerprint |
|---|---|---|---|
| Create session (implemented in M2) | Grant V2 metadata | Return existing session (`200`) | `409 IDEMPOTENCY_KEY_REUSED` |
| Start | Session start metadata | Return/resume first turn | `409` |
| Submit answer | Target turn | Return/resume saved operation | `409` |
| Generate report | Report | Return/resume report | `409` |

Keys are not reused across rows or operation types. Raw key values are not
logged; storage may use a stable hash.

### 3.5 Future retention and deletion

| Data | Policy |
|---|---|
| Raw audio | Never enters persistence. |
| Interim STT | Browser memory only. |
| Candidate context | Owned by session; inaccessible after 24h; purged with session. |
| Final answers/questions | Owned by session; inaccessible after 24h; purged with session. |
| Report | Owned by session; inaccessible after 24h; purged with session. |
| Access token | Raw value browser-only; hash invalid after session expiry and removed during purge. |
| Operational logs | IDs, sizes, status, duration, and error category only; environment retention policy applies. |

Scheduled/startup cleanup and best-effort physical purge remain future work;
M2 provides owned deletion only and no background scheduler.
