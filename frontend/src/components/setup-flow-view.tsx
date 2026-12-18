/**
 * Presentational view for the M2 anonymous setup flow (Issue #10).
 *
 * Pure display component: it renders one SetupState and dispatches to the
 * actions object. It holds no state of its own, never touches storage or
 * fetch, never logs, and renders only machine-safe messages that come from
 * the state machine's fixed catalogue — never raw server bodies.
 *
 * Accessibility: semantic form controls with visible labels, fieldset
 * grouping, alert regions for errors/notices, keyboard-operable buttons, and
 * a busy region announced to assistive technology.
 */

import type {
  ErrorState,
  SetupState,
} from "../lib/setup-flow";

export interface SetupFlowActions {
  updateForm(patch: Partial<{ targetRole: string; profileText: string; jobDescriptionText: string }>): void;
  submit(): Promise<void>;
  retryCreate(): Promise<void>;
  saveDraft(): Promise<void>;
  prepare(): Promise<void>;
  deleteSession(): Promise<void>;
  resync(): Promise<void>;
}

/** Formats an ISO timestamp as a UTC display string; malformed values hide. */
export function formatExpiryUtc(value: string): string {
  if (!value) return "";
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return "";
  const day = parsed.getUTCDate().toString().padStart(2, "0");
  const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
  const month = months[parsed.getUTCMonth()];
  const hour = parsed.getUTCHours().toString().padStart(2, "0");
  const minute = parsed.getUTCMinutes().toString().padStart(2, "0");
  return `${day} ${month} ${parsed.getUTCFullYear()}, ${hour}:${minute} UTC`;
}

const CONSENT_WORDING =
  "A later milestone may use browser or vendor speech processing if you choose to practise with a microphone. This milestone never requests microphone access, records audio, or stores your text anywhere except your own browser tab for this session.";

function Alert({ error, notice }: { error: ErrorState | null; notice: string | null }) {
  if (!error && !notice) return null;
  return (
    <div role="alert" className="setupAlert">
      {error ? <p>{error.message}</p> : null}
      {notice ? <p>{notice}</p> : null}
    </div>
  );
}

function FixedSummary({ state }: { state: SetupState }) {
  const expiry = state.session ? formatExpiryUtc(state.session.expiresAt) : "";
  return (
    <section className="setupSummary" aria-label="Fixed interview configuration">
      <h2>Fixed configuration</h2>
      <ul>
        <li>
          Mode: <strong>Project deep-dive</strong>
        </li>
        <li>
          Interview language: <strong>English</strong>
        </li>
        <li>
          Feedback language: <strong>Vietnamese</strong>
        </li>
        <li>
          Turn limit: <strong>6</strong> answered turns
        </li>
        <li>
          Lifetime: <strong>24 hours</strong>
          {expiry ? <> — this session expires {expiry}</> : null}
        </li>
      </ul>
      <p className="setupConsent">{CONSENT_WORDING}</p>
    </section>
  );
}

