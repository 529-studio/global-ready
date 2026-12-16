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
 * reads wall-clock time itself.</p>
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
     * Rehydrates a persisted session. Persistence wiring is a later milestone;
     * the factory is the single path that keeps invariants intact.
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
        if (state == null) {
            throw new IllegalArgumentException("state must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        if (createdAt == null || expiresAt == null) {
            throw new IllegalArgumentException("createdAt and expiresAt must not be null");
        }
        if (expiresAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("expiresAt must not be before createdAt");
        }
        if (answeredTurnCount < 0) {
            throw new IllegalArgumentException("answeredTurnCount must not be negative");
        }
        return new InterviewSession(
                id, state, InterviewMode.PROJECT_DEEP_DIVE, CANONICAL_MAX_TURNS,
                answeredTurnCount, context, startedAt, endedAt, createdAt, expiresAt);
    }

    /**
     * Validates the current context, freezes it at the clock's instant, and
     * transitions the session from DRAFT to READY.
     */
    public void prepare(Clock clock) {
        requireNotExpired(clock);
        if (state != InterviewSessionState.DRAFT) {
            throw new InvalidSessionTransitionException("prepare requires state DRAFT");
        }
        context.requireValidForPrepareAndFreeze(clock.instant());
        state = InterviewSessionState.READY;
    }

    /**
     * Replaces the complete context while the session is DRAFT and unfrozen.
     * Expired sessions reject every write.
     */
    public void editContext(
            Clock clock, String targetRole, String profileText, String jobDescriptionText) {
        requireNotExpired(clock);
        if (state != InterviewSessionState.DRAFT) {
            throw new InvalidSessionTransitionException("context is editable only in state DRAFT");
        }
        context.setText(targetRole, profileText, jobDescriptionText);
    }

    /**
     * Effective expiry: the session is inaccessible once
     * {@code now >= expiresAt}. The stored state never becomes EXPIRED.
     */
    public boolean isExpired(Clock clock) {
        return !clock.instant().isBefore(expiresAt);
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
