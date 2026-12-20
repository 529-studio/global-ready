# Requirement Traceability

Status: Canonical v0.4
Last updated: 2026-12-19

Delivery order: M1 historical scaffold -> M0.3 canonical closure (historical)
-> **M2 anonymous draft interview-session slice (implemented, Issues #2–#10,
closed via the M2 closure gate Issue #11)** -> M3 next product milestone (not
yet opened) -> deferred shadowing pilot / conditional later work. Every SRS
requirement, business rule, non-functional requirement, and acceptance
scenario is represented below with its current milestone and evidence status.

Reviewer modes:

- `HUMAN-FIRST`: owner approval is required for product, architecture,
  privacy, accessibility, rights, security, data, or recovery boundaries;
- `AI-IMPLEMENT`: approved deterministic mechanics may be implemented with
  test-first evidence and human review;
- `AI-REVIEW`: Codex may inspect evidence but cannot authorise a boundary.

## 1. M2 implemented anonymous draft interview slice

Evidence is taken from the implemented checkout at `d43b467` and the Issue #11
review report §4 (`docs/reports/issue11_checkpoint_b_review.md`).

### 1.1 Functional requirements

| Requirement | Milestone | Implemented evidence | Reviewer |
|---|---|---|---|
| FR-001 | M2 | `AccessGrantIssuanceIntegrationTests` (`issuesBearerTokenWithUnboundExpiryExactlyFifteenMinutesAfterIssuance`, `responseCarriesExactlyAccessTokenAndUnboundExpiresAt`, `repeatedIssuanceProducesDistinctTokensAndDistinctStoredHashes`, `persistedGrantRowStoresOnlyTheHashAndNeverTheRawToken`); `SecureTokenGeneratorTests` | HUMAN-FIRST |
| FR-002 | M2 | `AccessGrantIssuanceIntegrationTests`; `CreateInterviewSessionIntegrationTests` (`createReturnsDocumentedDraftContractAndBindsGrant`, `differentKeyOnBoundGrantIsGrantAlreadyBoundWithoutExposure`, `concurrentSameGrantCreationYieldsExactlyOneSession`); `InterviewPersistenceIntegrationTests` (`secondSessionForOneGrantIsRejected`) | HUMAN-FIRST |
| FR-004 | M2 | `DeleteInterviewSessionIntegrationTests` (`ownerDeleteReturns204WithNoBodyAndRemovesSessionGrantAndIdempotencyMetadata`, `rollbackOnSyntheticCommitFailureLeavesSessionAndGrantIntact`); `InterviewPersistenceIntegrationTests` (`ownedDeleteUseCaseRemovesSessionGrantAndIdempotencyMetadataTogether`); turns/report deletion deferred | HUMAN-FIRST |
| FR-005 | M2 | No audio/STT path exists (`InterviewPersistenceIntegrationTests` two-table allow-list; frontend static privacy scans in `access-token-store.test.mjs`/`setup-flow.test.mjs`); Issue #11 review §6 non-findings | HUMAN-FIRST |
| FR-006 | M2 | `InterviewSessionTest` (`create_returnsDraftSessionWithCanonicalFixedBoundaries`, `rehydrate_rejectsExpiresAtThatDriftsFromCreatedAtPlus24h`); `CreateInterviewSessionIntegrationTests` (`createReturnsDocumentedDraftContractAndBindsGrant`) | HUMAN-FIRST |
| FR-007 | M2 | `InterviewSessionTest` (`isExpired_boundaryIsInclusiveAtExpiresAt`, `assertAccessible_*`); `ReadInterviewSessionIntegrationTests` (`expiryBoundaryAllowsOneInstantBeforeAndRejectsExactExpiryWithoutDeleting`); `EditAndPrepareInterviewSessionIntegrationTests` (`patchExpiredSessionReturnsTheUnified404AndLeavesTheRowUnchanged`, `prepareExpiredSessionReturnsTheUnified404`); `DeleteInterviewSessionIntegrationTests` (`expiredSessionDeleteReturnsTheUnified404AndKeepsBothRows`) | HUMAN-FIRST |
| FR-010 | M2 | `CandidateContextTest`; `CreateInterviewSessionIntegrationTests` validation cases; `frontend/tests/setup-flow.test.mjs` blank/length/control validation | HUMAN-FIRST |
| FR-011 | M2 | Same as FR-010 plus `InterviewPersistenceIntegrationTests` embedded context columns | HUMAN-FIRST |
| FR-012 | M2 | `CandidateContextTest` optional JD round-trip; `frontend/tests/setup-flow.test.mjs` optional field handling | HUMAN-FIRST |
| FR-013 | M2 | `CandidateContextTest` invalid/blank/length/control-character tests; `EditAndPrepareInterviewSessionIntegrationTests` validation cases; `frontend/tests/setup-flow.test.mjs` | HUMAN-FIRST |
| FR-015 | M2 | `InterviewSessionTest` (`editContext_afterReadyIsRejectedWithoutStateChange`); `EditAndPrepareInterviewSessionIntegrationTests` (`patchHappyPathReplacesContextAndReturnsTheEightFieldVersionedBody`, `patchOnReadySessionReturns409SessionInvalidStateWithoutMutating`) | HUMAN-FIRST |
| FR-016 | M2 | `InterviewSessionTest` (`prepare_fromDraftWithValidContextTransitionsToReadyAndFreezesContext`, `withText_afterFreezeIsRejectedAndValuesRemainFrozen`); `EditAndPrepareInterviewSessionIntegrationTests` (`prepareHappyPathFreezesContextOnceAndReturnsTheReadyVersionedBody`, `repeatedPrepareInReadyReturnsTheExistingResultWithoutSecondMutation`) | HUMAN-FIRST |
| FR-020 | M2 | `InterviewSessionTest` creation invariants; `CreateInterviewSessionIntegrationTests` response mode assertion; `frontend/tests/setup-flow.test.mjs` fixed-mode display | HUMAN-FIRST |
| FR-021 | M2 | `InterviewSessionTest` fixed maxTurns 6; `InterviewPersistenceIntegrationTests` (`answeredTurnCountCheckConstraintRejectsOutOfBounds`); turn execution future | HUMAN-FIRST |
| FR-022 | M2 | `frontend/tests/setup-flow.test.mjs` fixed-summary/no-selectors assertions; Issue #11 review §4 live-browser flow | HUMAN-FIRST |
| FR-023 | M2 | `frontend/tests/setup-flow.test.mjs` fixed configuration/languages/UTC expiry/consent wording assertions; live compose E2E `docs/evidence/draft-view.png` | HUMAN-FIRST |
| FR-024 | M2 | `InterviewSessionTest` (`create_returnsDraftSessionWithCanonicalFixedBoundaries`); `CreateInterviewSessionIntegrationTests` (`createReturnsDocumentedDraftContractAndBindsGrant`) | HUMAN-FIRST |
| FR-025 | M2 | `InterviewSessionTest` (`prepare_afterReadyIsRejectedWithoutStateOrContextChange`); `EditAndPrepareInterviewSessionIntegrationTests` (`patchOnReadySessionReturns409SessionInvalidStateWithoutMutating`, `staleExpectedVersionReturns409AndLeavesTheRowUnchanged`) — implemented DRAFT/READY slice; later transitions future | HUMAN-FIRST |