export function SetupFlowView({
  state,
  actions,
}: {
  state: SetupState;
  actions: SetupFlowActions;
}) {
  const busy = state.busy !== null;
  // The server state is authoritative for the session view: a prepare
  // response may still carry the previous state string while the phase has
  // already moved to "ready", and vice versa after a resync.
  const serverState = state.session?.state ?? "";
  const isReady = state.phase === "ready" || serverState === "READY";

  return (
    <main className="shell">
      <section className="hero" aria-labelledby="page-title">
        <p className="eyebrow">M2 · Anonymous setup</p>
        <h1 id="page-title">Global-Ready</h1>
        <p className="lede">
          Practise explaining the software project you already know, in the
          English you need for the interview. No account, no stored audio, no
          speech verification.
        </p>
      </section>

      <Alert error={state.error} notice={state.notice} />

      {state.phase === "anonymous" || state.phase === "submitting" ? (
        <form
          className="setupForm"
          aria-labelledby="setup-title"
          onSubmit={(event) => {
            event.preventDefault();
            if (state.phase === "submitting") {
              void actions.retryCreate();
              return;
            }
            void actions.submit();
          }}
        >
          <h2 id="setup-title">Set up your practice session</h2>
          <div aria-busy={state.phase === "submitting" ? "true" : undefined}>
            <p>
              <label htmlFor="target-role">Target role</label>
              <input
                id="target-role"
                name="targetRole"
                type="text"
                value={state.form.targetRole}
                onChange={(event) => actions.updateForm({ targetRole: event.target.value })}
                disabled={state.phase === "submitting"}
                aria-invalid={state.fieldErrors.targetRole ? true : undefined}
                aria-describedby={state.fieldErrors.targetRole ? "target-role-error" : undefined}
              />
              {state.fieldErrors.targetRole ? (
                <span id="target-role-error" className="setupFieldError">
                  {state.fieldErrors.targetRole}
                </span>
              ) : null}
            </p>
            <p>
              <label htmlFor="profile-text">Your profile</label>
              <textarea
                id="profile-text"
                name="profileText"
                rows={8}
                value={state.form.profileText}
                onChange={(event) => actions.updateForm({ profileText: event.target.value })}
                disabled={state.phase === "submitting"}
                aria-invalid={state.fieldErrors.profileText ? true : undefined}
                aria-describedby={state.fieldErrors.profileText ? "profile-text-error" : undefined}
              />
              {state.fieldErrors.profileText ? (
                <span id="profile-text-error" className="setupFieldError">
                  {state.fieldErrors.profileText}
                </span>
              ) : null}
            </p>
            <p>
              <label htmlFor="job-description-text">Job description (optional)</label>
              <textarea
                id="job-description-text"
                name="jobDescriptionText"
                rows={6}
                value={state.form.jobDescriptionText}
                onChange={(event) => actions.updateForm({ jobDescriptionText: event.target.value })}
                disabled={state.phase === "submitting"}
                aria-invalid={state.fieldErrors.jobDescriptionText ? true : undefined}
                aria-describedby={state.fieldErrors.jobDescriptionText ? "job-description-text-error" : undefined}
              />
              {state.fieldErrors.jobDescriptionText ? (
                <span id="job-description-text-error" className="setupFieldError">
                  {state.fieldErrors.jobDescriptionText}
                </span>
              ) : null}
            </p>
          </div>
          <p className="setupPrivacy">
            Your access token is kept only in this tab&apos;s session storage
            and is sent only in the Authorization header. Your text is sent to
            create the practice session and is not stored in your browser.
          </p>
          <p className="setupConsent">{CONSENT_WORDING}</p>
          {state.phase === "submitting" ? (
            <p role="status" aria-busy="true">
              {state.canRetryCreate
                ? "The setup request could not be confirmed. Try again - the same safe request is reused."
                : "Creating your session…"}
            </p>
          ) : null}
          <button type="submit" disabled={busy}>
            {state.canRetryCreate ? "Try again" : "Create practice session"}
          </button>
        </form>
      ) : null}

      {state.phase === "draft" || state.phase === "ready" ? (
        <div className="setupSession">
          <FixedSummary state={state} />
          <p role="status" className="setupStateBadge">
            Session state: <strong>{serverState || state.phase.toUpperCase()}</strong>
          </p>
          <form
            className="setupForm"
            aria-label="Session context"
            onSubmit={(event) => {
              event.preventDefault();
              void actions.saveDraft();
            }}
          >
            <p>
              <label htmlFor="target-role">Target role</label>
              <input
                id="target-role"
                name="targetRole"
                type="text"
                value={state.form.targetRole}
                onChange={(event) => actions.updateForm({ targetRole: event.target.value })}
                disabled={isReady || state.editingPaused || busy}
              />
            </p>
            <p>
              <label htmlFor="profile-text">Your profile</label>
              <textarea
                id="profile-text"
                name="profileText"
                rows={8}
                value={state.form.profileText}
                onChange={(event) => actions.updateForm({ profileText: event.target.value })}
                disabled={isReady || state.editingPaused || busy}
              />
            </p>
            <p>
              <label htmlFor="job-description-text">Job description (optional)</label>
              <textarea
                id="job-description-text"
                name="jobDescriptionText"
                rows={6}
                value={state.form.jobDescriptionText}
                onChange={(event) => actions.updateForm({ jobDescriptionText: event.target.value })}
                disabled={isReady || state.editingPaused || busy}
              />
            </p>
            {isReady ? (
              <p role="status">
                Your context is locked for the prepared session.
              </p>
            ) : null}
            {!isReady ? (
              <button type="submit" disabled={busy}>
                Save changes
              </button>
            ) : null}
          </form>
          {!isReady ? (
            <button type="button" onClick={() => void actions.prepare()} disabled={busy}>
              Prepare session
            </button>
          ) : null}
          {state.editingPaused && !isReady ? (
            <button type="button" onClick={() => void actions.resync()} disabled={busy}>
              Check current session
            </button>
          ) : null}
          <button type="button" onClick={() => void actions.deleteSession()} disabled={busy}>
            Delete draft
          </button>
        </div>
      ) : null}
    </main>
  );
}
