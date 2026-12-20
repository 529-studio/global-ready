# Global-Ready repository instructions

These rules align with the organization-wide agent guidelines in
`529-studio/projectKV` (`AGENTS.md` rules 1–14); project-specific invariants
below take precedence where they are stricter.

## Sources of truth

- Canonical Product Brief, SRS, ADRs, domain/data model, API contract,
  milestone plan, requirement traceability matrix, and changelog define
  intended behavior.
- The current checkout, build files, tests, and Git history define the actual
  implementation state and exact commands.
- Never restore or copy implementation from an old ZIP or archived source.
- If source, tests, and canonical documentation disagree, report the exact
  files and behavior. Do not silently rewrite either side.

## Project constraints

- This is a zero-cost portfolio/capstone project.
- Preserve the existing monorepo and modular-monolith architecture.
- Do not introduce microservices, paid infrastructure, or paid SaaS.
- Use dependency and runtime versions already locked by the repository.
- Fake AI providers are the default clean-clone and CI configuration.
- Gemini is opt-in through explicit environment configuration.
- Real Gemini calls are never part of normal CI.

## M2 anonymous draft interview invariants

M2 is the implemented anonymous draft interview-session slice (Issues #2–#10,
ADR-0006). These invariants are active in the current runtime:

- InterviewSession is the aggregate root; CandidateContext is its owned
  embedded value object and becomes immutable at READY.
- Session states are DRAFT, READY, ACTIVE, ENDED, ABANDONED, with effective
  EXPIRED computed when `now >= expiresAt`. There is no session FAILED state.
  M2 implements the DRAFT/READY lifecycle only.
- Fixed mode is `PROJECT_DEEP_DIVE`; fixed maxTurns is 6; `expiresAt` is set
  once at creation to `createdAt + 24h` using the injected `Clock`. Every read
  and write rejects expiry immediately and inclusively.
- Anonymous access grants use cryptographically secure random tokens, stored
  only as SHA-256 hashes server-side, returned once, never logged or put in
  URLs, and expiring 15 minutes after issuance while unbound. An unbound grant
  binds to at most one session (`interview_session.grant_id` unique FK plus V2
  idempotency columns on the grant).
- Session creation is idempotent: same Idempotency-Key + same canonical
  request fingerprint returns the existing session; different fingerprint is a
  conflict; a different key on a bound grant conflicts without exposing data.
- Foreign, unbound, nonexistent, and logically expired session reads/writes
  return one uniform non-enumerating 404 `SESSION_NOT_FOUND`; missing,
  malformed, or unknown bearer headers return uniform 401 `GRANT_INVALID`.
- Context edits are DRAFT-only with optimistic `expectedVersion`; prepare
  validates and freezes the context once at the injected clock instant, and
  replaying prepare in READY returns the existing result without mutation.
- Owned DELETE removes the session, bound grant, and idempotency metadata
  atomically; replaying with the deleted token returns uniform 401
  `GRANT_INVALID` (never enumerating or resurrecting state).
- Schema is exactly Flyway V1/V2 with two application tables
  (`anonymous_access_grant`, `interview_session`); no turn, report, media,
  attempt, or profile table exists.
- The browser keeps the raw token only in `sessionStorage` under one key,
  sends it only in Authorization headers, clears it after DELETE or
  unrecoverable 401, and never persists candidate context or error bodies.
- M2 has no turn execution, speech/STT, AI provider, report, retention
  scheduler, media path, or `/practice` route.
- Evidence combines Spring JUnit/MockMvc contract tests,
  PostgreSQL/Testcontainers persistence/rollback tests, dependency-free Node
  frontend tests, and one focused live compose Chromium E2E flow with database
  readbacks.

## Deferred shadowing invariants

The invariants below govern the **deferred shadowing pilot** only. They are
not M2 implementation and apply only after a separately approved canonical
delta opens that milestone (ADR-0005):