### 1.2 Business rules

| Rule | Milestone | Implemented evidence | Reviewer |
|---|---|---|---|
| BR-001 | M2 | `InterviewSessionTest` aggregate/context invariants; `InterviewPersistenceIntegrationTests` two-table schema; turns/report future-scoped | HUMAN-FIRST |
| BR-002 | M2 | `CreateInterviewSessionIntegrationTests` (`differentKeyOnBoundGrantIsGrantAlreadyBoundWithoutExposure`, `concurrentSameGrantCreationYieldsExactlyOneSession`); `InterviewPersistenceIntegrationTests` (`secondSessionForOneGrantIsRejected`) | HUMAN-FIRST |
| BR-003 | M2 | `InterviewSessionTest` freeze-once tests; `EditAndPrepareInterviewSessionIntegrationTests` (`prepareHappyPathFreezesContextOnceAndReturnsTheReadyVersionedBody`, `repeatedPrepareInReadyReturnsTheExistingResultWithoutSecondMutation`) | HUMAN-FIRST |
| BR-004 | M2 | `InterviewSessionTest` fixed `expiresAt = createdAt + 24h` and inclusive expiry; `ReadInterviewSessionIntegrationTests` expiry-boundary test | HUMAN-FIRST |
| BR-011 | M2 | `CreateInterviewSessionIntegrationTests` (`sameKeyAndSameFingerprintReplaysExistingSessionWith200`, `sameKeyWithDifferentFingerprintIsIdempotencyConflict`, `delimiterAmbiguityAcrossFieldsIsIdempotencyConflictNotReplay`); `SessionCreationRequestFingerprintTest`; other operations future | HUMAN-FIRST |
| BR-012 | M2 | `InterviewSessionTest` (`assertAccessible_*`); `ReadInterviewSessionIntegrationTests`; `EditAndPrepareInterviewSessionIntegrationTests`; `DeleteInterviewSessionIntegrationTests` expiry cases | HUMAN-FIRST |

