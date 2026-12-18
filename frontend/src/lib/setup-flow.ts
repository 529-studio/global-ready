/**
 * M2 anonymous setup flow state machine (Issue #10).
 *
 * Pure dependency-free module: no fetch, no storage, no logging, no React.
 * All candidate content (target role, profile, JD) lives only in the state
 * object a host component holds in memory. Nothing here ever writes to
 * sessionStorage/localStorage/cookies, touches media APIs, or logs.
 *
 * Phases:
 * - anonymous: no grant, no session; the setup form is editable.
 * - submitting: grant + session creation in flight (or retryable failure).
 * - draft: owned DRAFT session; editing available, prepare/delete available.
 * - ready: prepared session; editing disabled, delete available.
 *
 * Version tracking: the create response carries exactly the seven
 * creation-contract fields and no version (backend `InterviewSessionCreatedResponse`),
 * so the confirmed version starts at 0 (the persisted row's @Version default).
 * PATCH and prepare return the eight-field versioned summary whose `version`
 * becomes the next expectedVersion. A successful GET summary carries no
 * version, so after a version conflict the flow deliberately pauses editing
 * (expectedVersion unknown) until a fresh PATCH/prepare round-trip is made
 * through an explicit candidate action... it never is: instead, editing
 * resumes only via a successful save/prepare that re-establishes a known
 * version from a versioned response. GET-based resync restores phase/state
 * but cannot restore a trustworthy expectedVersion, so editing stays paused
 * with a truthful explanation and a resynced summary.
 */

export interface SetupFormInput {
  targetRole: string;
  profileText: string;
  jobDescriptionText: string;
}

export interface SetupContextPayload {
  targetRole: string;
  profileText: string;
  jobDescriptionText: string | null;
}

/** Seven-field creation-contract summary (docs/05 §5.2 create response). */
export interface SessionSummary {
  sessionId: number;
  state: string;
  mode: string;
  maxTurns: number;
  answeredTurnCount: number;
  createdAt: string;
  expiresAt: string;
  /**
   * Optimistic version: null when the response carries none. The CREATE
   * response omits version entirely (seven-field contract) but the domain
   * row is born at version 0, so the creation path sets 0; a GET-based
   * resync leaves null (version unknown → saving pauses).
   */
  version: number | null;
}

/** Eight-field versioned summary (PATCH/prepare responses). */
export interface VersionedSessionSummary extends SessionSummary {
  version: number;
}

export interface SessionResult {
  status: number;
  body: unknown;
}

export interface ErrorState {
  kind: "validation" | "conflict" | "network" | "unexpected";
  message: string;
}

/**
 * The fixed M2 configuration and its truthful consent/privacy wording
 * (FR-020–FR-023). The consent notice describes what a LATER milestone may
 * do; M2 itself performs no microphone capture or speech processing.
 */
export const FIXED_MODE_LABEL = "Project deep-dive";
export const MAX_TURNS = 6;
export const INTERVIEW_LANGUAGE_LABEL = "English";
export const FEEDBACK_LANGUAGE_LABEL = "Vietnamese";
export const TARGET_ROLE_MAX_LENGTH = 200;
export const PROFILE_TEXT_MAX_LENGTH = 20_000;
export const JOB_DESCRIPTION_TEXT_MAX_LENGTH = 20_000;

/** Machine-safe anonymous-state message catalogue (never echoes raw bodies). */
const MESSAGES = {
  network: "A network request could not be completed. Your text is still here - nothing was sent to a server unsafely.",
  validation: "The server rejected these details. Check them and try again.",
  conflict: "The session changed somewhere else while you were editing.",
  unexpected: "Something went wrong. You can retry or delete this draft and start over.",
  accessExpired: "Session access expired. Start again with a fresh setup.",
  sessionNotFound: "This session is no longer available. Start again with a fresh setup.",
  grantAlreadyBound: "This anonymous session already created its draft. Start again with a fresh setup.",
  idempotencyReused: "This setup request was already used with different details. Start again with a fresh setup.",
  deleted: "Draft deleted. Your text was not saved anywhere.",
} as const;