- Spring owns the public, read-only exercise metadata/content contract only.
- The browser fetches reference media and captions directly from the
  deterministic repository fixture or a separately approved public origin.
- The backend and database never upload, store, proxy, stream, or persist
  media bytes.
- One versioned manifest is the exercise source of truth; WebVTT is derived
  and must remain in one-to-one cue correspondence with it.
- Transfer unlocks only after reset, start, no forward seek, and the current
  playback generation's native `ended` event. Stale events cannot unlock a
  newer generation.
- Reference playback is system-observed. Speaking completion is self-attested,
  transcript hiding is UI-only concealment, and the product must not claim
  speech verification.
- The deferred pilot has no learner persistence, learner audio capture, STT,
  AI provider, anonymous session token, report, or backend/database media path.
- Every real human asset must pass the media-rights and provenance gate before
  merge; private releases remain outside Git.
- Planned evidence combines Spring JUnit/MockMvc contract tests, Vitest state
  tests, React Testing Library component/accessibility checks, and one focused
  Playwright Chromium flow.

## Future adaptive interview execution invariants

The invariants below apply only after a separately approved canonical adaptive
interview execution milestone opens. They do not describe M2 or the current
runtime. The aggregate, context freeze, anonymous token, logical expiry, and
operation-specific creation idempotency rules are already implemented in M2 as
described above; the remaining execution scope is future:

- A session owns its turns and at most one report.
- Report states are NOT_STARTED, PENDING, COMPLETE, and FAILED.
- A follow-up consumes one turn; the candidate can end the interview early.
  Session ending rules and the six-turn execution cap are future-scoped.
- The frontend submits only the candidate's final transcript.
- The backend persists and commits the answer before invoking the AI provider.
- Provider calls happen outside database transactions.
- Provider failure preserves the answer and supports idempotent retry.
- Session start, turn submission, retry, and report generation use
  operation-specific idempotency keys.
- Reports contain one to three improvement priorities, no numeric score, and
  no complete sample answer.
- Raw audio is not persisted. Browser speech recognition may involve browser
  or vendor processing. Text input fallback is mandatory.
- Fake-provider tests are deterministic. Real Gemini behavior is checked with
  a small manual evaluation corpus.

## Security and privacy

- Never log tokens, CV/JD contents, candidate answers, raw provider payloads,
  raw audio, environment files, or credentials.
- Never print or copy GitHub or provider tokens into chat, files, test output,
  issue bodies, or pull requests.
- Do not add secrets to the repository.
- **Zero hardcoded secrets**: all secrets load dynamically from gitignored
  `.env` or environment variables; fallback values in code must be `""` or
  fail-fast termination — never credential strings. Templates and
  `.env.example` use uppercase angle-bracket placeholders only.
- Do not weaken authentication, expiration, redaction, or transaction rules
  merely to make tests pass.

## Working agreement

- Read this file, the closest nested AGENTS.md, relevant canonical documents,
  and existing tests before editing.
- Inspect git status and preserve user changes.
- Work on one GitHub issue per branch.
- Keep changes inside the issue scope. Record unrelated findings separately.
- **Estimation mandate**: before starting any issue or task, provide an explicit
  completion time estimate (active effort hours and delivery window) that
  honestly reflects sound, root-cause implementation — never anchored to
  shortcut effort.
- **End-to-end bug reproduction**: when investigating a bug or regression,
  reproduce the failure end-to-end from a real client perspective before
  fixing; passing unit tests alone is never sufficient.
- Do not commit, push, open a PR, modify GitHub Issues, or change Project fields
  unless the user explicitly authorizes that external write.
- GitHub board writes require the exact approval phrase:
  APPROVE BOARD WRITE
- Auto-merge must never be enabled; human review and manual merge are required.
  When the owner delegates review/merge authority for a scoped batch in writing
  (on record in the sprint conversation), the delegated scope may be
  self-reviewed and merged with a create-merge-commit only after CI is fully
  green and end-to-end evidence exists.
