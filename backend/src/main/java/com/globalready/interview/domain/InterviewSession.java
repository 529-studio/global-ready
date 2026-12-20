package com.globalready.interview.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Aggregate root of the adaptive interview feature. Owns exactly one
 * {@link CandidateContext}, zero to six turns, and at most one report (turns
 * and report are added by later milestones).
 *
 * <p>Lifecycle rules implemented here:</p>
 * <ul>
 *   <li>creation produces a DRAFT session with mode PROJECT_DEEP_DIVE,
 *       maxTurns 6, and {@code expiresAt = createdAt + 24h};</li>
 *   <li>{@code prepare} validates the context, freezes it, and transitions
 *       DRAFT to READY;</li>
 *   <li>context edits are allowed only in DRAFT before freeze;</li>
 *   <li>every state-touching operation first rejects an effectively expired
 *       session (now &gt;= expiresAt).</li>
 * </ul>
 *
 * <p>EXPIRED is an effective check, never a stored state. Time is always
 * supplied by the caller as an instant or a {@link Clock}; this type never
 * reads wall-clock time itself, and each operation reads the supplied clock
 * exactly once so a single instant governs both the expiry check and the
 * resulting timestamp.</p>
 */
public class InterviewSession {

    static final Duration SESSION_LIFETIME = Duration.ofHours(24);
    static final int CANONICAL_MAX_TURNS = 6;

    private final Long id;
    private InterviewSessionState state;
    private int answeredTurnCount;
    private CandidateContext context;
    private Instant startedAt;
    private Instant endedAt;
    private final InterviewMode mode;
    private final int maxTurns;
    private final Instant createdAt;
    private final Instant expiresAt;