export interface SetupFlowDeps {
  /** POST /api/v1/access-grants → 201 {accessToken, unboundExpiresAt}. */
  issueAccessGrant(): Promise<{ status: number; body: unknown }>;
  /** Persists the raw token through the Issue #9 boundary (sessionStorage). */
  storeAccessToken(token: string): void;
  /** Clears access metadata through the Issue #9 boundary. */
  clearAccessMetadata(): void;
  /** Begins a new session-creation operation with a fresh key (Issue #9). */
  resetSessionCreationIdempotencyKey(): void;
  /** POST /api/v1/interview-sessions (create or replay). */
  createSession(context: SetupContextPayload): Promise<SessionResult>;
  /** GET /api/v1/interview-sessions/{id} (seven-field summary). */
  readSession(sessionId: number): Promise<SessionResult>;
  /** PATCH /api/v1/interview-sessions/{id}/context (versioned). */
  patchContext(
    sessionId: number,
    context: SetupContextPayload,
    expectedVersion: number,
  ): Promise<SessionResult>;
  /** POST /api/v1/interview-sessions/{id}/prepare (versioned). */
  prepareSession(sessionId: number): Promise<SessionResult>;
  /** DELETE /api/v1/interview-sessions/{id} (204). */
  deleteSession(sessionId: number): Promise<SessionResult>;
}

export type SetupPhase = "anonymous" | "submitting" | "draft" | "ready";

export interface SetupState {
  phase: SetupPhase;
  form: SetupFormInput;
  /** Last confirmed server context, for dirty checking and restore. */
  savedContext: SetupContextPayload | null;
  session: SessionSummary | VersionedSessionSummary | null;
  /** Present while a request is in flight; names the guarded action. */
  busy: "submit" | "save" | "prepare" | "delete" | "resync" | null;
  error: ErrorState | null;
  /** Neutral machine-safe notice (access loss, deletion) or null. */
  notice: string | null;
  /** Per-field client validation errors; values never echo candidate text. */
  fieldErrors: Partial<Record<keyof SetupFormInput, string>>;
  /** True while a recoverable network failure blocks the current action. */
  canRetryCreate: boolean;
  /**
   * Editing paused (version unknown after a conflict resync, or dirty
   * conflict). Prepare and delete stay available.
   */
  editingPaused: boolean;
}

export function initialSetupState(): SetupState {
  return {
    phase: "anonymous",
    form: { targetRole: "", profileText: "", jobDescriptionText: "" },
    savedContext: null,
    session: null,
    busy: null,
    error: null,
    notice: null,
    fieldErrors: {},
    canRetryCreate: false,
    editingPaused: false,
  };
}

/** The canonical fixed context payload shape sent to the API. */
export function toContextPayload(form: SetupFormInput): SetupContextPayload {
  const jobDescription = form.jobDescriptionText.trim();
  return {
    targetRole: form.targetRole.trim(),
    profileText: form.profileText.trim(),
    // The backend treats a whitespace-only JD as "clear the stored text";
    // sending null expresses the same intent explicitly.
    jobDescriptionText: jobDescription === "" ? null : jobDescription,
  };
}

export function validateForm(form: SetupFormInput): Partial<Record<keyof SetupFormInput, string>> {
  const errors: Partial<Record<keyof SetupFormInput, string>> = {};
  const controlCharacters = /[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F]/;
  const trimmedRole = form.targetRole.trim();
  if (trimmedRole === "") {
    errors.targetRole = "Enter a target role.";
  } else if (controlCharacters.test(trimmedRole)) {
    errors.targetRole = "The target role contains characters that are not allowed.";
  } else if (trimmedRole.length > TARGET_ROLE_MAX_LENGTH) {
    errors.targetRole = `Keep the target role within ${TARGET_ROLE_MAX_LENGTH} characters.`;
  }
  const trimmedProfile = form.profileText.trim();
  if (trimmedProfile === "") {
    errors.profileText = "Paste your CV, profile, or project text.";
  } else if (controlCharacters.test(trimmedProfile)) {
    errors.profileText = "Your profile text contains characters that are not allowed.";
  } else if (trimmedProfile.length > PROFILE_TEXT_MAX_LENGTH) {
    errors.profileText = `Keep the profile text within ${PROFILE_TEXT_MAX_LENGTH} characters.`;
  }
  const trimmedJobDescription = form.jobDescriptionText.trim();
  if (controlCharacters.test(trimmedJobDescription)) {
    errors.jobDescriptionText = "The job description contains characters that are not allowed.";
  } else if (trimmedJobDescription.length > JOB_DESCRIPTION_TEXT_MAX_LENGTH) {
    errors.jobDescriptionText = `Keep the job description within ${JOB_DESCRIPTION_TEXT_MAX_LENGTH} characters.`;
  }
  return errors;
}

