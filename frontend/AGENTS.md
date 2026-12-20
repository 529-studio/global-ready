# Frontend instructions

These instructions supplement the repository root instructions for `frontend/`.

- Use Node 24.19.0, npm, the committed lockfile, Next.js App Router, and strict
  TypeScript versions already selected by the repository.
- Read the backend base URL from `NEXT_PUBLIC_API_BASE_URL`; never expose
  database or provider credentials to the browser.

## M2 anonymous draft interview boundary

- The implemented M2 frontend is the anonymous setup/READY flow in
  `src/lib/setup-flow.ts`, `src/lib/setup-flow-browser.ts`,
  `src/lib/access-token-store.ts`, `src/lib/api-client.ts`,
  `src/components/setup-flow.tsx`, `src/components/setup-flow-view.tsx`, and
  `src/app/page.tsx`.
- Keep the raw anonymous token only in `sessionStorage` under one constant key,
  send it only in the Authorization header, never put it in URLs, bodies,
  logs, cookies, or localStorage, and clear it after DELETE or unrecoverable
  401 responses.
- Reuse one session-creation `Idempotency-Key` per operation across retries and
  generate a fresh key after explicit reset/delete.
- Route same-origin `/api/v1/*` requests through `next.config.ts` rewrites so
  the token never crosses origins. Keep candidate context in request/component
  memory only; never persist, log, or analytics-track candidate text, error
  details, or response bodies.
- Keep the view accessible: labelled inputs, role="alert" errors, truthful
  READY locked state, fixed configuration and UTC expiry summary, and no
  microphone or speech API use in M2.
- Follow RED -> GREEN -> REFACTOR for frontend behavior. Start with a failing
  dependency-free Node state/adapter/privacy test at the lowest useful level,
  and retain live-browser compose evidence for UI flows.
- Run frontend-only checks from this directory with `npm run check`; use the
  root harness for repository gates.
- Every commit that changes frontend source, tests, build/runtime
  configuration, visible behavior, or these instructions must update
  `frontend/PROJECT_STATUS.md` with evidence in the same commit.

## Deferred shadowing boundary

These rules apply only to the deferred shadowing pilot after a separately
approved canonical delta (ADR-0005). They are not M2 behavior.

- Request the public exercise metadata/content contract from Spring, then
  request approved media and captions directly from their configured origin.
  Never route media bytes through the backend.
- Keep learner transfer text transient in component/application memory. Do not
  intentionally persist, log, analytics-track, place in URLs, or transmit it;
  clear it on completion, reset, navigation, and unmount.
- Transcript hiding is UI-only concealment from the rendered UI and
  accessibility tree, not authentication, DRM, anti-cheat protection, or
  secure browser/OS erasure.
- Reference playback may be system-observed, but learner speaking is
  self-attested. The UI must not claim speech verification or pronunciation
  assessment; non-empty transient text remains the mandatory fallback.
- Remove media listeners and invalidate the active playback generation on
  reset, source replacement, unmount, or fatal error so stale browser events
  cannot unlock transfer.
- Use deterministic Vitest reducer/state evidence, React Testing Library
  component/accessibility evidence, and one focused Playwright Chromium flow.

## Future adaptive interview execution boundary

- Browser-only speech recognition and speech synthesis remain behind
  capability checks for future voice execution; visible text and text-answer
  fallback remain mandatory.
- Submit only final candidate text. Never send or persist raw audio or interim
  speech-recognition text.
- Keep anonymous access metadata out of URLs and sensitive interview content
  out of logs, build output, fixtures, and browser persistence.