    private InterviewSession(
            Long id,
            InterviewSessionState state,
            InterviewMode mode,
            int maxTurns,
            int answeredTurnCount,
            CandidateContext context,
            Instant startedAt,
            Instant endedAt,
            Instant createdAt,
            Instant expiresAt) {
        this.id = id;
        this.state = state;
        this.mode = mode;
        this.maxTurns = maxTurns;
        this.answeredTurnCount = answeredTurnCount;
        this.context = context;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /**
     * Creates a new DRAFT session at the clock's instant with a 24 hour
     * effective lifetime and an empty, editable context.
     */
    public static InterviewSession create(Clock clock) {
        var createdAt = clock.instant();
        return new InterviewSession(
                null,
                InterviewSessionState.DRAFT,
                InterviewMode.PROJECT_DEEP_DIVE,
                CANONICAL_MAX_TURNS,
                0,
                CandidateContext.emptyDraft(),
                null,
                null,
                createdAt,
                createdAt.plus(SESSION_LIFETIME));
    }

    /**
     * Rehydrates a persisted session, enforcing every aggregate invariant
     * before the instance exists. Persistence wiring is a later milestone;
     * this factory is the single path that keeps stored rows honest.
     *
     * @throws IllegalArgumentException on null/invalid identifiers,
     *         timestamps, counts, or timestamp relationships
     * @throws InvalidSessionTransitionException when the stored state
     *         contradicts the context freeze or lifecycle timestamps
     */
    public static InterviewSession rehydrate(
            Long id,
            InterviewSessionState state,
            int answeredTurnCount,
            CandidateContext context,
            Instant startedAt,
            Instant endedAt,
            Instant createdAt,
            Instant expiresAt) {
        if (id == null) {
            throw new IllegalArgumentException("id must not be null");
        }
        if (state == null) {
            throw new IllegalArgumentException("state must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        if (createdAt == null || expiresAt == null) {
            throw new IllegalArgumentException("createdAt and expiresAt must not be null");
        }
        if (!expiresAt.equals(createdAt.plus(SESSION_LIFETIME))) {
            throw new IllegalArgumentException(
                    "expiresAt must equal createdAt plus 24 hours");
        }
        if (answeredTurnCount < 0 || answeredTurnCount > CANONICAL_MAX_TURNS) {
            throw new IllegalArgumentException(
                    "answeredTurnCount must be between 0 and " + CANONICAL_MAX_TURNS);
        }
        if (state == InterviewSessionState.DRAFT) {
            if (context.isFrozen()) {
                throw new InvalidSessionTransitionException(
                        "context must not be frozen in state DRAFT");
            }
            validateDraftContext(context);
            if (startedAt != null) {
                throw new InvalidSessionTransitionException(
                        "startedAt must be null before the session is ACTIVE");
            }
            if (endedAt != null) {
                throw new InvalidSessionTransitionException(
                        "endedAt must be null before the session is ENDED or ABANDONED");
            }
        } else {
            var frozenAt = context.frozenAt();
            if (frozenAt == null) {
                throw new InvalidSessionTransitionException(
                        "context must be frozen from state READY onwards");
            }
            try {
                context.validate();
            } catch (InvalidCandidateContextException invalidContext) {
                throw new InvalidSessionTransitionException(invalidContext.getMessage());
            }
            if (frozenAt.isBefore(createdAt)) {
                throw new InvalidSessionTransitionException(
                        "frozenAt must not be before createdAt");
            }
            switch (state) {
                case READY -> {
                    if (startedAt != null) {
                        throw new InvalidSessionTransitionException(
                                "startedAt must be null before the session is ACTIVE");
                    }
                    if (endedAt != null) {
                        throw new InvalidSessionTransitionException(
                                "endedAt must be null before the session is ENDED or ABANDONED");
                    }
                }
                case ACTIVE -> {
                    if (startedAt == null) {
                        throw new InvalidSessionTransitionException(
                                "startedAt must not be null from state ACTIVE onwards");
                    }
                    if (endedAt != null) {
                        throw new InvalidSessionTransitionException(
                                "endedAt must be null before the session is ENDED or ABANDONED");
                    }
                }
                case ENDED, ABANDONED -> {
                    if (startedAt == null) {
                        throw new InvalidSessionTransitionException(
                                "startedAt must not be null from state ACTIVE onwards");
                    }
                    if (endedAt == null) {
                        throw new InvalidSessionTransitionException(
                                "endedAt must not be null in state " + state.name());
                    }
                    if (startedAt.isAfter(endedAt)) {
                        throw new InvalidSessionTransitionException(
                                "startedAt must not be after endedAt");
                    }
                }
                default -> throw unsupportedState(state);
            }
        }
        return new InterviewSession(
                id, state, InterviewMode.PROJECT_DEEP_DIVE, CANONICAL_MAX_TURNS,
                answeredTurnCount, context, startedAt, endedAt, createdAt, expiresAt);
    }

    /**
     * A DRAFT row may only hold the canonical empty draft or a fully valid
     * unfrozen context; partial, corrupted, or wrong-language rows are
     * rejected on load instead of surfacing later at prepare.
     */
    private static void validateDraftContext(CandidateContext context) {
        if (context.isEmptyDraft()) {
            return;
        }
        try {
            context.validate();
        } catch (InvalidCandidateContextException invalidContext) {
            throw new InvalidSessionTransitionException(invalidContext.getMessage());
        }
    }

    /**
     * The supported-state switch is closed over today's enum, so this branch
     * is unreachable until a new state is added; it exists so a future state
     * fails loudly with the state name instead of a misleading null message.
     */
    static IllegalArgumentException unsupportedState(InterviewSessionState state) {
        return new IllegalArgumentException("unsupported session state " + state.name());
    }

    /**
     * Validates the current context, freezes it at the clock's instant, and
     * transitions the session from DRAFT to READY. The clock is read exactly
     * once: the same instant drives the expiry check and the freeze stamp.
     * An injected clock that reads before {@code createdAt} is rejected so a
     * READY session can never carry {@code frozenAt < createdAt}.
     */
    public void prepare(Clock clock) {
        var now = clock.instant();
        requireNotBeforeCreation(now);
        if (!now.isBefore(expiresAt)) {
            throw new ExpiredSessionAccessException("session has expired");
        }
        if (state != InterviewSessionState.DRAFT) {
            throw new InvalidSessionTransitionException("prepare requires state DRAFT");
        }
        context = context.frozenValidatedAt(now);
        state = InterviewSessionState.READY;
    }

    /**
     * Replaces the complete context while the session is DRAFT and unfrozen.
     * Expired sessions reject every write. The clock is read exactly once and
     * the new context replaces the old one only after validation succeeds, so
     * a rejected edit leaves every stored value unchanged. An injected clock
     * that reads before {@code createdAt} is rejected.
     */
    public void editContext(
            Clock clock, String targetRole, String profileText, String jobDescriptionText) {
        var now = clock.instant();
        requireNotBeforeCreation(now);
        if (!now.isBefore(expiresAt)) {
            throw new ExpiredSessionAccessException("session has expired");
        }
        if (state != InterviewSessionState.DRAFT) {
            throw new InvalidSessionTransitionException("context is editable only in state DRAFT");
        }
        context = context.withText(targetRole, profileText, jobDescriptionText);
    }

    private void requireNotBeforeCreation(Instant now) {
        if (now.isBefore(createdAt)) {
            throw new InvalidSessionTransitionException("now must not be before createdAt");
        }
    }

    /**
     * Effective expiry: the session is inaccessible once
     * {@code now >= expiresAt}. The stored state never becomes EXPIRED.
     */
    public boolean isExpired(Clock clock) {
        return !clock.instant().isBefore(expiresAt);
    }

    /**
     * Guarded read gate. Application layers must call this before reading
     * session content; the plain getters stay pure so rehydration and mapping
     * never silently depend on wall time.
     *
     * @throws ExpiredSessionAccessException when the session is effectively
     *         expired
     */
    public void assertAccessible(Clock clock) {
        requireNotExpired(clock);
    }

    private void requireNotExpired(Clock clock) {
        if (isExpired(clock)) {
            throw new ExpiredSessionAccessException("session has expired");
        }
    }

    public Long id() {
        return id;
    }

    public InterviewSessionState state() {
        return state;
    }

    public InterviewMode mode() {
        return mode;
    }

    public int maxTurns() {
        return maxTurns;
    }

    public int answeredTurnCount() {
        return answeredTurnCount;
    }

    public CandidateContext context() {
        return context;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public Instant endedAt() {
        return endedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }
}
