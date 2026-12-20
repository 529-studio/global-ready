# ADR-0006: M2 anonymous draft interview-session slice

Status: Accepted
Date: 2026-12-19

## Context

The owner-approved M2 cut line implemented by Issues #2–#10 is the anonymous
draft interview-session slice, not the v0.3 shadowing pilot. The Issue #11
review (`docs/reports/issue11_checkpoint_b_review.md`) verified the
implementation and recorded P1 canonical-alignment findings: the canonical
v0.3 documents still defined M2 as shadowing and scoped the entire interview
contract to M3+, so M2 could not be declared Done without an owner-approved
canonical delta.

## Decision

- Define M2 as the **anonymous draft interview-session slice** implemented in
  the modular monolith by Issues #2–#10:
  - hash-only anonymous access grants (`POST /api/v1/access-grants`),
    high-entropy `SecureRandom` tokens with 15-minute unbound expiry, stored
    only as SHA-256 hashes;
  - pure-Java `InterviewSession` aggregate root with owned `CandidateContext`,
    `DRAFT -> READY` lifecycle (no session `FAILED`), fixed
    `PROJECT_DEEP_DIVE` mode, six-turn cap, and `expiresAt = createdAt + 24h`;
  - Flyway `V1__interview_sessions.sql` and `V2__grant_binding.sql` creating
    exactly `anonymous_access_grant` and `interview_session`, with unique
    `token_hash`, unique `interview_session.grant_id` one-to-one binding
    (`ON DELETE CASCADE`), V2 idempotency columns, indexes, check constraint,
    and optimistic `version`;
  - idempotent session creation with grant binding and canonical request
    fingerprints;
  - owned session read, edit, prepare, and delete with inclusive logical expiry
    and non-enumerating 404/401 responses;
  - browser token boundary using `sessionStorage` and Authorization headers
    only; and
  - accessible setup/READY UI with live compose Chromium E2E evidence.
- Introduce `com.globalready.access` and `com.globalready.interview` packages;
  controllers call application use cases, never repositories, and
  domain/application types do not depend on JPA or provider SDK types.
- Fold recorded API deviations D-1..D-6 into canonical v0.4 contract:
  JSON-number bigint session ids; GET returns the seven-field summary only;
  PATCH/prepare return an eighth `version` field; DELETE replay after grant
  deletion returns uniform 401 `GRANT_INVALID`; grant binding uses the unique
  `grant_id` FK plus V2 metadata; foreign/unbound/nonexistent/expired session
  reads unify to one 404 `SESSION_NOT_FOUND`.
- M2 adds no turn, provider, report, speech/STT, media, background retention
  scheduler, shadowing route, or cloud dependency.
- Defer the shadowing pilot (FR-100–FR-109, BR-100–BR-103, NFR-050–NFR-054,
  AS-09–AS-14) to a conditional later milestone requiring a separately approved
  canonical delta; ADR-0005 remains Accepted for that deferred boundary.

## Consequences

- Canonical v0.4 documents, RTM rows, status ledgers, repository instructions,
  skills, and docs-check markers match the implemented M2 checkout.
- The Issue #11 P1 findings are resolved: M2 has one canonical definition,
  the review gate is named the M2 closure gate, and every implemented M2
  requirement maps to named test and live-browser evidence.
- M3 is the next product milestone and is not yet opened; v0.3's
  "first Spring persistence/portfolio cut" goal was delivered by M2.
- Any expansion into turns, providers, voice, reports, retention scheduling,
  or the deferred shadowing pilot requires a new approved canonical delta and
  backlog.

## Recovery

If M2 behaviour changes, update the canonical contract and tests together and
record the deviation in the affected status ledger. The schema is exactly
V1/V2 with two tables; recovery from a failed create/edit/prepare/delete is
transactional rollback without orphaned session, grant, or idempotency rows.
Reverting this ADR would require an owner-approved canonical delta restoring a
different M2 definition.