/**
 * Narrow parser for the seven/eight-field summaries. Returns null for any
 * body missing a required field or type so malformed responses can never
 * become a session view. `version` is null when the body carries none
 * (the seven-field creation/GET contract).
 */
export function parseSessionSummary(body: unknown): SessionSummary | null {
  if (typeof body !== "object" || body === null) return null;
  const record = body as Record<string, unknown>;
  const sessionId = record.id;
  const state = record.state;
  const mode = record.mode;
  const maxTurns = record.maxTurns;
  const answeredTurnCount = record.answeredTurnCount;
  const createdAt = record.createdAt;
  const expiresAt = record.expiresAt;
  const version = record.version;
  if (
    (typeof sessionId !== "number" && typeof sessionId !== "string") ||
    typeof state !== "string" ||
    typeof mode !== "string" ||
    typeof maxTurns !== "number" ||
    typeof answeredTurnCount !== "number" ||
    typeof createdAt !== "string" ||
    typeof expiresAt !== "string"
  ) {
    return null;
  }
  return {
    sessionId: typeof sessionId === "number" ? sessionId : Number(sessionId),
    state,
    mode,
    maxTurns,
    answeredTurnCount,
    createdAt,
    expiresAt,
    version: typeof version === "number" ? version : null,
  };
}

function problemCode(result: SessionResult): string | null {
  const code = (result.body as { code?: unknown } | null)?.code;
  return typeof code === "string" ? code : null;
}

/**
 * Maps one API result to a machine-safe outcome. Returns:
 * - { kind: "ok", summary } on the expected success status;
 * - { kind: "access", message } when access metadata must be cleared;
 * - { kind: "validation" | "conflict" | "network" | "unexpected", message }.
 * Messages come only from the fixed catalogue above; server detail bodies
 * are inspected for codes only and never copied into UI text.
 */
function mapResult(result: SessionResult, expectedStatus: number): ResultOutcome {
  if (result.status === expectedStatus) {
    return { kind: "ok" };
  }
  const code = problemCode(result);
  if (result.status === 401 && (code === "GRANT_INVALID" || code === "GRANT_EXPIRED")) {
    return { kind: "access", message: MESSAGES.accessExpired };
  }
  if (result.status === 404 && code === "SESSION_NOT_FOUND") {
    return { kind: "access", message: MESSAGES.sessionNotFound };
  }
  if (result.status === 422 && code === "SESSION_CONTEXT_INVALID") {
    return { kind: "validation", message: MESSAGES.validation };
  }
  if (result.status === 409 && code === "SESSION_VERSION_CONFLICT") {
    return { kind: "conflict", message: MESSAGES.conflict };
  }
  if (result.status === 409 && code === "SESSION_INVALID_STATE") {
    return { kind: "conflict", message: MESSAGES.conflict };
  }
  if (result.status === 409 && (code === "GRANT_ALREADY_BOUND" || code === "IDEMPOTENCY_KEY_REUSED")) {
    return {
      kind: "access",
      message:
        code === "GRANT_ALREADY_BOUND" ? MESSAGES.grantAlreadyBound : MESSAGES.idempotencyReused,
    };
  }
  return { kind: "unexpected", message: MESSAGES.unexpected };
}

type ResultOutcome =
  | { kind: "ok" }
  | { kind: "access"; message: string }
  | { kind: "validation"; message: string }
  | { kind: "conflict"; message: string }
  | { kind: "unexpected"; message: string };