### 1.3 Non-functional requirements

| Requirement | Milestone | Implemented evidence | Reviewer |
|---|---|---|---|
| NFR-005 | M2 | CI workflow contains `APP_AI_PROVIDER: fake`, `GEMINI_API_KEY: ""`; `./scripts/verify.sh smoke` zero-key path | AI-REVIEW |
| NFR-021 | M2 | Environment-only configuration; `compose.yaml` empty Gemini key; no secret literals in `backend/src` or `frontend/src` (Issue #11 review §6) | AI-REVIEW |
| NFR-022 | M2 | `AccessGrantIssuanceIntegrationTests`; `ReadInterviewSessionIntegrationTests`/`EditAndPrepareInterviewSessionIntegrationTests`/`DeleteInterviewSessionIntegrationTests` token-hash binding and ownership tests | HUMAN-FIRST |
| NFR-023 | M2 | `AccessGrantIssuanceIntegrationTests` (`successfulIssuanceNeverWritesTheTokenToCapturedOutput`); `frontend/tests/access-token-store.test.mjs` (`token is attached only as Authorization header; absent from URL and body`, static source scan) | HUMAN-FIRST |
| NFR-024 | M2 | `DeleteInterviewSessionIntegrationTests` (`noTokenOrCandidateTextRemainsInStorageOrLogsAfterDelete`); frontend static source scans in both test files | HUMAN-FIRST |
| NFR-025 | M2 | `SecureTokenGeneratorTests`; `AccessGrantIssuanceIntegrationTests` randomness/hash-only tests; `InterviewSessionTest`/`ReadInterviewSessionIntegrationTests` expiry invalidation | HUMAN-FIRST |
| NFR-041 | M2 | OpenAPI assertions in `AccessGrantIssuanceIntegrationTests`, `CreateInterviewSessionIntegrationTests`, `ReadInterviewSessionIntegrationTests`, `EditAndPrepareInterviewSessionIntegrationTests`, `DeleteInterviewSessionIntegrationTests` | AI-IMPLEMENT |
| NFR-042 | M2 | Complete backend suite (122 tests / 0 failures across 14 suites) and frontend 39/0 Node tests across domain, API slice, persistence, concurrency, and privacy paths | HUMAN-FIRST |
| NFR-043 | M2 | `InterviewPersistenceIntegrationTests` (`cleanMigrationAppliesOnceAndHibernateValidates`, schema allow-lists); Flyway V1/V2 | HUMAN-FIRST |
| NFR-044 | M2 | CI independent backend/frontend jobs; `./scripts/verify.sh full` | AI-REVIEW |
| NFR-045 | M2 | `frontend/tests/setup-flow.test.mjs` labelled controls/alerts/locked READY; Issue #11 review §4 live-browser keyboard Tab evidence | HUMAN-FIRST |
| NFR-046 | M2 | `InterviewSessionTest` injected-clock expiry/freeze tests; integration expiry tests instantiate controlled clocks | HUMAN-FIRST |

### 1.4 Acceptance scenarios

| Scenario | Milestone | Implemented evidence | Reviewer |
|---|---|---|---|
| AS-06 | M2 | `ReadInterviewSessionIntegrationTests` (`foreignTokenAndNonexistentSessionReturnTheSameNonEnumerating404`, `unboundGrantReturnsTheSame404BodyAsAForeignToken`, `crossGrantIterationBetweenTwoSessionsAlwaysYieldsTheUniform404`) | HUMAN-FIRST |
| AS-07 | M2 | `ReadInterviewSessionIntegrationTests` (`expiryBoundaryAllowsOneInstantBeforeAndRejectsExactExpiryWithoutDeleting`); `InterviewSessionTest` inclusive expiry; scheduled physical purge deferred | HUMAN-FIRST |
| AS-08 | M2 | `CreateInterviewSessionIntegrationTests` (`sameKeyAndSameFingerprintReplaysExistingSessionWith200`, `sameKeyWithDifferentFingerprintIsIdempotencyConflict`); other operations' idempotency future | HUMAN-FIRST |

## 2. Deferred shadowing pilot (not M2)

These mappings preserve the deferred shadowing planning contract. They are not
M2 evidence and require a separately approved canonical delta before product
work.

| Requirement | Milestone | Planned evidence after approval | Reviewer |
|---|---|---|---|
| FR-100–FR-109 | Deferred shadowing pilot | MockMvc public metadata contract; content-validator manifest/WebVTT and rights fixtures; Vitest playback-generation/recovery tests; React Testing Library concealment/accessibility/text-fallback tests; Playwright browser-direct media flow; owner manual Chrome evidence | HUMAN-FIRST |
| BR-100–BR-103 | Deferred shadowing pilot | Vitest stale-generation tests; copy/self-attestation review; manifest/WebVTT one-to-one validation; schema/storage/network privacy guard tests | HUMAN-FIRST |
| NFR-050–NFR-054 | Deferred shadowing pilot | Privacy/notice wording review; zero-key clean-clone smoke; rights/hash fail-closed fixtures; accessibility-tree/keyboard tests; architecture and schema evidence proving `com.globalready.shadowing` carries no media bytes | HUMAN-FIRST |
| AS-09–AS-14 | Deferred shadowing pilot | Complete-pass/forward-seek/stale-recovery Vitest tests; Playwright concealment/network/storage inspection; zero-key browser-direct media path; rights/hash fail-closed content validation | HUMAN-FIRST |

## 3. Future adaptive interview execution (M3+ / conditional)

These rows preserve the approved execution contract without reporting it
implemented. They require a separately approved canonical delta and backlog.

| Requirement | Milestone | Future evidence | Reviewer |
|---|---|---|---|
| FR-003 | M3+ voice execution | consent copy/flow test before microphone capture | HUMAN-FIRST |
| FR-014 | M3+ provider execution | grounding/anti-hallucination fixtures and report evidence validation | HUMAN-FIRST |
| FR-026–FR-029 | M3+ session execution | early-end, answered-turn threshold, sixth-answer automatic end, independent status tests | HUMAN-FIRST |
| FR-030–FR-034 | Future voice execution | browser capability/manual corpus, permission, recovery, visible text, and microphone-test evidence | HUMAN-FIRST |
| FR-040–FR-050 | M3+ execution/provider | answer-first commit, untrusted delimiters, transaction-boundary, idempotency, timeout/retry, and duplicate-turn tests | HUMAN-FIRST |
| FR-060–FR-065 | M3+ execution | turn persistence, final-text vs interim-text, transcript derivation, no-edit, blank-answer tests | HUMAN-FIRST |
| FR-070–FR-079 | Conditional report milestone | report eligibility/schema/evidence/no-score/no-sample/retry tests | HUMAN-FIRST |
| FR-090–FR-094 | Conditional retention milestone | injected-clock selection, startup/scheduled cleanup, cascade, repeated-delete, and offline-limitation tests | HUMAN-FIRST |
| BR-005–BR-010 | M3+ / conditional report | answer commit, provider failure preservation, no seventh turn, report minimum-evidence, same-session evidence, no-score/no-sample schema tests | HUMAN-FIRST |
| NFR-001–NFR-004 | M3+ / conditional | stage-duration logging, local latency measurement, UI processing feedback, provider timeout tests | HUMAN-FIRST |
| NFR-006 | M3+ | five-session fake-provider isolation test | HUMAN-FIRST |
| NFR-020 | Conditional public deployment | TLS verification | HUMAN-FIRST |
| NFR-026 | Conditional public deployment | owner-approved rate-limit test | HUMAN-FIRST |
| NFR-040 | M3+ | package/dependency and provider adapter tests | HUMAN-FIRST |
| AS-01–AS-05 | M3+ / conditional report | fake-provider happy path, voice-unavailable text fallback, provider failure recovery, hallucination guard, and turn-cap concurrency/E2E tests | HUMAN-FIRST |

## 4. Coverage result

- Every SRS functional, business-rule, non-functional, and acceptance-scenario
  ID is mechanically represented in this RTM.
- M2 implemented IDs FR-001–FR-007, FR-010–FR-016, FR-020–FR-025,
  BR-001–BR-004, BR-011–BR-012, NFR-005, NFR-021–NFR-025, NFR-041–NFR-046, and
  AS-06–AS-08 are mapped to named backend/frontend tests and live-browser
  evidence; none is unmapped within the implemented slice.
- Deferred shadowing IDs FR-100–FR-109, BR-100–BR-103, NFR-050–NFR-054, and
  AS-09–AS-14 are explicitly deferred and are not M2 evidence.
- Future adaptive interview execution IDs remain future-scoped to M3 or
  conditional later work and are not M2 evidence.
- Architecture, privacy, accessibility, media-rights, data, security, and
  recovery decisions remain HUMAN-FIRST.