- Changes to aggregates, state machines, transaction boundaries, idempotency,
  anonymous tokens, expiration, security, or database migrations are
  HUMAN-FIRST: propose the design and wait for human approval before coding.
- Do not claim completion for checks that were not run.
- **Living documentation**: whenever a task or PR lands, audit and synchronize
  affected docs under `docs/`, the root `README.md`, and the status ledger; the
  codebase, git history, and PR list are the sole source of truth.
- **Manual E2E evidence**: before opening a PR or closing an issue, execute an
  explicit manual scenario checklist against live running services (real HTTP,
  real browser for UI) and capture empirical evidence; automated unit tests
  alone never qualify a change as done.

## Project status discipline

- Every repository commit made after the status-ledger baseline must update at
  least one of `backend/PROJECT_STATUS.md` or `frontend/PROJECT_STATUS.md`.
- A commit that changes a backend area must update the backend status file; a
  frontend change must update the frontend status file; a cross-cutting change
  affecting both delivery surfaces must update both.
- Record the resulting capability or limitation, exact verification evidence,
  and Issue/PR or canonical decision reference. Do not use a generic
  "status updated" entry.
- Status files must never contain tokens, credentials, CV/JD text, candidate
  answers, provider payloads, raw audio, or environment-file values.

## Architecture authority and development style

- The human owner is the final product and architecture authority. The owner
  approves canonical boundaries, ADRs, aggregate/state models, public API/data
  contracts, dependencies, security/privacy decisions, and recovery strategy.
- Codex may investigate evidence, present architectural options and trade-offs,
  and implement an approved design. It must not silently introduce a new
  architectural pattern, dependency, persistence boundary, or provider.
- An implementation conflict with an approved architecture or ADR stops the
  Issue. Report the exact conflict and obtain an owner-approved spec or ADR
  amendment before continuing.
- Production behavior changes follow test-driven development: establish the
  smallest failing test for the intended behavior or reproduced defect, make
  the minimum implementation pass, then refactor while the suite stays green.
- Confirm that the RED failure is caused by the missing behavior, not a broken
  fixture or environment. Do not commit the deliberate failing state.
- Use the lowest useful test level. Add integration/contract/manual evidence
  where a unit test cannot prove persistence, transaction, browser, provider,
  migration, accessibility, or clean-clone behavior.
- Documentation, media, and configuration-only work must define an executable
  validation first where practical; it must not invent a meaningless unit test
  merely to claim TDD.

## Pull requests, documentation hygiene, and CI gate

- Every PR description starts with `Close #<issue-number>` (or `Refs #<n>` only
  for multi-stage preparatory PRs whose acceptance criteria complete later);
  informal phrasing such as "Addresses #n" is prohibited. PRs follow
  `.github/pull_request_template.md` when present.
- Documentation is a recurring context cost: locate before reading (grep +
  ranged reads), never duplicate content between always-loaded entry files and
  on-demand docs, and keep large documents navigable with a table of contents.
- A PR, task, or issue is never complete while any CI check, security scan, or
  code-scanning alert is pending, failing, or flagged; resolve findings at root
  cause on the feature branch with empirical verification.

## Verification commands

Run these exact commands from the repository root:

- Fast verification: `./scripts/verify.sh fast`
- Full verification: `./scripts/verify.sh full`
- Documentation/contract verification: `./scripts/verify.sh docs`
- Local clean-clone smoke run: `./scripts/verify.sh smoke`

## Definition of done

A task is done only when:

- Its acceptance criteria and issue-specific Definition of Done are met.
- Relevant tests were added or updated and the required commands exit zero.
- The diff was reviewed for scope, regressions, privacy, and secret leakage.
- API, data model, ADR, and traceability documentation are updated when
  externally visible behavior changes.
- The final report lists changed files, commands run, results, known risks,
  and anything not verified.