/**
 * Narrows a non-ok outcome to an ErrorState. Callers reach this only after
 * the expected success status has already been handled, so the "ok" arm is
 * unreachable; it still resolves to the safe generic message.
 */
function toErrorState(outcome: Exclude<ResultOutcome, { kind: "ok" }> | ResultOutcome): ErrorState {
  if (outcome.kind === "access") {
    // Access loss is handled by the caller (it clears metadata); when it
    // reaches here it is rendered as the neutral conflict-safe message.
    return { kind: "unexpected", message: MESSAGES.unexpected };
  }
  if (outcome.kind === "validation" || outcome.kind === "conflict") {
    return { kind: outcome.kind, message: outcome.message };
  }
  if (outcome.kind === "unexpected") {
    return { kind: "unexpected", message: outcome.message };
  }
  return { kind: "unexpected", message: MESSAGES.unexpected };
}

export function createSetupFlow(deps: SetupFlowDeps) {
  let state: SetupState = initialSetupState();

  const listeners = new Set<(state: SetupState) => void>();

  function set(next: Partial<SetupState>) {
    state = { ...state, ...next };
    for (const listener of listeners) listener(state);
  }

  function requireSession(): SessionSummary | VersionedSessionSummary {
    if (!state.session) {
      throw new Error("No owned session is held.");
    }
    return state.session;
  }

  function resetToAnonymous(notice: string) {
    deps.clearAccessMetadata();
    set({
      phase: "anonymous",
      session: null,
      savedContext: null,
      busy: null,
      error: null,
      notice,
      fieldErrors: {},
      canRetryCreate: false,
      editingPaused: false,
    });
  }

  async function performSessionCreation(): Promise<void> {
    set({ busy: "submit", error: null, notice: null, fieldErrors: {} });
    let grant;
    try {
      grant = await deps.issueAccessGrant();
    } catch {
      set({
        phase: "anonymous",
        busy: null,
        error: { kind: "network", message: MESSAGES.network },
        canRetryCreate: false,
      });
      return;
    }
    if (grant.status !== 201) {
      set({
        phase: "anonymous",
        busy: null,
        error: { kind: "unexpected", message: MESSAGES.unexpected },
        canRetryCreate: false,
      });
      return;
    }
    const token = (grant.body as { accessToken?: unknown } | null)?.accessToken;
    if (typeof token !== "string" || token === "") {
      set({
        phase: "anonymous",
        busy: null,
        error: { kind: "unexpected", message: MESSAGES.unexpected },
        canRetryCreate: false,
        notice: null,
      });
      return;
    }
    deps.storeAccessToken(token);
    // A new session-creation operation begins: mint a fresh idempotency key
    // for it (Issue #9 lifecycle). Retries of THIS operation never reset.
    deps.resetSessionCreationIdempotencyKey();
    try {
      const result = await deps.createSession(toContextPayload(state.form));
      const summary = parseSessionSummary(result.body);
      if (result.status === 201 || result.status === 200) {
        if (!summary) {
          resetToAnonymous(MESSAGES.accessExpired);
          set({
            error: { kind: "unexpected", message: MESSAGES.unexpected },
          });
          return;
        }
        set({
          phase: "draft",
          busy: null,
          session: { ...summary, version: 0 },
          savedContext: toContextPayload(state.form),
          error: null,
          canRetryCreate: false,
          editingPaused: false,
          fieldErrors: {},
        });
        return;
      }
      const outcome = mapResult(result, 201);
      if (outcome.kind === "access") {
        resetToAnonymous(outcome.message);
        return;
      }
      set({
        phase: "anonymous",
        busy: null,
        error: toErrorState(outcome),
        canRetryCreate: false,
      });
    } catch {
      // Network uncertainty: the SAME idempotency key stays in place (Issue
      // #9), so a retry replays the same creation operation safely.
      set({
        phase: "submitting",
        busy: null,
        error: { kind: "network", message: MESSAGES.network },
        canRetryCreate: true,
      });
    }
  }

  /**
   * GET resync: restores phase/state after conflicts; never guesses version.
   */
  async function resync(): Promise<void> {
    if (state.busy || !state.session) return;
    set({ busy: "resync" });
    const session = requireSession();
    try {
      const result = await deps.readSession(session.sessionId);
      const summary = parseSessionSummary(result.body);
      if (result.status === 200 && summary) {
        const resyncedPhase: SetupPhase = summary.state === "READY" ? "ready" : "draft";
        set({
          busy: null,
          phase: resyncedPhase,
          session: summary,
          notice: "Current session reloaded.",
        });
        return;
      }
      const outcome = mapResult(result, 200);
      if (outcome.kind === "access") {
        resetToAnonymous(outcome.message);
        return;
      }
      set({ busy: null, error: toErrorState(outcome) });
    } catch {
      set({ busy: null, error: { kind: "network", message: MESSAGES.network } });
    }
  }

  return {
    getState(): SetupState {
      return state;
    },

    subscribe(listener: (state: SetupState) => void): () => void {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },

    updateForm(patch: Partial<SetupFormInput>) {
      set({ form: { ...state.form, ...patch } });
    },

    /**
     * Accepts the candidate's form values, validates them client-side, and
     * only then issues the grant + create calls.
     */
    async submit(input?: Partial<SetupFormInput>): Promise<void> {
      if (state.phase !== "anonymous" || state.busy) return;
      if (input) {
        set({ form: { ...state.form, ...input } });
      }
      const fieldErrors = validateForm(state.form);
      if (Object.keys(fieldErrors).length > 0) {
        set({ fieldErrors, error: null });
        return;
      }
      await performSessionCreation();
    },

    /**
     * Retries the SAME creation operation after network uncertainty: no key
     * reset, no new grant, form unchanged.
     */
    async retryCreate(): Promise<void> {
      if (state.phase !== "submitting" || !state.canRetryCreate || state.busy) return;
      set({ busy: "submit", error: null });
      try {
        const result = await deps.createSession(toContextPayload(state.form));
        const summary = parseSessionSummary(result.body);
        if ((result.status === 201 || result.status === 200) && summary) {
          set({
            phase: "draft",
            busy: null,
            session: { ...summary, version: 0 },
            savedContext: toContextPayload(state.form),
            error: null,
            canRetryCreate: false,
            editingPaused: false,
          });
          return;
        }
        if (summary === null && (result.status === 201 || result.status === 200)) {
          resetToAnonymous(MESSAGES.accessExpired);
          set({ error: { kind: "unexpected", message: MESSAGES.unexpected } });
          return;
        }
        const outcome = mapResult(result, 201);
        if (outcome.kind === "access") {
          resetToAnonymous(outcome.message);
          return;
        }
        set({
          phase: "anonymous",
          busy: null,
          error: toErrorState(outcome),
          canRetryCreate: false,
        });
      } catch {
        set({ busy: null, error: { kind: "network", message: MESSAGES.network } });
      }
    },

    /** Replaces the complete context under optimistic version control. */
    async saveDraft(): Promise<void> {
      if (state.phase !== "draft" || state.busy || state.editingPaused) return;
      const fieldErrors = validateForm(state.form);
      if (Object.keys(fieldErrors).length > 0) {
        set({ fieldErrors, error: null });
        return;
      }
      const session = requireSession();
      const expectedVersion =
        typeof session.version === "number" ? session.version : null;
      if (expectedVersion === null) {
        // No trustworthy expectedVersion (post-resync): editing stays paused.
        set({
          error: {
            kind: "conflict",
            message: MESSAGES.conflict,
          },
        });
        return;
      }
      set({ busy: "save", error: null, fieldErrors: {} });
      const payload = toContextPayload(state.form);
      try {
        const result = await deps.patchContext(session.sessionId, payload, expectedVersion);
        const summary = parseSessionSummary(result.body);
        if (result.status === 200 && summary && typeof summary.version === "number") {
          set({
            busy: null,
            session: summary,
            savedContext: payload,
            error: null,
            editingPaused: false,
          });
          return;
        }
        if (result.status === 200 && !summary) {
          set({
            busy: null,
            error: { kind: "unexpected", message: MESSAGES.unexpected },
          });
          return;
        }
        const outcome = mapResult(result, 200);
        if (outcome.kind === "access") {
          resetToAnonymous(outcome.message);
          return;
        }
        if (outcome.kind === "conflict") {
          // 409 SESSION_VERSION_CONFLICT never reveals the stored version, so
          // no request can restore a trustworthy expectedVersion here. Pause
          // editing and offer the explicit resync action (GET) which restores
          // the truthful state but leaves the version unknown.
          set({
            busy: null,
            error: { kind: "conflict", message: MESSAGES.conflict },
            editingPaused: true,
          });
          return;
        }
        if (outcome.kind === "validation") {
          set({ busy: null, error: { kind: "validation", message: outcome.message } });
          return;
        }
        set({ busy: null, error: toErrorState(outcome) });
      } catch {
        set({ busy: null, error: { kind: "network", message: MESSAGES.network } });
      }
    },

    /**
     * DRAFT → READY once. Blocked while unsaved changes exist. Available
     * even while editing is paused: prepare needs no expectedVersion, so a
     * post-conflict resync never blocks freezing the confirmed context.
     */
    async prepare(): Promise<void> {
      if (state.phase !== "draft" || state.busy) return;
      // Unsaved changes must be saved first when saving is possible. When
      // editing is paused (version unknown after a conflict), saving is
      // impossible, so prepare remains the available safe action: the server
      // freezes the last confirmed context and local text is never lost.
      if (isDirty(state) && !state.editingPaused) {
        set({
          error: {
            kind: "validation",
            message: "Save your changes before preparing - unsaved text would be lost.",
          },
        });
        return;
      }
      const session = requireSession();
      set({ busy: "prepare", error: null });
      try {
        const result = await deps.prepareSession(session.sessionId);
        const summary = parseSessionSummary(result.body);
        if (result.status === 200 && summary) {
          set({
            busy: null,
            phase: "ready",
            // The prepare transition itself is authoritative: DRAFT → READY
            // succeeded, so the held summary reflects READY even if a server
            // body lagged the transition.
            session: { ...summary, state: "READY" },
            error: null,
            editingPaused: false,
          });
          return;
        }
        if (result.status === 200 && !summary) {
          set({ busy: null, error: { kind: "unexpected", message: MESSAGES.unexpected } });
          return;
        }
        const outcome = mapResult(result, 200);
        if (outcome.kind === "access") {
          resetToAnonymous(outcome.message);
          return;
        }
        if (outcome.kind === "conflict") {
          // SESSION_INVALID_STATE: resync to the truthful current state. The
          // prepare transaction has ended, so clear the busy marker first —
          // the resync guard refuses concurrent actions.
          set({ busy: null });
          await resync();
          set({ busy: null, error: { kind: "conflict", message: MESSAGES.conflict } });
          return;
        }
        set({ busy: null, error: toErrorState(outcome) });
      } catch {
        set({ busy: null, error: { kind: "network", message: MESSAGES.network } });
      }
    },

    async deleteSession(): Promise<void> {
      if (state.busy) return;
      if (state.phase !== "draft" && state.phase !== "ready") return;
      const session = requireSession();
      set({ busy: "delete", error: null });
      try {
        const result = await deps.deleteSession(session.sessionId);
        if (result.status === 204) {
          resetToAnonymous(MESSAGES.deleted);
          return;
        }
        const outcome = mapResult(result, 204);
        if (outcome.kind === "access") {
          resetToAnonymous(outcome.message);
          return;
        }
        set({ busy: null, error: toErrorState(outcome) });
      } catch {
        set({ busy: null, error: { kind: "network", message: MESSAGES.network } });
      }
    },

    resync,
  };

  function isDirty(current: {
    form: SetupFormInput;
    savedContext: SetupContextPayload | null;
  }): boolean {
    if (!current.savedContext) return false;
    const payload = toContextPayload(current.form);
    return (
      payload.targetRole !== current.savedContext.targetRole ||
      payload.profileText !== current.savedContext.profileText ||
      payload.jobDescriptionText !== current.savedContext.jobDescriptionText
    );
  }
}
