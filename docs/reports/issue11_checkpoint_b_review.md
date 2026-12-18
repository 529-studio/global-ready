# Issue #11 — M2 Checkpoint B review (isolation, expiry, contracts, privacy)

Status: AI-REVIEW evidence pack
Reviewed checkout: branch `review/11-checkpoint-b`, HEAD `d43b467` (merge of PR #48,
`feat/10-m2-setup-flow`), clean worktree.
Date: 2026-12-19
Reviewer mode: AI-REVIEW — no source edits, no opportunistic fixes. The only file
created by this review is this report.

---

## 1. Executive verdict

**CHECKPOINT B: PASS WITH FINDINGS — no P0. 3 × P1, 5 × P2, 1 informational.**

All four required harnesses exit 0 in the final checkout. Every M2 acceptance
scenario in Issue #11 is backed by a named, passing test. All four deliberate
API-contract deviations named by the review brief carry a decision record in
`backend/PROJECT_STATUS.md`. The privacy/secrets sweep found no token, candidate
text, or provider-key leakage, and no `console.*` logging in shipped frontend
code.

The P1 findings are **canonical-alignment findings, not behaviour defects**: the
GitHub board (Issues #2–#10, #11) drives an M2 that is the *anonymous draft
interview session*, while the canonical docs in this checkout (`docs/05`,
`docs/07`, `docs/08`, `docs/09` v0.3, 2026-08-27) define M2 as the *shadowing
pilot* and scope the entire interview contract to M3+. The implemented and
tested behaviour is sound; the canonical set has not been updated to match the
owner-approved M2 cut line. Per AGENTS.md ("if source, tests, and canonical
documentation disagree, report the exact files and behavior; do not silently
rewrite either side"), this review records the disagreement and does not edit
canonical docs. No P0/P1 *domain, security, migration or transaction* finding
remains open — the Issue-#11 DoD gate that blocks M2 closure is the
canonical-delta approval (P1-1/P1-2/P1-3), which is HUMAN-FIRST by rule.

M2 must not be declared Done, and M3 must not open, until the owner either
approves the canonical delta described below or disposes of these findings.

---

## 2. Effort estimate (mandated)

- Estimate given before execution: **~5.5–7 active hours over a ~1.5-day
  delivery window** (harnesses ≈3 h wall-clock incl. Testcontainers/colima;
  static readback of contract, ledgers, RTM and 14 test suites ≈2.5 h; report
  ≈1 h). Actual execution matched the estimate.

---

## 3. Harness evidence (all four modes, final checkout)

`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` exported (colima
docker, server 29.2.1). Log excerpts preserved in the session; exit codes
appended to each log by the runner.

| Harness | Exit code | Key evidence |
|---|---|---|
| `./scripts/verify.sh fast` | **0** | `verify: fast ok`; backend `> Task :test` then `BUILD SUCCESSFUL in 10s`; frontend lint+typegen+typecheck; docs hooks `# pass 14 / # fail 0` |
| `./scripts/verify.sh full` | **0** | `verify: full ok`; backend `./gradlew --no-daemon check` `> Task :check UP-TO-DATE` (identical test outputs already produced by `fast` in the same checkout; zero failures recorded in Gradle test results); frontend `npm run check` inside the pinned `node:24.19.0-alpine3.24` container (`next build` completed) |
| `./scripts/verify.sh docs` | **0** | `verify: docs ok`; `docs-check.mjs`, hooks tests, both `docker compose ... config` variants |
| `./scripts/verify.sh smoke` | **0** | `verify: smoke ok` — isolated no-key compose stack built and started, `/actuator/health`, `/api-docs` (`"title":"Global-Ready API"` asserted), frontend reachable; `GEMINI_API_KEY=` empty; temp project/volume cleaned up. Two transient `curl (52) Empty reply from server` lines during `wait_for_http` are the retry loop converging, not a failure |

GitHub readback for the reviewed commit `d43b467`: **CI = success**,
**Security & Secret Scanning = success** (workflows `ci.yml`,
`secret-scan.yml` → reusable `529-studio/.github` secret scan).

Note for the owner: `full`'s backend `:check` being up-to-date after `fast`
means the *executed* backend test run evidence comes from the `fast` invocation;
Gradle printed no failure summary because none failed. The ledger-recorded last
full backend run (Issue #8 row) was 122 tests / 0 failures across 14 suites
with the same Testcontainers configuration.

---

## 4. Requirement → evidence mapping (RTM readback)

`docs/09_TRACEABILITY.md` (v0.3) maps "M2" rows **only** to the shadowing
contract: FR-100–FR-109, BR-100–BR-103, NFR-050–NFR-054, AS-09–AS-14. Its §5
places every adaptive-interview requirement (FR-001–FR-094, BR-001–BR-012,
NFR-022–NFR-025, AS-01–AS-08) at "M3+ / conditional later" and states those
rows "are not evidence of M2 or current implementation". The board's M2 (#2–#10)
implemented exactly that interview slice. The table below therefore maps the
**board's M2 requirements** (issue #11 scope) to concrete evidence, and flags
the canonical-delta gap as findings F-1/P1 (§6).

| M2 requirement (Issue #11 scope) | Exact evidence (test class » method) | Status |
|---|---|---|
| Grant issuance: 256-bit SecureRandom, hash-only storage, 15-min unbound expiry | `AccessGrantIssuanceIntegrationTests` » `issuesBearerTokenWithUnboundExpiryExactlyFifteenMinutesAfterIssuance`, `responseCarriesExactlyAccessTokenAndUnboundExpiresAt`, `repeatedIssuanceProducesDistinctTokensAndDistinctStoredHashes`, `persistedGrantRowStoresOnlyTheHashAndNeverTheRawToken`, `successfulIssuanceNeverWritesTheTokenToCapturedOutput`, `openApiDocumentsPostAccessGrantsWithoutAnyTokenExample`; `SecureTokenGeneratorTests` | Mapped |
| Idempotent creation + grant binding (same key replay 200 / shifted 409 / bound 409) | `CreateInterviewSessionIntegrationTests` » `createReturnsDocumentedDraftContractAndBindsGrant`, `sameKeyAndSameFingerprintReplaysExistingSessionWith200`, `sameKeyWithDifferentFingerprintIsIdempotencyConflict`, `delimiterAmbiguityAcrossFieldsIsIdempotencyConflictNotReplay`, `differentKeyOnBoundGrantIsGrantAlreadyBoundWithoutExposure`, `concurrentSameGrantCreationYieldsExactlyOneSession`, `rollbackOnSessionPersistenceFailurePersistsNeitherSessionNorIdempotencyMetadata` (+`beforeCommit` helper); fingerprint injectivity unit: `SessionCreationRequestFingerprintTest` | Mapped |
| Ownership + logical expiry on reads (uniform 404, inclusive boundary) | `ReadInterviewSessionIntegrationTests` » `ownerReadReturnsExactlyTheSevenFieldSummary`, `foreignTokenAndNonexistentSessionReturnTheSameNonEnumerating404`, `unboundGrantReturnsTheSame404BodyAsAForeignToken`, `missingGarbageAndNonBearerHeadersReturnIdentical401GrantInvalid`, `expiryBoundaryAllowsOneInstantBeforeAndRejectsExactExpiryWithoutDeleting`, `crossGrantIterationBetweenTwoSessionsAlwaysYieldsTheUniform404`, `summaryOmitsTokenHashFingerprintContextAndPersistenceOnlyFields` | Mapped |
| Conflict-safe context edit (optimistic version) + prepare (freeze once, idempotent in READY) | `EditAndPrepareInterviewSessionIntegrationTests` » `patchHappyPathReplacesContextAndReturnsTheEightFieldVersionedBody`, `staleExpectedVersionReturns409AndLeavesTheRowUnchanged`, `patchOnReadySessionReturns409SessionInvalidStateWithoutMutating`, `concurrentPatchesWithTheSameVersionYieldExactlyOneWinner`, `patchExpiredSessionReturnsTheUnified404AndLeavesTheRowUnchanged`, `prepareHappyPathFreezesContextOnceAndReturnsTheReadyVersionedBody`, `repeatedPrepareInReadyReturnsTheExistingResultWithoutSecondMutation`, `prepareBlankStoredContextFailsClosedThenValidContextPreparesIdempotently`, `prepareExpiredSessionReturnsTheUnified404` | Mapped |
| Owned safe deletion (session+grant+idempotency metadata, atomic, replay outcome) | `DeleteInterviewSessionIntegrationTests` » `ownerDeleteReturns204WithNoBodyAndRemovesSessionGrantAndIdempotencyMetadata`, `postDeleteDeletedTokenAuthorisesNothingAndMatchesUnknownTokenResponses`, `repeatedDeleteWithDeletedTokenIsGrantInvalid401IdenticalToUnknownToken`, `expiredSessionDeleteReturnsTheUnified404AndKeepsBothRows`, `rollbackOnSyntheticCommitFailureLeavesSessionAndGrantIntact`, `noTokenOrCandidateTextRemainsInStorageOrLogsAfterDelete`; persistence: `InterviewPersistenceIntegrationTests` » `ownedDeleteUseCaseRemovesSessionGrantAndIdempotencyMetadataTogether` | Mapped |
| Domain invariants (states without FAILED, freeze-once, 24 h expiry, inclusive, fail-closed rehydrate) | `InterviewSessionTest` » `sessionStates_areTheCanonicalEnumWithoutAFailedState`, `prepare_fromDraftWithValidContextTransitionsToReadyAndFreezesContext`, `prepare_afterReadyIsRejectedWithoutStateOrContextChange`, `editContext_afterReadyIsRejectedWithoutStateChange`, `create_returnsDraftSessionWithCanonicalFixedBoundaries`, `isExpired_boundaryIsInclusiveAtExpiresAt`, `assertAccessible_allowsReadsBeforeExpiryAndKeepsState`, `assertAccessible_throwsAtAndAfterExpiryWithoutStateChange`, `rehydrate_rejectsExpiresAtThatDriftsFromCreatedAtPlus24h`, `rehydrate_rejectsFrozenContextInDraftState`, `rehydrate_rejectsUnfrozenContextFromReadyOnwards`, `expiredSessions_keepStoredStateAndNeverPersistExpired`; `CandidateContextTest` » `frozenValidatedAt_recordsSuppliedInstantExactlyOnce`, `withText_afterFreezeIsRejectedAndValuesRemainFrozen`, `rehydrate_roundTripsFrozenContextAndValidatesIt` | Mapped |
| Persistence: clean V1/V2 migration + Hibernate validate, unique token_hash, one-to-one cascade, check constraint, optimistic locking | `InterviewPersistenceIntegrationTests` » `cleanMigrationAppliesOnceAndHibernateValidates`, `onlyTheTwoApplicationTablesExist`, `grantSchemaHasExactAllowListedColumns`, `sessionSchemaHasExactAllowListedColumns`, `namedExpiresAtIndexesExistPerTable`, `duplicateTokenHashIsRejected`, `secondSessionForOneGrantIsRejected`, `optimisticVersionIncrementsAndStaleUpdateIsRejected`, `domainUpdatePathIssuesVersionedUpdateAndStaleDomainWriteIsRejected`, `answeredTurnCountCheckConstraintRejectsOutOfBounds`, `deletingGrantCascadesBoundSession`, `deletingSessionLeavesGrant`, `repositoriesFindGrantsAndSessionsByHashAndGrantId` | Mapped |
| Browser token boundary (sessionStorage-only, no console/localStorage/cookie/IndexedDB, idempotency-key reuse) | `frontend/tests/access-token-store.test.mjs` » `store/read/clear roundtrip on sessionStorage; clear removes the key`, `token is attached only as Authorization header; absent from URL and body`, `module never touches localStorage`, `retry of the same creation operation reuses the same Idempotency-Key after a network failure`, `a new creation operation after explicit reset generates a different key`, `clear-after-delete and clear-on-unrecoverable-401; only the token key is ever written`, `static source scan: no console logging, no localStorage, no token in URL templates, no cookies/IndexedDB` | Mapped |
| Anonymous setup flow (state machine, edit/prepare/delete, error mapping, storage privacy) | `frontend/tests/setup-flow.test.mjs` — 32 tests incl. `browser deps: grant POST has no Authorization header, token lands only under the #9 key`, `browser storage never receives candidate content through the full flow`, `static source scan: setup modules never log, touch forbidden storage, or use media APIs`, `machine and browser deps never log and never touch forbidden storage`, `409 version conflict: safe error, saving paused, resync offers a truthful reload`, `delete: 204 clears access metadata and returns to anonymous; next submit uses a fresh key` | Mapped |
| Live-browser E2E | Manual/compose evidence: `docs/evidence/draft-view.png`, `ready-view.png`, `after-delete.png` + frontend ledger row 2026-12-19 (Playwright Chromium flow with DB readbacks: create → PATCH → prepare → DELETE, sessionStorage key count 0 after delete, no token/candidate text in backend logs) | Mapped (manual) |
| RTM rows for the *implemented* M2 slice | **Unmapped** — docs/09 still scopes FR-001–094/BR-001–012/AS-01–08 to M3+ | **Finding P1-3** |
| `./scripts/verify.sh smoke` clean-clone, no provider keys | This review's smoke run (exit 0, `GEMINI_API_KEY=` empty) + CI | Mapped |
| Shadowing rows FR-100–FR-109 etc. (docs/09 "M2") | Not implemented — no `/practice`, no shadowing endpoint | **Finding P1-2** |

Unmapped-requirement scan result: within the board's M2 scope, no requirement
lacks named evidence. The mapping gaps are between board and canonical docs
(P1-1/P1-2/P1-3), not missing tests.

---

## 5. API contract readback vs docs/05 §4/§5.2 (+ §2.1/§2.3)

Read against `InterviewSessionController`, `AccessGrantController` +
`AccessGrantService` (`UNBOUND_LIFETIME = Duration.ofMinutes(15)`), and
`InterviewProblemDetailHandler` (stable URIs `https://global-ready.dev/problems/…`,
`code`/`correlationId`/`retryable` extensions; codes `GRANT_INVALID`,
`GRANT_EXPIRED`, `SESSION_NOT_FOUND`, `IDEMPOTENCY_KEY_REUSED`,
`GRANT_ALREADY_BOUND`, `SESSION_CONTEXT_INVALID`, `SESSION_VERSION_CONFLICT`,
`SESSION_INVALID_STATE`).

**Conformant:** base path `/api/v1`; camelCase JSON; ISO-8601 UTC; Bearer
convention; `POST /access-grants` 201 with exactly `accessToken` +
`unboundExpiresAt`; create request/response shape (7 fields, `expiresAt =
createdAt + PT24H` from injected clock); PATCH full-context replacement with
`expectedVersion` and no Idempotency-Key (docs §5.2 explicitly waives it);
prepare idempotent replay in READY; DELETE with no new operation-specific
idempotency key; errors never echo candidate text/tokens; DTOs expose no
hashes/fingerprints; GET/PATCH/prepare/DELETE OpenAPI documented with bearerAuth
and no sensitive examples (asserted per-endpoint in the integration tests above).

**Deliberate deviations — each verified against its decision record in
`backend/PROJECT_STATUS.md`:**

| # | Deviation vs docs/05 | Ledger citation (backend/PROJECT_STATUS.md) | Verdict |
|---|---|---|---|
| D-1 | Session `id` is a JSON number (persisted bigint) instead of canonical UUID | 2026-12-17 Issue #5 row: "id is the persisted bigint exposed as a JSON number (recorded deviation: canonical §5.2 shows UUID ids, but the locked persistence uses bigint identity; no UUID migration in M2)"; OpenAPI `sessionId` schema `integer/int64` | Recorded; accepted |
| D-2 | Write responses (PATCH/prepare) return an eighth field `version` not present in the §5.2 body examples | 2026-12-17 Issue #7 row: "writes expose the optimistic version because the client must send it back as expectedVersion; the GET summary stays the seven-field Issue #6 shape" | Recorded; accepted |
| D-3 | DELETE replay → 401 `GRANT_INVALID` instead of §5.2's "204 only while recognisable, otherwise non-enumerating 404" | 2026-12-17 Issue #8 row: "after a successful deletion the token's grant no longer exists, so a replayed DELETE … receives the byte-identical 401 `GRANT_INVALID` of any never-issued token — non-enumerating by construction (… recognition cannot occur here because the spec itself mandates grant deletion)" + 401 description in OpenAPI | Recorded; accepted |
| D-4 | M2 GET returns the 7-field summary only (no context/turn/report per §5.2 GET prose) | 2026-12-17 Issue #6 row: "recorded decision: the full canonical GET contract with context/turn/report stays future-scoped; M2 exposes the summary only" | Recorded; accepted |
| D-5 | §2.1 `grant.sessionId` binding implemented as unique one-to-one `interview_session.grant_id` FK (no double bookkeeping) + V2 grant idempotency columns | 2026-12-17 Issue #5 row: "recorded mapping decision: canonical §2.1 names grant.sessionId but double bookkeeping is avoided"; Issue #3 row | Recorded; accepted |
| D-6 | 401/404 handling: `GrantExpiredException` keeps a creation-path 401; expired bound session reads unify into 404 | Issue #6 row (handler distinguishes by exception type; non-enumeration rationale recorded) | Recorded; accepted |

**Unrecorded deviations found:** none on the wire contract.

**Contract observations (P2):**
- The §5.2 GET prose ("Returns owned unexpired session summary, context while
  accessible, current/open turn, report status…") is superseded by D-4, but
  `docs/05` itself still reads as if context were included; the deviation lives
  only in the ledger. Fold into the canonical delta (P1-1).
- No `Idempotency-Key` on GET/PATCH/prepare/DELETE matches §5.2/§4 (§4 says
  "mutating single-use operations"; PATCH/prepare/DELETE are not key-gated and
  each has a recorded rationale) — conformant, noted for completeness.

---

## 6. Findings

Severity per Issue #11 conventions (P0 = blocks checkpoint; P1 = reopens an
implementation issue; P2 = record and dispose). **No P0.**

### P1 findings

**P1-1 — Canonical document set does not define the shipped M2 (documents
disagree with the board-approved milestone).**
Files: `docs/05_DATA_AND_API.md` (§2 header "not implemented by M1, does not
apply to M2, must not be used to infer an M2 database, token, idempotency…
boundary"; §5 "future-scoped and are not mapped to M2"), `docs/07_MILESTONE_RULES.md`
§6 ("Checkpoint B — M0.3 canonical closure"), `docs/08_MILESTONE_PLAN.md`
(M2 = shadowing pilot; interview = "retained v0.2 interview work is
future-scoped and is not M2 evidence"), `docs/09_TRACEABILITY.md` §5.
Evidence: Issues #2–#10 (all closed as "[M2]") implemented the interview slice;
this review's §4 table shows all of it tested and green.
Impact: Checkpoint B's own evidence base rests on a milestone definition that
exists only on the GitHub board, not in the canonical v0.3 set. Per AGENTS.md
architecture-authority rules this requires an owner-approved canonical delta
(new docs revision or ADR) before M2 is declared Done.
Reopens: none for behaviour; blocks closure of **#11** and gates M2 Done.
Disposition: HUMAN-FIRST owner decision — approve a canonical revision that
(a) redefines M2 as the anonymous draft-session slice and defers the shadowing
pilot, or (b) declares #2–#10 a separately approved adaptive-interview cut line.

**P1-2 — Issue #11's premise ("another or expired token cannot access a
session…") is tested and green, but the checkpoint label it anchors
("Checkpoint B — M0.3") already names a completed, different checkpoint.**
File: `docs/07_MILESTONE_RULES.md` line 98.
Evidence: M0.3 closed 2026-08-28 (backend ledger row "Recorded the approved M0.3
canonical closure…"); Issue #11 opens a second "Checkpoint B" for M2.
Impact: milestone-rule ambiguity — a future audit cannot tell which gate "M2
Checkpoint B" refers to.
Reopens: **#11** (metadata/scope), not the implementation issues.
Disposition: rename the gate (e.g. "M2 closure gate") in the canonical delta of
P1-1.

**P1-3 — RTM has no rows mapping the implemented M2 interview requirements to
their evidence.**
File: `docs/09_TRACEABILITY.md` §5 (all interview rows "M3+ … not evidence of
M2 or current implementation") vs the implemented, tested surface listed in §4
above.
Impact: mechanical RTM coverage claim ("Every SRS … ID is mechanically
represented") is true only under the v0.3 M2 definition; under the board's M2
it is false — the implemented slice's FR/BR/AS IDs have no M2 evidence rows.
Reopens: **#11** (documentation part) and depends on the P1-1 delta.
Disposition: add mapped rows (or an explicit supersession note) when the P1-1
canonical revision lands.

### P2 findings

**P2-1 — Secret-scan CI fails soft: `fail-on-leak: false`.**
File: `.github/workflows/secret-scan.yml` (reusable `529-studio/.github`
secret scan, `fail-on-leak: false`). Current runs are green, but a leak would
not fail the gate. Reopens: none (repo config); recommend owner set
`fail-on-leak: true` or add a compensating gitleaks job.

**P2-2 — `full`'s backend check can pass up-to-date after `fast` without
re-executing tests in the same checkout** (observed here: `> Task :check
UP-TO-DATE`). Test evidence for that invocation is carried by the earlier
executed run; CI always runs cold. Informational; no action required for this
checkpoint, but a `--rerun-tasks` habit for release-gate runs is cheap
insurance.

**P2-3 — `frontend/PROJECT_STATUS.md` header text** says "no M2 route … exists"
and "Issues #9 and #10 remain stale" while the same file's change log (2026-12-19
rows) records Issue #10 as implemented. Internal inconsistency in the ledger
stale-boundary paragraph vs the current capability/change log. Reopens: none
(doc-only); fix with the P1-1 documentation pass.

**P2-4 — Issue #10's mandatory live-browser E2E is recorded in ledger prose and
three PNGs but is not reproducible from a committed script** (no Playwright
spec file in `frontend/`). Reopens: none for M2 (manual evidence accepted by
the working agreement); consider committing the Playwright flow for M6
retention work.

**P2-5 — `CLAUDE_MILESTONE_PROMPT.md` sits at repo root** and predates the M2
implementation; it duplicates workflow guidance that now lives in AGENTS.md /
docs/12. Harmless, but it is a stale instruction surface that could mislead a
future agent. Reopens: none (doc-only).

### Informational

- **I-1** — `docs/05` §1.3 requires the implementation Issue to "choose and
  test one representation" for invalid manifests; the M2 slice on the board has
  no manifest adapter at all (deferred with the shadowing pilot). Consistent
  with P1-1; listed so the delta covers it.

### Explicitly verified non-findings (negative results)

- No session `FAILED` state exists (`sessionStates_areTheCanonicalEnumWithoutAFailedState`).
- No learner audio, STT, provider, turn, or report surface was added (schema
  allow-list tests pin exactly two tables; V1/V2 only).
- No candidate text, token, hash, or fingerprint in any response body or
  captured ECS log (per-endpoint privacy tests + static frontend source scans).
- No `.env` files exist in backend/frontend; `.env.example` contains only
  local Postgres/ports placeholders; `compose.yaml` sets `GEMINI_API_KEY: ""`;
  no `sk-`/`AIza`/API-key literals anywhere in `backend/src` or `frontend/src`;
  no `NEXT_PUBLIC_` secret (only a doc comment mentioning the public base URL).
- No `console.*` call in `frontend/src` (static scans in both frontend test
  files assert this continuously, not just at review time).
- No live provider path: fake/no-provider default everywhere; smoke ran with an
  empty key.

---

## 7. Domain-invariant proof names (brief items 4–6 cross-reference)

Named proofs beyond the §4 table: DRAFT/READY-only, no FAILED →
`sessionStates_areTheCanonicalEnumWithoutAFailedState`; freeze exactly once →
`frozenValidatedAt_recordsSuppliedInstantExactlyOnce` +
`repeatedPrepareInReadyReturnsTheExistingResultWithoutSecondMutation`;
`expiresAt = createdAt + 24h` →
`rehydrate_rejectsExpiresAtThatDriftsFromCreatedAtPlus24h`; inclusive expiry →
`isExpired_boundaryIsInclusiveAtExpiresAt` +
`expiryBoundaryAllowsOneInstantBeforeAndRejectsExactExpiryWithoutDeleting`
(row proven still present after rejection); `assertAccessible` on every read
path → referenced by `ReadInterviewSessionService`,
`OwnedSessionWriterDiscovery` (PATCH/prepare), `DeleteInterviewSessionService`;
fail-closed rehydrate → `rehydrate_rejectsNullId`,
`rehydrate_rejectsFrozenContextInDraftState`,
`rehydrate_rejectsUnfrozenContextFromReadyOnwards`,
`prepareBlankStoredContextFailsClosedThenValidContextPreparesIdempotently`;
cross-grant uniform 404 →
`crossGrantIterationBetweenTwoSessionsAlwaysYieldsTheUniform404`; replay 200 vs
shifted 409 → `sameKeyAndSameFingerprintReplaysExistingSessionWith200` vs
`sameKeyWithDifferentFingerprintIsIdempotencyConflict`; fingerprint injectivity
→ `SessionCreationRequestFingerprintTest` +
`delimiterAmbiguityAcrossFieldsIsIdempotencyConflictNotReplay`; delete rollback
atomicity → `rollbackOnSyntheticCommitFailureLeavesSessionAndGrantIntact`;
browser-storage privacy scans → both frontend static-scan tests +
`rawTokenRawKeyAndCandidateTextNeverAppearInStorageOrLogs` +
`noTokenOrCandidateTextRemainsInStorageOrLogsAfterDelete`.

---

## 8. GitHub readback (issue list)

```
#2  CLOSED [M2] Model draft session aggregate and context-freeze rules
#3  CLOSED [M2] Persist access grants and draft sessions with Flyway/JPA
#4  CLOSED [M2] Issue hash-only anonymous access grants
#5  CLOSED [M2] Create draft sessions idempotently and bind access grants
#6  CLOSED [M2] Enforce session ownership and logical expiry on reads
#7  CLOSED [M2] Edit and prepare draft context through conflict-safe APIs
#8  CLOSED [M2] Delete owned sessions and access grants safely
#9  CLOSED [M2] Establish the browser session-token boundary
#10 CLOSED [M2] Build the anonymous setup and READY frontend flow
#11 OPEN   [M2] Verify M2 Checkpoint B isolation, expiry, contracts, and privacy  ← this review
#17 CLOSED [M0.3] Adopt the audited shadowing-first canonical contract
#38 OPEN   [M2] Harden domain rehydration and clock tests (review follow-ups from #2)
```

Matches the expected state: #2–#10 closed, #11 in progress, #38 open backlog.

---

## 9. Scope statement

**No source edits were made.** This review created exactly one file —
`docs/reports/issue11_checkpoint_b_review.md` — and performed no other change to
the worktree. Canonical documents were not modified despite the disagreements
recorded in §6; board writes were not performed (no `APPROVE BOARD WRITE` was
issued for this review). Nothing was pushed or merged. The commit on
`review/11-checkpoint-b` contains only this file.
